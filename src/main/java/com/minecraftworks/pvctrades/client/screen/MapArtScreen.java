package com.minecraftworks.pvctrades.client.screen;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import com.minecraftworks.pvctrades.client.mapart.MapArtController;
import com.minecraftworks.pvctrades.mapart.Link;
import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapArtColors;
import com.minecraftworks.pvctrades.mapart.MapArtIndex;
import com.minecraftworks.pvctrades.mapart.MapArtListing;
import com.minecraftworks.pvctrades.mapart.Picture;
import com.minecraftworks.pvctrades.mapart.SendProgress;

/**
 * The map art collected ({@code /pvctrades maps}): one line per picture or larger picture (name, size, status,
 * when seen) in a scrolling list with a search box, and a small preview of the selected one. Everything is sent by
 * itself; this only shows how far it got. Textures: only the preview's ({@link MapArtPreview}).
 */
public final class MapArtScreen extends Screen {
    private static final int MARGIN = 8;
    private static final int LINE = 10;
    private static final int ROW = 12;
    private static final int SEARCH_TOP = 32;
    private static final int LIST_TOP = 52;
    private static final int BOTTOM = 30;
    private static final int BUTTON_WIDTH = 150;
    private static final int BUTTON_HEIGHT = 20;
    private static final int MIN_PANEL = 120;
    private static final int MAX_PANEL = 240;
    private static final double PANEL_SHARE = 0.35;
    private static final int MAX_PREVIEW = 128;
    /** The list is looked at again this often (ticks), for the statuses the send queue changes. */
    private static final int REFRESH_TICKS = 20;

    private static final int AGE_WIDTH = 34;
    /** Wide enough for "sent · shows soon"; "part of …" is cut to it. */
    private static final int STATUS_WIDTH = 84;

    private static final int SIZE_WIDTH = 34;
    private static final int COLUMN_GAP = 4;

    private static final int BAR_HEIGHT = 2;
    private static final int TRACK = 0x80000000;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREY = 0xFFAAAAAA;
    private static final int GREEN = 0xFF55FF55;
    private static final int YELLOW = 0xFFFFFF55;
    private static final int AQUA = 0xFF55FFFF;
    private static final int ORANGE = 0xFFFFAA00;

    private static final long MINUTE = 60_000;
    private static final long HOUR = 60 * MINUTE;
    private static final long DAY = 24 * HOUR;

    private final MapArtController controller;
    private final MapArtCache cache;
    private final MapArtPreview preview;
    private List<MapArtListing.Row> rows = List.of();
    private String summary = "";
    private long shownRevision = -1;
    private @Nullable MapArtIndex shownIndex;
    private int ticks;
    private @Nullable RowList list;
    private @Nullable EditBox search;
    private MapArtListing.@Nullable Row selected;
    private int panelX;
    private int panelWidth;
    private SendProgress.View progress = SendProgress.View.IDLE;
    private String progressText = "";
    private int progressWidth;

    public MapArtScreen(MapArtController controller, MapArtCache cache, MapArtColors colors) {
        super(Component.literal("Map art"));
        this.controller = controller;
        this.cache = cache;
        this.preview = new MapArtPreview(Minecraft.getInstance(), colors);
    }

    @Override
    protected void init() {
        panelWidth = Math.clamp((int) (width * PANEL_SHARE), MIN_PANEL, MAX_PANEL);
        panelX = width - MARGIN - panelWidth;
        int listWidth = panelX - 2 * MARGIN;
        String query = search == null ? "" : search.getValue();
        EditBox box = new EditBox(font, MARGIN, SEARCH_TOP, listWidth, BUTTON_HEIGHT - 4, Component.literal("Search"));
        box.setHint(Component.literal("Search names or status"));
        box.setValue(query);
        box.setResponder(text -> show());
        search = addRenderableWidget(box);
        RowList rowList = new RowList(minecraft, listWidth, height - LIST_TOP - BOTTOM, LIST_TOP);
        rowList.setX(MARGIN);
        list = addRenderableWidget(rowList);
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, pressed -> onClose())
                .bounds((width - BUTTON_WIDTH) / 2, height - BUTTON_HEIGHT - MARGIN / 2, BUTTON_WIDTH, BUTTON_HEIGHT)
                .build());
        setInitialFocus(box);
        shownRevision = -1;
        refresh();
    }

    @Override
    public void tick() {
        if (++ticks % REFRESH_TICKS == 0) {
            refresh();
        }
    }

    /** Reads the cache again when it or the website's index changed, and the statuses' counts. */
    private void refresh() {
        MapArtIndex index = controller.index();
        if (cache.revision() != shownRevision || !Objects.equals(index, shownIndex)) {
            shownRevision = cache.revision();
            shownIndex = index;
            rows = MapArtListing.rows(cache, index);
            show();
        }
        Map<MapArtListing.Status, Integer> counts = MapArtListing.counts(rows, this::status);
        summary = MapArtListing.summary(rows.size(), counts);
    }

    /** Fills the list with the rows the search finds, keeping the selected one. */
    private void show() {
        RowList shown = list;
        if (shown == null) {
            return;
        }
        String query = search == null ? "" : search.getValue();
        List<Line> lines = new ArrayList<>();
        Line keep = null;
        for (MapArtListing.Row row : MapArtListing.search(rows, query, this::status, System.currentTimeMillis())) {
            Line entry = new Line(row);
            lines.add(entry);
            MapArtListing.Row current = selected;
            if (current != null && current.id().equals(row.id())) {
                keep = entry;
            }
        }
        shown.replaceEntries(lines);
        shown.setSelected(keep != null || lines.isEmpty() ? keep : lines.getFirst());
    }

    private MapArtListing.Status status(MapArtListing.Row row) {
        return row.status(controller::isQueued, controller::failure);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        graphics.text(font, title, MARGIN, MARGIN, WHITE);
        sending(graphics);
        graphics.text(font, summary, MARGIN, MARGIN + LINE + 2, GREY);
        String reason = controller.notSending();
        int y = SEARCH_TOP;
        if (reason != null) {
            y = text(graphics, reason, y, ORANGE) + LINE / 2;
        }
        MapArtListing.Row row = selected;
        if (row == null) {
            text(
                    graphics,
                    rows.isEmpty() ? "Walk past map art: it is collected by itself." : "Select a line.",
                    y,
                    GREY);
            return;
        }
        int size = Math.min(Math.min(panelWidth, MAX_PREVIEW), height - y - BOTTOM - 6 * LINE);
        if (size > 0) {
            y += preview.draw(graphics, row.id(), row.layout(), panelX, y, size) + LINE / 2;
        }
        details(graphics, row, y);
    }

    /**
     * How sending goes, right of the title where the list ends: "Sending 12 / 40 · ~1 min" over a thin bar, or "All
     * sent" (nothing when the game can't send: the panel says why).
     */
    private void sending(GuiGraphicsExtractor graphics) {
        SendProgress.View sending = controller.progress();
        if (!sending.active() && controller.notSending() != null) {
            return;
        }
        if (!sending.equals(progress) || progressText.isEmpty()) {
            progress = sending;
            progressText = sending.text();
            progressWidth = font.width(progressText);
        }
        int color = switch (sending.kind()) {
            case SENDING -> AQUA;
            case IDLE -> GREEN;
            case WAITING, PAUSED -> ORANGE;
        };
        int left = panelX - MARGIN - progressWidth;
        graphics.text(font, progressText, left, MARGIN, color, true);
        if (sending.active()) {
            int bar = MARGIN + font.lineHeight + 1;
            graphics.fill(left, bar, left + progressWidth, bar + BAR_HEIGHT, TRACK);
            graphics.fill(left, bar, left + Math.round(progressWidth * sending.fraction()), bar + BAR_HEIGHT, color);
        }
    }

    private void details(GuiGraphicsExtractor graphics, MapArtListing.Row row, int top) {
        int y = text(graphics, row.name().isEmpty() ? "Unnamed" : row.name(), top, WHITE);
        if (row.piece()) {
            y = text(graphics, row.layout().describe(), y, GREY);
        }
        MapArtListing.Status status = status(row);
        String failure = row.site() ? null : controller.failure(row.id());
        String said = row.site() ? "On the website, as laid out there" : describe(row, status);
        Picture picture = row.piece() ? null : cache.picture(row.id());
        if (picture != null && picture.isUnlocked()) {
            said += " · unlocked map: may change";
        }
        y = text(graphics, failure == null ? said : "Failed: " + failure, y, color(status));
        Picture.Seen seen = row.seen();
        if (seen != null) {
            String age = ago(row.lastSeen());
            y = text(
                    graphics,
                    "Seen " + seen.describe() + ", " + (age.equals("now") ? "just now" : age + " ago"),
                    y,
                    GREY);
        }
        Link link = row.link();
        if (link != null) {
            text(
                    graphics,
                    "For sale: " + link.describeItem() + " at " + link.x() + " " + link.y() + " " + link.z(),
                    y,
                    GREY);
        }
    }

    private static String describe(MapArtListing.Row row, MapArtListing.Status status) {
        return switch (status) {
            case ON_SITE -> "On the PVC Trades website";
            case SENT ->
                row.statusText(status, System.currentTimeMillis()).equals(status.label())
                        ? "Sent to the website"
                        : "Sent: on the website within about 20 minutes";
            case COVERED ->
                "Sent, but the website shows its maps in “" + row.coveredBy()
                        + "”, laid out by hand there. Not sent again.";
            case REMOVED -> "Removed on the website. Not sent again.";
            case WAITING -> "Sent, waiting for review";
            case SENDING -> "Waiting to be sent";
            case FAILED -> "Could not be sent";
            case NEW -> "Not sent yet";
        };
    }

    /** Draws wrapped text in the panel; the next line's y. */
    private int text(GuiGraphicsExtractor graphics, String text, int y, int color) {
        int line = y;
        for (FormattedCharSequence part : font.split(Component.literal(text), panelWidth)) {
            graphics.text(font, part, panelX, line, color);
            line += LINE;
        }
        return line;
    }

    @Override
    public void removed() {
        super.removed();
        preview.close();
    }

    /** How many lines the list shows (for the game test). */
    public int shownRows() {
        RowList shown = list;
        return shown == null ? 0 : shown.children().size();
    }

    private static int color(MapArtListing.Status status) {
        return switch (status) {
            case ON_SITE, SENT -> GREEN;
            case WAITING -> YELLOW;
            case SENDING -> AQUA;
            case FAILED -> ORANGE;
            case NEW, COVERED, REMOVED -> GREY;
        };
    }

    /** e.g. "now", "5m", "3h", "2d" */
    private static String ago(long at) {
        long passed = Math.max(0, System.currentTimeMillis() - at);
        if (passed < MINUTE) {
            return "now";
        }
        if (passed < HOUR) {
            return passed / MINUTE + "m";
        }
        return passed < DAY ? passed / HOUR + "h" : passed / DAY + "d";
    }

    /** The list: only the lines in view are drawn, however many there are. */
    private final class RowList extends ObjectSelectionList<Line> {
        RowList(Minecraft minecraft, int width, int height, int y) {
            super(minecraft, width, height, y, ROW);
        }

        @Override
        public int getRowWidth() {
            return width - 2 * MARGIN;
        }

        @Override
        protected int scrollBarX() {
            return getRight() - MARGIN + 2;
        }

        @Override
        public void setSelected(@Nullable Line entry) {
            super.setSelected(entry);
            selected = entry == null ? null : entry.row;
        }
    }

    /** One line: name, size, status, when last seen. */
    private final class Line extends ObjectSelectionList.Entry<Line> {
        private final MapArtListing.Row row;

        Line(MapArtListing.Row row) {
            this.row = row;
        }

        @Override
        public void extractContent(
                GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float partialTick) {
            int x = getContentX();
            int y = getContentY() + 1;
            int right = getContentRight();
            int nameWidth = Math.max(0, right - x - AGE_WIDTH - STATUS_WIDTH - SIZE_WIDTH - 3 * COLUMN_GAP);
            String name = row.name().isEmpty() ? "Unnamed" : row.name();
            graphics.text(
                    font,
                    font.plainSubstrByWidth(name, nameWidth),
                    x,
                    y,
                    row.name().isEmpty() ? GREY : WHITE);
            int statusX = right - AGE_WIDTH - COLUMN_GAP - STATUS_WIDTH;
            graphics.text(font, row.size(), statusX - COLUMN_GAP - SIZE_WIDTH, y, GREY);
            MapArtListing.Status status = status(row);
            String said = row.statusText(status, System.currentTimeMillis());
            graphics.text(font, font.plainSubstrByWidth(said, STATUS_WIDTH), statusX, y, color(status));
            String age = ago(row.lastSeen());
            graphics.text(font, age, right - font.width(age), y, GREY);
        }

        @Override
        public Component getNarration() {
            return Component.literal((row.name().isEmpty() ? "Unnamed" : row.name()) + ", "
                    + row.statusText(status(row), System.currentTimeMillis()));
        }
    }
}
