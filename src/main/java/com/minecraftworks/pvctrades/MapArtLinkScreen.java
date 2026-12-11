package com.minecraftworks.pvctrades;

import java.util.List;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import com.minecraftworks.pvctrades.deals.DealText;
import com.minecraftworks.pvctrades.mapart.Link;
import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapArtLinker;
import com.minecraftworks.pvctrades.mapart.Picture;

/**
 * "Link to…": the map and bundle trades of the listed shops near where a picture was seen, one button each (a
 * bundle with each of its slots, or a question for the slot when its size isn't known), to link the picture by
 * hand or change a wrong link.
 */
final class MapArtLinkScreen extends Screen {
    private static final int ROW = 24;
    private static final int TOP = 44;
    private static final int BOTTOM = 32;
    private static final int BUTTON_HEIGHT = 20;
    private static final int MAX_WIDTH = 360;
    private static final int SMALL = 80;
    private static final int GAP = 4;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREY = 0xFFAAAAAA;

    private final MapArtScreen parent;
    private final MapArtController controller;
    private final Picture picture;
    private final List<MapArtLinker.Choice> choices;
    private int page;
    /** A bundle whose slot the player is asked for. */
    private MapArtLinker.@Nullable Choice asking;

    private String problem = "";

    MapArtLinkScreen(MapArtScreen parent, MapArtController controller, Picture picture) {
        super(Component.literal("Link to…"));
        this.parent = parent;
        this.controller = controller;
        this.picture = picture;
        MapArtCache cache = controller.cache();
        this.choices = MapArtLinker.choices(
                controller.deals().shops(), picture.seen().place(), cache == null ? List.of() : cache.links());
    }

    @Override
    protected void init() {
        int buttonWidth = Math.min(MAX_WIDTH, width - 2 * GAP * 4);
        int x = (width - buttonWidth) / 2;
        MapArtLinker.Choice slotOf = asking;
        if (slotOf != null) {
            askSlot(slotOf, x);
            return;
        }
        int rows = Math.max(1, (height - TOP - BOTTOM) / ROW);
        int pages = Math.max(1, (choices.size() + rows - 1) / rows);
        page = Math.clamp(page, 0, pages - 1);
        Link current = picture.link();
        for (int i = page * rows; i < Math.min(choices.size(), (page + 1) * rows); i++) {
            MapArtLinker.Choice choice = choices.get(i);
            boolean chosen = current != null && current.sameItem(choice.link());
            String label = (chosen ? "✔ " : "") + label(choice);
            addRenderableWidget(Button.builder(
                            Component.literal(font.plainSubstrByWidth(label, buttonWidth - 8)),
                            pressed -> choose(choice))
                    .bounds(x, TOP + (i - page * rows) * ROW, buttonWidth, BUTTON_HEIGHT)
                    .build());
        }
        int bottom = height - BOTTOM + (BOTTOM - BUTTON_HEIGHT) / 2;
        int third = (buttonWidth - 2 * GAP) / 3;
        Button previous = addRenderableWidget(Button.builder(Component.literal("< Previous"), pressed -> {
                    page--;
                    rebuildWidgets();
                })
                .bounds(x, bottom, third, BUTTON_HEIGHT)
                .build());
        previous.active = page > 0;
        addRenderableWidget(Button.builder(Component.literal(current == null ? "Cancel" : "Unlink"), pressed -> {
                    if (current != null) {
                        controller.link(picture, null);
                    }
                    onClose();
                })
                .bounds(x + third + GAP, bottom, third, BUTTON_HEIGHT)
                .build());
        Button next = addRenderableWidget(Button.builder(Component.literal("Next >"), pressed -> {
                    page++;
                    rebuildWidgets();
                })
                .bounds(x + buttonWidth - third, bottom, third, BUTTON_HEIGHT)
                .build());
        next.active = page < pages - 1;
    }

    /** Two numbers: which map of the bundle it is, and how many maps the bundle holds. */
    private void askSlot(MapArtLinker.Choice choice, int x) {
        int y = height / 2 - BUTTON_HEIGHT;
        EditBox slot = new EditBox(font, x, y, SMALL, BUTTON_HEIGHT, Component.literal("Map"));
        EditBox size = new EditBox(font, x + SMALL + GAP * 6, y, SMALL, BUTTON_HEIGHT, Component.literal("of"));
        for (EditBox box : List.of(slot, size)) {
            box.setMaxLength(2);
            box.setFilter(text -> text.matches("\\d{0,2}"));
            addRenderableWidget(box);
        }
        slot.setHint(Component.literal("1"));
        size.setHint(Component.literal(String.valueOf(Link.MAX_PARTS)));
        Picture.Bundle bundle = picture.bundle();
        if (bundle != null
                && bundle.type().equals(choice.link().type())
                && bundle.name().equals(choice.link().name())) {
            slot.setValue(String.valueOf(bundle.slot() + 1));
            size.setValue(String.valueOf(bundle.size()));
        }
        int below = y + BUTTON_HEIGHT + GAP * 2;
        addRenderableWidget(Button.builder(Component.literal("Link"), pressed -> {
                    Integer part = number(slot.getValue());
                    Integer parts = number(size.getValue());
                    if (part == null || parts == null || part < 1 || part > parts || parts > Link.MAX_PARTS) {
                        problem = "Map 1 to " + Link.MAX_PARTS + ", at most the bundle's number of maps.";
                        return;
                    }
                    controller.link(
                            picture,
                            Link.bundle(
                                    choice.shop().place(),
                                    choice.link().type(),
                                    choice.link().name(),
                                    part - 1,
                                    parts,
                                    Link.Source.HAND));
                    onClose();
                })
                .bounds(x, below, SMALL, BUTTON_HEIGHT)
                .build());
        addRenderableWidget(Button.builder(Component.literal("Back"), pressed -> {
                    asking = null;
                    problem = "";
                    rebuildWidgets();
                })
                .bounds(x + SMALL + GAP * 6, below, SMALL, BUTTON_HEIGHT)
                .build());
    }

    private void choose(MapArtLinker.Choice choice) {
        if (choice.asksForSlot()) {
            asking = choice;
            rebuildWidgets();
            return;
        }
        controller.link(picture, choice.link());
        onClose();
    }

    /** e.g. "3d maps (Ann) · Shelf · 1× Diamond block · 6 m" */
    private static String label(MapArtLinker.Choice choice) {
        String price = DealText.price(choice.offer());
        return MapArtScreen.shopName(choice.shop()) + " · " + choice.link().describeItem()
                + (price.isEmpty() ? "" : " · " + price) + " · " + Math.round(choice.distance()) + " m";
    }

    private static @Nullable Integer number(String text) {
        return text.isEmpty() ? null : Integer.valueOf(text);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, GAP * 2, WHITE);
        String name = picture.name().isEmpty() ? "Unnamed map" : picture.name();
        MapArtLinker.Choice slotOf = asking;
        if (slotOf != null) {
            int y = height / 2 - BUTTON_HEIGHT;
            int x = (width - Math.min(MAX_WIDTH, width - 2 * GAP * 4)) / 2;
            graphics.drawCenteredString(
                    font,
                    "Which map of " + slotOf.link().describeItem() + " (" + MapArtScreen.shopName(slotOf.shop())
                            + ") is “" + name + "”?",
                    width / 2,
                    y - GAP * 6,
                    WHITE);
            graphics.drawString(font, "of", x + SMALL + GAP * 2, y + GAP + 2, GREY);
            graphics.drawCenteredString(font, problem, width / 2, y + 2 * BUTTON_HEIGHT + GAP * 4, GREY);
            return;
        }
        graphics.drawCenteredString(
                font,
                choices.isEmpty()
                        ? "No listed shop within " + Math.round(MapArtLinker.CHOICE_DISTANCE)
                                + " blocks of where it was seen sells map art."
                        : "“" + name + "”: the map art of the listed shops within "
                                + Math.round(MapArtLinker.CHOICE_DISTANCE) + " blocks of where it was seen",
                width / 2,
                GAP * 2 + 14,
                GREY);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
