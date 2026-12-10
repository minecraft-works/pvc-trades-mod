package com.minecraftworks.pvctrades;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import com.minecraftworks.pvctrades.deals.DealText;
import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.mapart.Link;
import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapArtLinker;
import com.minecraftworks.pvctrades.mapart.Picture;
import com.minecraftworks.pvctrades.mapart.Piece;
import com.minecraftworks.pvctrades.route.Position;

/**
 * The collected map art ({@code /pvctrades maps}): a grid of thumbnails on the left, the selected picture with where
 * it was seen, its link and its buttons on the right. A larger picture (maps side by side on a wall) is one entry,
 * drawn whole; its maps aren't listed again under All. Textures come from {@link MapArtTextures}.
 */
final class MapArtScreen extends Screen {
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
    private static final String PIECE = "piece:";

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

    /** One thumbnail: a picture or a larger picture. */
    private record Entry(
            @Nullable Picture picture, @Nullable Piece piece) {
        String id() {
            Piece wall = piece;
            Picture map = picture;
            return wall != null ? PIECE + wall.key() : map != null ? map.hash() : "";
        }

        long firstSeen() {
            Piece wall = piece;
            Picture map = picture;
            return wall != null ? wall.firstSeen() : map != null ? map.firstSeen() : 0;
        }

        Picture.State state() {
            Piece wall = piece;
            Picture map = picture;
            return wall != null ? wall.state() : map != null ? map.state() : Picture.State.NEW;
        }
    }

    private final MapArtController controller;
    private final MapArtCache cache;
    private final MapArtTextures textures;
    private @Nullable Position shop;
    /** Pictures found after this are new: the gallery opened then before. */
    private final long newSince;

    private Filter filter = Filter.ALL;
    private List<Entry> shown = List.of();
    private @Nullable String selected;
    private int scroll;
    private long shownRevision = -1;
    private @Nullable String sending;
    /** The entry whose sending failed last, and why. */
    private @Nullable String failed;

    private String failure = "";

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
        this.textures = new MapArtTextures(minecraft, cache);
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
        textures.close();
    }

    /** Picks the entries of the filter and the shop, and keeps a selection. */
    private void refresh() {
        shownRevision = cache.revision();
        List<Entry> entries = new ArrayList<>();
        Position only = shop;
        if (filter != Filter.FOR_SALE) {
            for (Piece piece : cache.pieces()) {
                if ((filter == Filter.ALL || piece.firstSeen() > newSince) && (only == null || sells(piece, only))) {
                    entries.add(new Entry(null, piece));
                }
            }
        }
        // A larger picture's maps are in it; For sale lists every linked map, as shops sell them one by one
        Set<String> inPieces = filter == Filter.FOR_SALE ? Set.of() : cache.pieceHashes();
        for (Picture picture : cache.pictures()) {
            Link link = picture.link();
            boolean matches = switch (filter) {
                case FOR_SALE -> link != null;
                case NEW -> picture.firstSeen() > newSince;
                case ALL -> true;
            };
            if (matches && !inPieces.contains(picture.hash()) && (only == null || (link != null && link.isAt(only)))) {
                entries.add(new Entry(picture, null));
            }
        }
        entries.sort(Comparator.comparingLong(Entry::firstSeen).reversed());
        shown = List.copyOf(entries);
        String current = selected;
        if (current == null || shown.stream().noneMatch(entry -> entry.id().equals(current))) {
            selected = shown.isEmpty() ? null : shown.getFirst().id();
        }
        scroll = Math.clamp(scroll, 0, maxScroll());
        updateButtons();
    }

    /** Whether a shop sells one of a larger picture's maps. */
    private boolean sells(Piece piece, Position at) {
        for (String hash : piece.layout().hashes()) {
            Picture picture = cache.picture(hash);
            Link link = picture == null ? null : picture.link();
            if (link != null && link.isAt(at)) {
                return true;
            }
        }
        return false;
    }

    private @Nullable Entry selected() {
        String id = selected;
        if (id == null) {
            return null;
        }
        if (id.startsWith(PIECE)) {
            Piece piece = cache.piece(id.substring(PIECE.length()));
            return piece == null ? null : new Entry(null, piece);
        }
        Picture picture = cache.picture(id);
        return picture == null ? null : new Entry(picture, null);
    }

    private void updateButtons() {
        Button addButton = add;
        Button linkButton = linkTo;
        Button forgetButton = forget;
        if (addButton == null || linkButton == null || forgetButton == null) {
            return;
        }
        Entry entry = selected();
        Picture picture = entry == null ? null : entry.picture();
        Piece piece = entry == null ? null : entry.piece();
        forgetButton.active = entry != null;
        linkButton.active = picture != null;
        linkButton.setTooltip(Tooltip.create(Component.literal(
                piece != null
                        ? "A larger picture's maps are linked one by one: find them under For sale."
                        : "Choose the map or bundle of a listed shop nearby that this picture shows.")));
        if (piece != null) {
            updateAddPiece(addButton, piece);
            return;
        }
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

    private void updateAddPiece(Button addButton, Piece piece) {
        String progress = controller.pieceProgress(piece.key());
        addButton.setMessage(Component.literal(progress != null ? progress : stateLabel(piece.state())));
        addButton.active = progress == null && piece.canAdd() && controller.canSend();
        addButton.setTooltip(
                !piece.canAdd() || progress != null
                        ? null
                        : Tooltip.create(Component.literal(
                                controller.canSend()
                                        ? "Adds its " + piece.layout().maps() + " maps and how they hang together to"
                                                + " the PVC Trades website, for everyone."
                                        : "Pair this game with PVC Trades first: /pvctrades pair <code>.")));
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
        return linkPending ? "Link sent ✔" : stateLabel(picture.state());
    }

    private static String stateLabel(Picture.State state) {
        return switch (state) {
            case NEW, FORGOTTEN -> "Add to PVC Trades";
            case SENT -> "Added ✔";
            case PENDING -> "Sent for review ✔";
            case ON_SITE -> "On the website ✔";
        };
    }

    private void add() {
        Entry entry = selected();
        if (entry == null) {
            return;
        }
        String id = entry.id();
        failed = null;
        Piece piece = entry.piece();
        Picture picture = entry.picture();
        if (piece != null) {
            controller.sendPiece(piece, (sent, message) -> done(id, sent, message));
        } else if (picture != null) {
            sending = picture.hash();
            controller.send(picture, (sent, message) -> {
                sending = null;
                done(id, sent, message);
            });
        }
        updateButtons();
    }

    private void done(String id, MapArtController.Sent sent, String message) {
        if (sent == MapArtController.Sent.FAILED) {
            failure = message;
            failed = id;
        }
        updateButtons();
    }

    private void linkTo() {
        Entry entry = selected();
        Picture picture = entry == null ? null : entry.picture();
        if (picture != null) {
            minecraft.setScreen(new MapArtLinkScreen(this, controller, picture));
        }
    }

    private void forget() {
        Entry entry = selected();
        if (entry == null) {
            return;
        }
        Piece piece = entry.piece();
        Picture picture = entry.picture();
        if (piece != null) {
            cache.forgetPiece(piece.key(), System.currentTimeMillis());
        } else if (picture != null) {
            textures.release(picture.hash());
            cache.forget(picture.hash(), System.currentTimeMillis());
        }
        selected = null;
        refresh();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        textures.startFrame();
        graphics.drawCenteredString(font, title, width / 2, MARGIN, WHITE);
        renderPanel(graphics);
        renderGrid(graphics);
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
        for (int i = scroll * columns; i < shown.size(); i++) {
            int row = i / columns - scroll;
            int x = MARGIN + (i % columns) * (THUMB + GAP);
            int y = GRID_TOP + row * (THUMB + GAP);
            if (y >= bottom) {
                break;
            }
            Entry entry = shown.get(i);
            graphics.fill(x, y, x + THUMB, y + THUMB, BACKDROP);
            draw(graphics, entry, x, y, THUMB, false);
            marks(graphics, entry, x, y);
            if (entry.id().equals(selected)) {
                graphics.renderOutline(x - 1, y - 1, THUMB + 2, THUMB + 2, WHITE);
            }
        }
        graphics.disableScissor();
    }

    private void draw(GuiGraphics graphics, Entry entry, int x, int y, int size, boolean now) {
        Piece piece = entry.piece();
        Picture picture = entry.picture();
        if (piece != null) {
            textures.drawPiece(graphics, piece.layout(), x, y, size, now);
        } else if (picture != null) {
            textures.draw(graphics, picture.hash(), 0, x, y, size, now);
        }
    }

    /** The corner marks: new at the top left, on the website ✔ or sent for review ⏳ at the top right, a size. */
    private void marks(GuiGraphics graphics, Entry entry, int x, int y) {
        if (entry.firstSeen() > newSince) {
            mark(graphics, "new", x + 1, y + 1, YELLOW);
        }
        @Nullable String state = switch (entry.state()) {
            case SENT, ON_SITE -> "✔";
            case PENDING -> "⏳";
            default -> null;
        };
        if (state != null) {
            mark(
                    graphics,
                    state,
                    x + THUMB - font.width(state) - 2,
                    y + 1,
                    entry.state() == Picture.State.PENDING ? ORANGE : GREEN);
        }
        Piece piece = entry.piece();
        if (piece != null) {
            mark(graphics, piece.layout().width() + "×" + piece.layout().height(), x + 1, y + THUMB - LINE - 1, WHITE);
        }
    }

    private void mark(GuiGraphics graphics, String text, int x, int y, int color) {
        graphics.fill(x, y, x + font.width(text) + 2, y + LINE, MARK_BACKDROP);
        graphics.drawString(font, text, x + 1, y + 1, color);
    }

    private void renderPanel(GuiGraphics graphics) {
        Entry entry = selected();
        if (entry == null) {
            return;
        }
        int buttonsTop = height - MARGIN - 2 * BUTTON_HEIGHT - GAP;
        int room = buttonsTop - ROW - TEXT_LINES * LINE - GAP;
        int size = Math.clamp(Math.min(Math.min(MAX_PREVIEW, panelWidth), room), MIN_PREVIEW, MAX_PREVIEW);
        int x = panelX + (panelWidth - size) / 2;
        graphics.fill(x, ROW, x + size, ROW + size, BACKDROP);
        draw(graphics, entry, x, ROW, size, true);
        int y = ROW + size + GAP;
        Piece piece = entry.piece();
        Picture picture = entry.picture();
        if (piece != null) {
            y = text(graphics, piece.name().isEmpty() ? "Unnamed picture" : piece.name(), y, WHITE);
            y = text(graphics, piece.layout().describe(), y, GREY);
            y = text(graphics, piece.seen().describe() + " (top left), " + ago(piece.lastSeen()), y, GREY);
        } else if (picture != null) {
            y = pictureText(graphics, picture, y);
        }
        @Nullable String state = switch (entry.state()) {
            case SENT -> "Added to the website ✔";
            case PENDING -> "Sent for review ⏳";
            case ON_SITE -> "On the website ✔";
            default -> null;
        };
        if (state != null) {
            y = text(graphics, state, y, entry.state() == Picture.State.PENDING ? ORANGE : GREEN);
        }
        if (picture != null && picture.needsLink()) {
            y = text(graphics, "Its link to the shop's trade isn't on the website yet.", y, GREY);
        }
        if (entry.id().equals(failed)) {
            text(graphics, failure, y, ORANGE);
        }
    }

    private int pictureText(GuiGraphics graphics, Picture picture, int top) {
        int y = text(graphics, picture.name().isEmpty() ? "Unnamed map" : picture.name(), top, WHITE);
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
        return y;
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
        selected = shown.get(i).id();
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
        textures.trim();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
