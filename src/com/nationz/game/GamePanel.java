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
        this.mapImage = loadMap(mapPath);
        if (mapImage != null) {
            setPreferredSize(new Dimension(mapImage.getWidth(), mapImage.getHeight()));
        }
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
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g2d.setRenderingHint(RenderingHints.KEY_RENDERING,
                RenderingHints.VALUE_RENDER_QUALITY);
        g2d.drawImage(mapImage, 0, 0, null);
        g2d.dispose();
    }

    public BufferedImage getMapImage() {
        return mapImage;
    }
}
