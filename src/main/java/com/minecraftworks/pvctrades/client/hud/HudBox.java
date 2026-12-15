package com.minecraftworks.pvctrades.client.hud;

/** A rectangle on the HUD, in GUI pixels (right and bottom exclusive). */
record HudBox(int left, int top, int right, int bottom) {
    boolean overlaps(HudBox other) {
        return left < other.right && other.left < right && top < other.bottom && other.top < bottom;
    }

    HudBox moveBy(int dx, int dy) {
        return new HudBox(left + dx, top + dy, right + dx, bottom + dy);
    }

    /** This box moved inside a screen of the given size, as little as needed. */
    HudBox within(int width, int height) {
        int dx = Math.max(0, -left) - Math.max(0, right - width);
        int dy = Math.max(0, -top) - Math.max(0, bottom - height);
        return moveBy(dx, dy);
    }
}
