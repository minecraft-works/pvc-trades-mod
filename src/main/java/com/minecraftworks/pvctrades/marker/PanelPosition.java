package com.minecraftworks.pvctrades.marker;

/** Where the route panel goes on the screen. */
public enum PanelPosition {
    /** Left, a third down: below a minimap in the top left corner. */
    LEFT,
    TOP_LEFT,
    TOP_RIGHT,
    /** Right, a third down. */
    RIGHT;

    /**
     * The panel's top left corner.
     *
     * @param width  the panel's width on the screen
     * @param height the panel's height on the screen
     * @return {x, y} in GUI pixels
     */
    public int[] place(int screenWidth, int screenHeight, int width, int height, int margin) {
        boolean right = this == TOP_RIGHT || this == RIGHT;
        boolean top = this == TOP_LEFT || this == TOP_RIGHT;
        int x = right ? screenWidth - margin - width : margin;
        int y = top ? margin : Math.max(margin, (screenHeight - height) / 3);
        return new int[] {x, y};
    }
}
