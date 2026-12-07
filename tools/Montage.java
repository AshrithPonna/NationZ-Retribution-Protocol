package tools;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Montage a horizontal sprite strip into a wrapped, labelled grid.
 * Usage: java Montage.java <sheet.png> <tileW> <tileH> <cols> <zoom> <out.png>
 */
public class Montage {
    public static void main(String[] args) throws Exception {
        BufferedImage sheet = ImageIO.read(new File(args[0]));
        int tw = Integer.parseInt(args[1]);
        int th = Integer.parseInt(args[2]);
        int cols = Integer.parseInt(args[3]);
        int zoom = Integer.parseInt(args[4]);
        String outPath = args[5];

        int total = (sheet.getWidth() / tw) * (sheet.getHeight() / th);
        int rows = (total + cols - 1) / cols;
        int cellW = tw * zoom, cellH = th * zoom;
        int gap = 6, margin = 22;
        int canvasW = margin + cols * (cellW + gap) + gap;
        int canvasH = margin + rows * (cellH + gap) + gap;

        BufferedImage out = new BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setColor(new Color(35, 35, 35));
        g.fillRect(0, 0, canvasW, canvasH);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        Font f = new Font("Monospaced", Font.BOLD, Math.min(18, cellH / 3));
        g.setFont(f);

        int srcCols = sheet.getWidth() / tw;
        for (int i = 0; i < total; i++) {
            int sc = i % srcCols, sr = i / srcCols;
            int gx = i % cols, gy = i / cols;
            int x = margin + gx * (cellW + gap) + gap;
            int y = margin + gy * (cellH + gap) + gap;
            // checker
            int s = 10;
            for (int yy = 0; yy < cellH; yy += s)
                for (int xx = 0; xx < cellW; xx += s) {
                    boolean dark = (((x + xx) / s) + ((y + yy) / s)) % 2 == 0;
                    g.setColor(dark ? new Color(190, 190, 190) : new Color(240, 240, 240));
                    g.fillRect(x + xx, y + yy, Math.min(s, cellW - xx), Math.min(s, cellH - yy));
                }
            BufferedImage tile = sheet.getSubimage(sc * tw, sr * th, tw, th);
            g.drawImage(tile, x, y, cellW, cellH, null);
            g.setColor(new Color(90, 90, 90));
            g.drawRect(x, y, cellW, cellH);
            String tag = String.valueOf(i);
            g.setColor(new Color(0, 0, 0, 180));
            int tw2 = g.getFontMetrics().stringWidth(tag);
            g.fillRect(x, y, tw2 + 6, g.getFontMetrics().getHeight());
            g.setColor(new Color(120, 255, 120));
            g.drawString(tag, x + 3, y + g.getFontMetrics().getAscent());
        }
        g.dispose();
        ImageIO.write(out, "png", new File(outPath));
        System.out.println("Wrote " + outPath + " (" + canvasW + "x" + canvasH + ", " + total + " frames)");
    }
}
