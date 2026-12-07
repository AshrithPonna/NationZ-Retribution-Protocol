package tools;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Iterator;

/**
 * Inspects an animated GIF: reports frame count, per-frame size and (best-effort)
 * delay, and writes each frame as frame_NN.png into an output folder. Also prints
 * a row/col summary for a horizontal sprite strip PNG.
 *
 * Usage:
 *   java GifInspect gif <file.gif> <outDir>
 *   java GifInspect strip <file.png> <tileW> <tileH>
 */
public class GifInspect {
    public static void main(String[] args) throws Exception {
        String mode = args[0];
        if (mode.equals("gif")) {
            File f = new File(args[1]);
            File outDir = new File(args[2]);
            outDir.mkdirs();
            Iterator<javax.imageio.ImageReader> it = ImageIO.getImageReadersByFormatName("gif");
            if (!it.hasNext()) { System.out.println("No GIF reader"); return; }
            ImageReader r = it.next();
            try (ImageInputStream iis = ImageIO.createImageInputStream(f)) {
                r.setInput(iis, false, false);
                int n = r.getNumImages(true);
                System.out.println("frames=" + n);
                for (int i = 0; i < n; i++) {
                    try {
                        BufferedImage img = r.read(i);
                        int delay = -1;
                        try {
                            javax.imageio.metadata.IIOMetadata meta = r.getImageMetadata(i);
                            org.w3c.dom.Node tree = meta.getAsTree(meta.getNativeMetadataFormatName());
                            delay = findDelay(tree);
                        } catch (Exception ignored) {}
                        System.out.println("frame " + i + ": " + img.getWidth() + "x" + img.getHeight()
                            + " delayMs~=" + (delay < 0 ? "?" : delay));
                        ImageIO.write(img, "png", new File(outDir, String.format("frame_%02d.png", i)));
                    } catch (Exception e) {
                        System.out.println("frame " + i + " read error: " + e.getMessage());
                    }
                }
            }
            r.dispose();
        } else if (mode.equals("strip")) {
            BufferedImage img = ImageIO.read(new File(args[1]));
            int tw = Integer.parseInt(args[2]);
            int th = Integer.parseInt(args[3]);
            int cols = img.getWidth() / tw;
            int rows = img.getHeight() / th;
            System.out.println(args[1] + " -> grid " + cols + " cols x " + rows + " rows @ " + tw + "x" + th);
        }
    }

    /** Recursively look for a 'Delay' attribute (in 1/100s) in the GIF metadata tree. */
    static int findDelay(org.w3c.dom.Node node) {
        if (node == null) return -1;
        if (node.hasAttributes() && node.getAttributes().getNamedItem("Delay") != null) {
            try {
                int cs = Integer.parseInt(node.getAttributes().getNamedItem("Delay").getNodeValue());
                return cs * 10; // centiseconds -> ms
            } catch (NumberFormatException e) { /* ignore */ }
        }
        org.w3c.dom.NodeList kids = node.getChildNodes();
        for (int i = 0; i < kids.getLength(); i++) {
            int d = findDelay(kids.item(i));
            if (d >= 0) return d;
        }
        return -1;
    }
}
