package com.nationz.game;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

/**
 * 2D game panel that renders a top-down map (e.g. the survivor safehouse)
 * for NationZ: Retribution Protocol. One panel instance per map; maps can be
 * swapped or composed side-by-side later.
 */
public class GamePanel extends JPanel {

    private final BufferedImage mapImage;

    public GamePanel(String mapPath) {
        this(mapPath, new Dimension(1100, 850));
    }

    public GamePanel(String mapPath, Dimension displaySize) {
        this.mapImage = loadMap(mapPath);
        setPreferredSize(displaySize);
        setBackground(java.awt.Color.BLACK);
    }

    private BufferedImage loadMap(String path) {
        try {
            File file = new File(path);
            if (!file.exists()) {
                System.err.println("Map file not found: " + file.getAbsolutePath());
                return null;
            }
            return ImageIO.read(file);
        } catch (IOException e) {
            System.err.println("Failed to load map: " + path + " (" + e.getMessage() + ")");
            return null;
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        if (mapImage == null) {
            return;
        }
        Graphics2D g2d = (Graphics2D) g.create();
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2d.setRenderingHint(RenderingHints.KEY_RENDERING,
                RenderingHints.VALUE_RENDER_QUALITY);

        int panelW = getWidth();
        int panelH = getHeight();
        int imgW = mapImage.getWidth();
        int imgH = mapImage.getHeight();

        // Scale to fit while preserving aspect ratio, then center.
        double scale = Math.min((double) panelW / imgW, (double) panelH / imgH);
        int drawW = (int) Math.round(imgW * scale);
        int drawH = (int) Math.round(imgH * scale);
        int x = (panelW - drawW) / 2;
        int y = (panelH - drawH) / 2;

        g2d.drawImage(mapImage, x, y, drawW, drawH, null);
        g2d.dispose();
    }

    public BufferedImage getMapImage() {
        return mapImage;
    }
}
