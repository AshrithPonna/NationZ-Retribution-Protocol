package tools;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Builds a labeled contact-sheet montage of a sprite sheet: every tile is
 * cropped, upscaled with nearest-neighbour (keeps pixel art crisp), placed on a
 * checkerboard (so transparency is visible) and tagged with its grid coordinate
 * "rR cC". Row and column headers are printed along the top/left margins.
 *
 * Usage: java ContactSheet <tileW> <tileH> <zoom> <sheet.png> [...]
 * Writes "contact_<name>.png" next to each input sheet.
 */
public class ContactSheet {

    public static void main(String[] args) throws Exception {
        int tileW = Integer.parseInt(args[0]);
        int tileH = Integer.parseInt(args[1]);
        int zoom = Integer.parseInt(args[2]);
        for (int a = 3; a < args.length; a++) {
            build(args[a], tileW, tileH, zoom);
        }
    }

    static void build(String path, int tileW, int tileH, int zoom) throws Exception {
        BufferedImage sheet = ImageIO.read(new File(path));
        int cols = sheet.getWidth() / tileW;
        int rows = sheet.getHeight() / tileH;

        int cellW = tileW * zoom;
        int cellH = tileH * zoom;
        int gap = 8;
        int marginL = 56;
        int marginT = 26;

        int canvasW = marginL + cols * (cellW + gap) + gap;
        int canvasH = marginT + rows * (cellH + gap) + gap;

        BufferedImage out = new BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setColor(new Color(40, 40, 40));
        g.fillRect(0, 0, canvasW, canvasH);

        Font hdrFont = new Font("Monospaced", Font.BOLD, 13);
        Font tagFont = new Font("Monospaced", Font.BOLD, Math.min(20, cellH / 3));
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        // Column headers
        g.setColor(new Color(255, 220, 120));
        g.setFont(hdrFont);
        for (int c = 0; c < cols; c++) {
            int x = marginL + c * (cellW + gap) + gap;
            g.drawString("c" + c, x + 4, marginT - 10);
        }

        for (int r = 0; r < rows; r++) {
            int y = marginT + r * (cellH + gap) + gap;
            // Row header
            g.setColor(new Color(255, 220, 120));
            g.setFont(hdrFont);
            g.drawString("r" + r, 8, y + 14);

            for (int c = 0; c < cols; c++) {
                int x = marginL + c * (cellW + gap) + gap;
                drawChecker(g, x, y, cellW, cellH);

                // Tile image, nearest-neighbour upscale.
                BufferedImage tile = sheet.getSubimage(c * tileW, r * tileH, tileW, tileH);
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g.drawImage(tile, x, y, cellW, cellH, null);

                // Border
                g.setColor(new Color(90, 90, 90));
                g.drawRect(x, y, cellW, cellH);

                // Coordinate tag, with a small backing box for readability.
                String tag = r + "," + c;
                g.setFont(tagFont);
                int tw = g.getFontMetrics().stringWidth(tag);
                int th = g.getFontMetrics().getHeight();
                g.setColor(new Color(0, 0, 0, 170));
                g.fillRect(x, y + cellH - th, tw + 6, th);
                g.setColor(new Color(120, 255, 120));
                g.drawString(tag, x + 3, y + cellH - 4);
            }
        }
        g.dispose();

        String base = new File(path).getName();
        int dot = base.lastIndexOf('.');
        String name = dot > 0 ? base.substring(0, dot) : base;
        File outFile = new File(new File(path).getParentFile(), "contact_" + name + ".png");
        ImageIO.write(out, "png", outFile);
        System.out.println("Wrote " + outFile.getAbsolutePath()
                + " (" + canvasW + "x" + canvasH + ", grid " + cols + "x" + rows + ")");
    }

    static void drawChecker(Graphics2D g, int x, int y, int w, int h) {
        int s = 12;
        for (int yy = 0; yy < h; yy += s) {
            for (int xx = 0; xx < w; xx += s) {
                boolean dark = (((x + xx) / s) + ((y + yy) / s)) % 2 == 0;
                g.setColor(dark ? new Color(200, 200, 200) : new Color(250, 250, 250));
                g.fillRect(x + xx, y + yy, Math.min(s, w - xx), Math.min(s, h - yy));
            }
        }
    }
}
