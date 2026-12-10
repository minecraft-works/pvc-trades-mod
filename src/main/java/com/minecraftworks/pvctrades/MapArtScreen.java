package com.minecraftworks.pvctrades;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.NativeImage;
import org.jspecify.annotations.Nullable;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.material.MapColor;

import com.minecraftworks.pvctrades.deals.DealText;
import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.mapart.Link;
import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapArtLinker;
import com.minecraftworks.pvctrades.mapart.MapColors;
import com.minecraftworks.pvctrades.mapart.Picture;
import com.minecraftworks.pvctrades.route.Position;

/**
 * The collected map art pictures ({@code /pvctrades maps}): a grid of thumbnails on the left, the selected
 * picture with where it was seen, its link and its buttons on the right. Thumbnails are textures made from the
 * pictures' indices with the game's own map palette, only for those in view, and freed when it closes.
 */
final class MapArtScreen extends Screen {
    private static final int SIDE = 128;
    private static final int THUMB = 64;
    private static final int GAP = 4;
    private static final int MARGIN = 8;
    private static final int ROW = 22;
    private static final int GRID_TOP = 48;
    private static final int BUTTON_HEIGHT = 20;
    private static final int FILTER_WIDTH = 56;
    private static final int MAX_PREVIEW = 256;
    private static final int MIN_PREVIEW = 32;
    private static final int MIN_PANEL = 150;
    private static final int MAX_PANEL = 280;
    private static final int LINE = 10;
    /** Lines of text the panel keeps room for under the picture. */
    private static final int TEXT_LINES = 7;
    /** Textures made in one frame at most, so scrolling never stalls. */
    private static final int TEXTURES_PER_FRAME = 6;
    /** Textures kept at most (64 kB each): past it those out of view are freed. */
    private static final int MAX_TEXTURES = 256;

    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREY = 0xFFAAAAAA;
    private static final int YELLOW = 0xFFFFFF55;
    private static final int GREEN = 0xFF55FF55;
    private static final int ORANGE = 0xFFFFAA00;
    private static final int BACKDROP = 0xFF202020;
    private static final int MARK_BACKDROP = 0xC0000000;
    private static final long MINUTE = 60_000;
    private static final long HOUR = 60 * MINUTE;
    private static final long DAY = 24 * HOUR;
    private static final double PANEL_SHARE = 0.45;

    /** Which pictures the grid shows. */
    enum Filter {
        ALL("All"),
        FOR_SALE("For sale"),
        NEW("New");

        final String label;

        Filter(String label) {
            this.label = label;
        }
    }

    private final MapArtController controller;
    private final MapArtCache cache;
    private @Nullable Position shop;
    /** Pictures found after this are new: the gallery opened then before. */
    private final long newSince;

    private Filter filter = Filter.ALL;
    private List<Picture> shown = List.of();
    private @Nullable String selected;
    private int scroll;
    private long shownRevision = -1;
    private @Nullable String sending;
    /** The picture whose sending failed last, and why. */
    private @Nullable String failed;

    private String failure = "";
    private final Map<String, Identifier> textures = new HashMap<>();
    /** The thumbnails the last frame drew. */
    private final Set<String> drawn = new HashSet<>();

    private final Set<String> unreadable = new HashSet<>();

    private int columns = 1;
    private int gridWidth;
    private int panelX;
    private int panelWidth;
    private @Nullable Button add;
    private @Nullable Button linkTo;
    private @Nullable Button forget;

    /** @param shop only that listed shop's pictures, or {@code null} for all */
    MapArtScreen(MapArtController controller, MapArtCache cache, @Nullable Position shop) {
        super(Component.literal("Map art"));
        this.controller = controller;
        this.cache = cache;
        this.shop = shop;
        this.newSince = cache.openGallery(System.currentTimeMillis());
    }

    @Override
    protected void init() {
        controller.galleryShown(true);
        panelWidth = (int) Math.clamp(width * PANEL_SHARE, MIN_PANEL, MAX_PANEL);
        gridWidth = Math.max(THUMB, width - panelWidth - 3 * MARGIN);
        panelX = MARGIN * 2 + gridWidth;
        columns = Math.max(1, (gridWidth + GAP) / (THUMB + GAP));
        int x = MARGIN;
        for (Filter each : Filter.values()) {
            Button button = Button.builder(Component.literal(each.label), pressed -> {
                        filter = each;
                        scroll = 0;
                        rebuildWidgets();
                    })
                    .bounds(x, ROW, FILTER_WIDTH, BUTTON_HEIGHT)
                    .build();
            button.active = filter != each;
            addRenderableWidget(button);
            x += FILTER_WIDTH + GAP / 2;
        }
        if (shop != null) {
            addRenderableWidget(Button.builder(Component.literal("All shops"), pressed -> {
                        shop = null;
                        scroll = 0;
                        rebuildWidgets();
                    })
                    .bounds(x, ROW, FILTER_WIDTH + 10, BUTTON_HEIGHT)
                    .tooltip(Tooltip.create(Component.literal("Only this shop's pictures are shown.")))
                    .build());
        }
        int bottom = height - MARGIN - BUTTON_HEIGHT;
        int half = (panelWidth - GAP) / 2;
        add = addRenderableWidget(Button.builder(Component.literal("Add to PVC Trades"), pressed -> add())
                .bounds(panelX, bottom - BUTTON_HEIGHT - GAP, panelWidth, BUTTON_HEIGHT)
                .build());
        linkTo = addRenderableWidget(Button.builder(Component.literal("Link to…"), pressed -> linkTo())
                .bounds(panelX, bottom, half, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(
                        Component.literal("Choose the map or bundle of a listed shop nearby that this picture shows.")))
                .build());
        forget = addRenderableWidget(Button.builder(Component.literal("Forget"), pressed -> forget())
                .bounds(panelX + panelWidth - half, bottom, half, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.literal("Remove it from the collected pictures.")))
                .build());
        refresh();
    }

    @Override
    public void removed() {
        super.removed();
        controller.galleryShown(false);
        for (Identifier texture : textures.values()) {
            minecraft.getTextureManager().release(texture);
        }
        textures.clear();
    }

    /** Picks the pictures of the filter and the shop, and keeps a selection. */
    private void refresh() {
        shownRevision = cache.revision();
        List<Picture> pictures = new ArrayList<>();
        for (Picture picture : cache.pictures()) {
            Link link = picture.link();
            boolean matches = switch (filter) {
                case FOR_SALE -> link != null;
                case NEW -> picture.firstSeen() > newSince;
                case ALL -> true;
            };
            Position only = shop;
            if (matches && (only == null || (link != null && link.isAt(only)))) {
                pictures.add(picture);
            }
        }
        shown = List.copyOf(pictures);
        String current = selected;
        if (current == null
                || shown.stream().noneMatch(picture -> picture.hash().equals(current))) {
            selected = shown.isEmpty() ? null : shown.getFirst().hash();
        }
        scroll = Math.clamp(scroll, 0, maxScroll());
        updateButtons();
    }

    private @Nullable Picture selected() {
        String hash = selected;
        return hash == null ? null : cache.picture(hash);
    }

    private void updateButtons() {
        Button addButton = add;
        Button linkButton = linkTo;
        Button forgetButton = forget;
        if (addButton == null || linkButton == null || forgetButton == null) {
            return;
        }
        Picture picture = selected();
        linkButton.active = picture != null;
        forgetButton.active = picture != null;
        if (picture == null) {
            addButton.active = false;
            addButton.setTooltip(null);
            return;
        }
        boolean busy = picture.hash().equals(sending);
        boolean linkOnly = picture.needsLink();
        addButton.setMessage(Component.literal(busy ? "Adding…" : addLabel(picture)));
        addButton.active = !busy && picture.canAdd() && controller.canSend();
        @Nullable String why;
        if (!picture.canAdd()) {
            why = null;
        } else if (!controller.canSend()) {
            why = "Pair this game with PVC Trades first: /pvctrades pair <code>.";
        } else if (linkOnly) {
            why = "The website has this picture: this adds it to the shop's trade it is linked to.";
        } else {
            why = "Adds this picture to the PVC Trades website's map art, for everyone"
                    + (picture.isLinked() ? ", with the shop's trade it is linked to." : ".");
        }
        addButton.setTooltip(why == null ? null : Tooltip.create(Component.literal(why)));
    }

    /** The Add button's words for a picture, as it stands. */
    private static String addLabel(Picture picture) {
        if (picture.needsLink()) {
            return "Add link to PVC Trades";
        }
        Link link = picture.link();
        Link sentWith = picture.sentLink();
        boolean linkPending = picture.state() == Picture.State.ON_SITE
                && link != null
                && !picture.isLinkOnSite()
                && sentWith != null
                && sentWith.sameItem(link);
        return switch (picture.state()) {
            case NEW, FORGOTTEN -> "Add to PVC Trades";
            case SENT -> "Added ✔";
            case PENDING -> "Sent for review ✔";
            case ON_SITE -> linkPending ? "Link sent ✔" : "On the website ✔";
        };
    }

    private void add() {
        Picture picture = selected();
        if (picture == null) {
            return;
        }
        sending = picture.hash();
        failed = null;
        updateButtons();
        controller.send(picture, (sent, message) -> {
            sending = null;
            if (sent == MapArtController.Sent.FAILED) {
                failure = message;
                failed = picture.hash();
            }
            updateButtons();
        });
    }

    private void linkTo() {
        Picture picture = selected();
        if (picture != null) {
            minecraft.setScreen(new MapArtLinkScreen(this, controller, picture));
        }
    }

    private void forget() {
        Picture picture = selected();
        if (picture == null) {
            return;
        }
        Identifier texture = textures.remove(picture.hash());
        if (texture != null) {
            minecraft.getTextureManager().release(texture);
        }
        cache.forget(picture.hash(), System.currentTimeMillis());
        selected = null;
        refresh();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, MARGIN, WHITE);
        renderGrid(graphics);
        renderPanel(graphics);
    }

    private void renderGrid(GuiGraphics graphics) {
        int bottom = height - MARGIN;
        if (shown.isEmpty()) {
            String empty = switch (filter) {
                case FOR_SALE ->
                    "No pictures linked to a shop's map art yet. Walk past the item frames of map art"
                            + " shops, or open their trade windows.";
                case NEW -> "No new pictures since you last looked.";
                case ALL -> "No pictures yet. Walk past item frames with map art.";
            };
            graphics.drawWordWrap(font, Component.literal(empty), MARGIN, GRID_TOP, gridWidth, GREY);
            return;
        }
        graphics.enableScissor(MARGIN, GRID_TOP, MARGIN + gridWidth, bottom);
        drawn.clear();
        int made = 0;
        for (int i = scroll * columns; i < shown.size(); i++) {
            int row = i / columns - scroll;
            int x = MARGIN + (i % columns) * (THUMB + GAP);
            int y = GRID_TOP + row * (THUMB + GAP);
            if (y >= bottom) {
                break;
            }
            Picture picture = shown.get(i);
            drawn.add(picture.hash());
            graphics.fill(x, y, x + THUMB, y + THUMB, BACKDROP);
            Identifier texture = textures.get(picture.hash());
            if (texture == null && made < TEXTURES_PER_FRAME) {
                texture = texture(picture.hash());
                made++;
            }
            if (texture != null) {
                graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0, 0, THUMB, THUMB, SIDE, SIDE, SIDE, SIDE);
            }
            marks(graphics, picture, x, y);
            if (picture.hash().equals(selected)) {
                graphics.renderOutline(x - 1, y - 1, THUMB + 2, THUMB + 2, WHITE);
            }
        }
        graphics.disableScissor();
    }

    /** The corner marks: new at the top left, on the website ✔ or sent for review ⏳ at the top right. */
    private void marks(GuiGraphics graphics, Picture picture, int x, int y) {
        if (picture.firstSeen() > newSince) {
            mark(graphics, "new", x + 1, y + 1, YELLOW);
        }
        @Nullable String state = switch (picture.state()) {
            case SENT, ON_SITE -> "✔";
            case PENDING -> "⏳";
            default -> null;
        };
        if (state != null) {
            int markWidth = font.width(state);
            mark(
                    graphics,
                    state,
                    x + THUMB - markWidth - 2,
                    y + 1,
                    picture.state() == Picture.State.PENDING ? ORANGE : GREEN);
        }
    }

    private void mark(GuiGraphics graphics, String text, int x, int y, int color) {
        graphics.fill(x, y, x + font.width(text) + 2, y + LINE, MARK_BACKDROP);
        graphics.drawString(font, text, x + 1, y + 1, color);
    }

    private void renderPanel(GuiGraphics graphics) {
        Picture picture = selected();
        if (picture == null) {
            return;
        }
        int buttonsTop = height - MARGIN - 2 * BUTTON_HEIGHT - GAP;
        int room = buttonsTop - ROW - TEXT_LINES * LINE - GAP;
        int size = Math.clamp(Math.min(Math.min(MAX_PREVIEW, panelWidth), room), MIN_PREVIEW, MAX_PREVIEW);
        int x = panelX + (panelWidth - size) / 2;
        graphics.fill(x, ROW, x + size, ROW + size, BACKDROP);
        Identifier texture = textures.get(picture.hash());
        if (texture == null) {
            texture = texture(picture.hash());
        }
        if (texture != null) {
            graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, ROW, 0, 0, size, size, SIDE, SIDE, SIDE, SIDE);
        }
        int y = ROW + size + GAP;
        y = text(graphics, picture.name().isEmpty() ? "Unnamed map" : picture.name(), y, WHITE);
        y = text(graphics, picture.seen().describe() + ", " + ago(picture.lastSeen()), y, GREY);
        Link link = picture.link();
        y = text(
                graphics,
                link == null ? "Not linked to a shop's trade (optional: Link to…)" : describe(link),
                y,
                link == null ? GREY : WHITE);
        Picture.Bundle bundle = picture.bundle();
        if (bundle != null && (link == null || !link.isBundle())) {
            y = text(
                    graphics,
                    "Offered in " + Link.bundleName(bundle.type()).toLowerCase(Locale.ROOT)
                            + (bundle.name().isEmpty() ? ", " : " “" + bundle.name() + "”, ") + "map "
                            + (bundle.slot() + 1) + " of " + bundle.size(),
                    y,
                    GREY);
        }
        @Nullable String state = switch (picture.state()) {
            case SENT -> "Added to the website ✔";
            case PENDING -> "Sent for review ⏳";
            case ON_SITE -> "On the website ✔";
            default -> null;
        };
        if (state != null) {
            y = text(graphics, state, y, picture.state() == Picture.State.PENDING ? ORANGE : GREEN);
        }
        if (picture.needsLink()) {
            y = text(graphics, "Its link to the shop's trade isn't on the website yet.", y, GREY);
        }
        if (picture.hash().equals(failed)) {
            text(graphics, failure, y, ORANGE);
        }
    }

    /** Draws wrapped text in the panel, at most to the buttons; the next line's y. */
    private int text(GuiGraphics graphics, String text, int y, int color) {
        int limit = height - MARGIN - 2 * BUTTON_HEIGHT - GAP - LINE;
        int line = y;
        for (FormattedCharSequence part : font.split(Component.literal(text), panelWidth)) {
            if (line > limit) {
                break;
            }
            graphics.drawString(font, part, panelX, line, color);
            line += LINE;
        }
        return line;
    }

    /** e.g. "3d maps (Ann): Shelf for 1× Diamond block, Deal −12%" */
    private String describe(Link link) {
        MapArtLinker.Sale sale = MapArtLinker.sale(controller.deals().shops(), link);
        if (sale == null) {
            return link.describeItem() + " at " + link.x() + " " + link.y() + " " + link.z()
                    + " (not in the shop deals now)";
        }
        StringBuilder text =
                new StringBuilder(shopName(sale.shop())).append(": ").append(link.describeItem());
        ShopDeals.Offer offer = sale.offer();
        if (offer != null) {
            String price = DealText.price(offer);
            if (!price.isEmpty()) {
                text.append(" for ").append(price);
            }
            String deal = DealText.deal(offer);
            if (!deal.isEmpty()) {
                text.append(", Deal ").append(deal);
            }
        }
        return text.toString();
    }

    /** e.g. "3d maps (Ann)", "Ann", "Shop" */
    static String shopName(ShopDeals.Shop shop) {
        String name = shop.name();
        String owner = shop.owner();
        if (name != null && owner != null && !name.equals(owner)) {
            return name + " (" + owner + ")";
        }
        String seller = shop.seller();
        return seller == null ? "Shop" : seller;
    }

    private static String ago(long at) {
        long passed = Math.max(0, System.currentTimeMillis() - at);
        if (passed < MINUTE) {
            return "just now";
        }
        if (passed < HOUR) {
            return count(passed / MINUTE, "minute") + " ago";
        }
        return passed < 2 * DAY ? count(passed / HOUR, "hour") + " ago" : count(passed / DAY, "day") + " ago";
    }

    private static String count(long amount, String unit) {
        return amount + " " + unit + (amount == 1 ? "" : "s");
    }

    /** A picture's texture, made from its indices with the game's map palette; {@code null} when unreadable. */
    private @Nullable Identifier texture(String hash) {
        Identifier known = textures.get(hash);
        if (known != null || unreadable.contains(hash)) {
            return known;
        }
        byte[] colors = cache.colors(hash);
        if (colors == null || colors.length != MapColors.SIZE) {
            unreadable.add(hash);
            return null;
        }
        NativeImage image = new NativeImage(SIDE, SIDE, false);
        for (int i = 0; i < colors.length; i++) {
            int index = Byte.toUnsignedInt(colors[i]);
            image.setPixel(
                    i % SIDE, i / SIDE, index < MapColors.PALETTE_SIZE ? MapColor.getColorFromPackedId(index) : 0);
        }
        Identifier id = Identifier.fromNamespaceAndPath(PvcTradesClient.MOD_ID, "map_art/" + hash);
        minecraft.getTextureManager().register(id, new DynamicTexture(() -> "PVC Trades map art " + hash, image));
        textures.put(hash, id);
        return id;
    }

    private int maxScroll() {
        int rows = (shown.size() + columns - 1) / columns;
        int visible = Math.max(1, (height - MARGIN - GRID_TOP + GAP) / (THUMB + GAP));
        return Math.max(0, rows - visible);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        double x = event.x() - MARGIN;
        double y = event.y() - GRID_TOP;
        if (x < 0 || y < 0 || x >= gridWidth || event.y() >= height - MARGIN) {
            return false;
        }
        int column = (int) x / (THUMB + GAP);
        int row = (int) y / (THUMB + GAP) + scroll;
        int i = row * columns + column;
        if (column >= columns || i >= shown.size() || x % (THUMB + GAP) >= THUMB || y % (THUMB + GAP) >= THUMB) {
            return false;
        }
        selected = shown.get(i).hash();
        updateButtons();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX < panelX && scrollY != 0) {
            scroll = Math.clamp(scroll - (long) Math.signum(scrollY), 0, maxScroll());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void tick() {
        super.tick();
        // New pictures, a send's answer or the website's index change what it shows
        if (cache.revision() != shownRevision) {
            refresh();
        } else {
            updateButtons();
        }
        releaseUnseen();
    }

    /** Past {@link #MAX_TEXTURES}, frees the textures out of view: between frames, never while one is drawn. */
    private void releaseUnseen() {
        if (textures.size() <= MAX_TEXTURES) {
            return;
        }
        textures.entrySet().removeIf(entry -> {
            if (drawn.contains(entry.getKey()) || entry.getKey().equals(selected)) {
                return false;
            }
            minecraft.getTextureManager().release(entry.getValue());
            return true;
        });
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
