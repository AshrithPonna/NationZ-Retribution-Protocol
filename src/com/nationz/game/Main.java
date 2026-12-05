package com.nationz.game;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

/**
 * Entry point. Opens a 2D game window showing the survivor safehouse map with a
 * keyboard-controlled player you can move around with WASD / arrow keys.
 */
public class Main {

    public static final String MAP_DIR = "assets";
    public static final String SPRITE_DIR = MAP_DIR + "/sprites";

    public static void main(String[] args) {
        SwingUtilities.invokeLater(Main::start);
    }

    private static void start() {
        GamePanel panel = buildSafehousePanel();

        JFrame frame = new JFrame("NationZ: Retribution Protocol - Safehouse");
        frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        frame.add(panel);
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);

        panel.requestFocusInWindow();
        panel.startGame();
    }

    /**
     * Wires up the map + a survivor player. The sheet is 48x48 tiles; walkFrames
     * and idleColumn are easy to adjust if the animation looks off.
     */
    private static GamePanel buildSafehousePanel() {
        SpriteSheet sheet = SpriteSheet.load(SPRITE_DIR + "/scientist_top.png", 48, 48);
        Player player = new Player(sheet, 960, 760, 4, 0);
        return new GamePanel(MAP_DIR + "/01_survivor_safehouse_furnished_2x.png", player);
    }
}
