package tools;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Finds the most likely uniform sprite-sheet grid (cols x rows) by searching tile
 * sizes whose interior grid lines are mostly transparent (gutters between frames).
 * Prints the best (cols, rows, tileW, tileH) and the per-line transparency score.
 */
public class AutoGrid {
    public static void main(String[] args) throws Exception {
        for (String p : args) {
            BufferedImage img = ImageIO.read(new File(p));
            int W = img.getWidth(), H = img.getHeight();
            System.out.println("=== " + p + " (" + W + "x" + H + ") ===");
            int[] rgb = img.getRGB(0, 0, W, H, null, 0, W);
            double bestScore = -1;
            int bestTw = 0, bestTh = 0;
            // try tile widths and heights that divide evenly-ish
            for (int tw = 16; tw <= W / 2; tw++) {
                int cols = W / tw;
                if (cols < 2 || cols > 16) continue;
                double colScore = lineScoreCols(rgb, W, H, tw, cols);
                for (int th = 16; th <= H / 2; th++) {
                    int rows = H / th;
                    if (rows < 1 || rows > 8) continue;
                    double rowScore = lineScoreRows(rgb, W, H, th, rows);
                    // combined: prefer grids whose interior lines are transparent
                    int lines = (cols - 1) + (rows - 1);
                    if (lines == 0) continue;
                    double score = (colScore * (cols - 1) + rowScore * (rows - 1)) / lines;
                    // favour cleaner divisions (less leftover margin)
                    double leftover = ((W % tw) + (H % th)) / (double) (tw + th);
                    double adj = score - leftover * 0.2;
                    if (adj > bestScore) {
                        bestScore = adj;
                        bestTw = tw;
                        bestTh = th;
                    }
                }
            }
            int cols = W / bestTw, rows = H / bestTh;
            System.out.println("BEST: cols=" + cols + " rows=" + rows
                    + " tileW=" + bestTw + " tileH=" + bestTh
                    + " frames=" + (cols * rows)
                    + " score=" + String.format("%.3f", bestScore));
        }
    }

    static boolean opaque(int[] rgb, int W, int x, int y) {
        return ((rgb[y * W + x] >>> 24) & 0xFF) > 10;
    }

    // fraction (0..1) of interior vertical grid lines that are transparent-heavy
    static double lineScoreCols(int[] rgb, int W, int H, int tw, int cols) {
        double total = 0;
        int n = 0;
        for (int c = 1; c < cols; c++) {
            int x = c * tw;
            int empty = 0;
            for (int y = 0; y < H; y++) if (!opaque(rgb, W, x, y)) empty++;
            total += empty / (double) H;
            n++;
        }
        return n == 0 ? 0 : total / n;
    }

    static double lineScoreRows(int[] rgb, int W, int H, int th, int rows) {
        double total = 0;
        int n = 0;
        for (int r = 1; r < rows; r++) {
            int y = r * th;
            int empty = 0;
            for (int x = 0; x < W; x++) if (!opaque(rgb, W, x, y)) empty++;
            total += empty / (double) W;
            n++;
        }
        return n == 0 ? 0 : total / n;
    }
}
