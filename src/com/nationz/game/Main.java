package com.nationz.game;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

/**
 * Entry point. Opens a 2D JPanel window that displays the first game map:
 * the survivor safehouse.
 */
public class Main {

    public static final String MAP_DIR = "assets";

    public static void main(String[] args) {
        SwingUtilities.invokeLater(Main::start);
    }

    private static void start() {
        GamePanel safehouse = new GamePanel(MAP_DIR + "/01_survivor_safehouse_furnished_2x.png");

        JFrame frame = new JFrame("NationZ: Retribution Protocol - Safehouse");
        frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        frame.add(safehouse);
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }
}
