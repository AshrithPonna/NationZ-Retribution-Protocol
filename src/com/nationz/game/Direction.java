package com.nationz.game;

/**
 * Cardinal facing directions for a top-down sprite. Each direction maps to a
 * row in the sprite sheet. If the orientation/animation of a given row looks
 * wrong in-game, just change its row index here.
 */
public enum Direction {
    DOWN(0),
    LEFT(1),
    RIGHT(2),
    UP(3);

    /** Row index in the sprite sheet for this facing. */
    public final int sheetRow;

    Direction(int sheetRow) {
        this.sheetRow = sheetRow;
    }
}
