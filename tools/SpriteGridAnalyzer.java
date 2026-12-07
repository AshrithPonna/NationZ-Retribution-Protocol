package tools;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/** Scans a sprite sheet for fully-transparent gutter rows/cols to infer the frame grid. */
public class SpriteGridAnalyzer {
    public static void main(String[] args) throws Exception {
        for (String p : args) {
            BufferedImage img = ImageIO.read(new File(p));
            int w = img.getWidth(), h = img.getHeight();
            System.out.println("=== " + p + " (" + w + "x" + h + ") ===");
            int alpha = img.getColorModel().hasAlpha() ? 1 : 0;
            // transparent column mask
            boolean[] colEmpty = new boolean[w];
            boolean[] rowEmpty = new boolean[h];
            for (int x = 0; x < w; x++) {
                boolean empty = true;
                for (int y = 0; y < h; y++) {
                    if (isOpaque(img, x, y)) { empty = false; break; }
                }
                colEmpty[x] = empty;
            }
            for (int y = 0; y < h; y++) {
                boolean empty = true;
                for (int x = 0; x < w; x++) {
                    if (isOpaque(img, x, y)) { empty = false; break; }
                }
                rowEmpty[y] = empty;
            }
            System.out.println("Opaque column runs:");
            printRuns(colEmpty, true);
            System.out.println("Opaque row runs:");
            printRuns(rowEmpty, false);
        }
    }

    static boolean isOpaque(BufferedImage img, int x, int y) {
        int argb = img.getRGB(x, y);
        int a = (argb >>> 24) & 0xFF;
        return a > 10;
    }

    static void printRuns(boolean[] empty, boolean horizontal) {
        int start = -1;
        for (int i = 0; i < empty.length; i++) {
            if (!empty[i] && start == -1) start = i;
            if (empty[i] && start != -1) {
                System.out.println((horizontal ? "x " : "y ") + start + ".." + (i - 1) + " (len " + (i - start) + ")");
                start = -1;
            }
        }
        if (start != -1) System.out.println((horizontal ? "x " : "y ") + start + ".." + (empty.length - 1) + " (len " + (empty.length - start) + ")");
    }
}
