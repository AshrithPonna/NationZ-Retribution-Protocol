package com.nationz.game;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

/**
 * Loads a sprite sheet and slices it into fixed-size tiles on a uniform grid.
 */
public class SpriteSheet {

    private final BufferedImage sheet;
    private final int tileWidth;
    private final int tileHeight;

    public SpriteSheet(BufferedImage sheet, int tileWidth, int tileHeight) {
        this.sheet = sheet;
        this.tileWidth = tileWidth;
        this.tileHeight = tileHeight;
    }

    public static SpriteSheet load(String path, int tileWidth, int tileHeight) {
        try {
            BufferedImage img = ImageIO.read(new File(path));
            if (img == null) {
                throw new IOException("Unreadable image: " + path);
            }
            return new SpriteSheet(img, tileWidth, tileHeight);
        } catch (IOException e) {
            throw new RuntimeException("Failed to load sprite sheet: " + path, e);
        }
    }

    public int columns() {
        return sheet.getWidth() / tileWidth;
    }

    public int rows() {
        return sheet.getHeight() / tileHeight;
    }

    /**
     * Extracts a single sprite tile at the given column/row, copied into an
     * independent ARGB image so it can be cached safely.
     */
    public BufferedImage getCroppedSprite(int col, int row) {
        int x = col * tileWidth;
        int y = row * tileHeight;
        BufferedImage tile = new BufferedImage(tileWidth, tileHeight, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = tile.createGraphics();
        g.drawImage(sheet, 0, 0, tileWidth, tileHeight, x, y, x + tileWidth, y + tileHeight, null);
        g.dispose();
        return tile;
    }
}
