package com.nationz.game;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

/**
 * 2D game panel that renders a top-down map (e.g. the survivor safehouse) and a
 * keyboard-driven player over it for NationZ: Retribution Protocol.
 *
 * <p>The map is scaled to fit the panel and centered. The player lives in map-image
 * pixel coordinates and is drawn through the same transform, so it stays glued to the
 * map regardless of window size. A fixed-timestep-ish loop drives updates and repaints.
 */
public class GamePanel extends JPanel implements Runnable {

    private static final int TARGET_FPS = 60;

    private final BufferedImage mapImage;
    private final Player player;
    private final KeyInput input = new KeyInput();

    private volatile boolean running = false;
    private Thread gameThread;

    // Map-to-panel transform, recomputed each paint and reused for the player.
    private double scale = 1.0;
    private int offsetX = 0;
    private int offsetY = 0;

    public GamePanel(String mapPath, Player player) {
        this(mapPath, new Dimension(1100, 850), player);
    }

    public GamePanel(String mapPath, Dimension displaySize, Player player) {
        this.mapImage = loadMap(mapPath);
        this.player = player;
        setPreferredSize(displaySize);
        setBackground(java.awt.Color.BLACK);

        // Input: the panel must be focusable, and arrow keys must not be swallowed
        // by Swing's focus-traversal.
        setFocusable(true);
        addKeyListener(input);
        setFocusTraversalKeysEnabled(false);
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
            }
        });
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

    public void startGame() {
        if (running) {
            return;
        }
        running = true;
        gameThread = new Thread(this, "GameLoop");
        gameThread.start();
    }

    public void stopGame() {
        running = false;
    }

    @Override
    public void run() {
        final long framePeriod = 1_000_000_000L / TARGET_FPS;
        long lastTime = System.nanoTime();
        while (running) {
            long now = System.nanoTime();
            long deltaNanos = now - lastTime;
            lastTime = now;
            long deltaMillis = deltaNanos / 1_000_000L;

            if (mapImage != null && player != null) {
                player.update(deltaMillis, input, mapImage.getWidth(), mapImage.getHeight());
            }
            repaint();

            // Simple frame pacing.
            long sleep = framePeriod - (System.nanoTime() - now);
            if (sleep > 0) {
                try {
                    Thread.sleep(sleep / 1_000_000L, (int) (sleep % 1_000_000L));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    running = false;
                }
            }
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
        scale = Math.min((double) panelW / imgW, (double) panelH / imgH);
        int drawW = (int) Math.round(imgW * scale);
        int drawH = (int) Math.round(imgH * scale);
        offsetX = (panelW - drawW) / 2;
        offsetY = (panelH - drawH) / 2;

        g2d.drawImage(mapImage, offsetX, offsetY, drawW, drawH, null);
        if (player != null) {
            player.draw(g2d, scale, offsetX, offsetY);
        }
        g2d.dispose();
    }

    public BufferedImage getMapImage() {
        return mapImage;
    }
}
