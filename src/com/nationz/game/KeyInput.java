package com.nationz.game;

import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.util.HashSet;
import java.util.Set;

/**
 * Tracks currently-held keys for smooth 8-directional movement. Supports both
 * WASD and the arrow keys.
 */
public class KeyInput implements KeyListener {

    private final Set<Integer> pressed = new HashSet<>();

    @Override
    public void keyPressed(KeyEvent e) {
        pressed.add(e.getKeyCode());
    }

    @Override
    public void keyReleased(KeyEvent e) {
        pressed.remove(e.getKeyCode());
    }

    @Override
    public void keyTyped(KeyEvent e) {
        // not used
    }

    public boolean isDown(int keyCode) {
        return pressed.contains(keyCode);
    }

    /** Unit-ish movement vector from held keys: x = right+, y = down+. */
    public float moveX() {
        float dx = 0f;
        if (isDown(KeyEvent.VK_D) || isDown(KeyEvent.VK_RIGHT)) dx += 1f;
        if (isDown(KeyEvent.VK_A) || isDown(KeyEvent.VK_LEFT)) dx -= 1f;
        return dx;
    }

    public float moveY() {
        float dy = 0f;
        if (isDown(KeyEvent.VK_S) || isDown(KeyEvent.VK_DOWN)) dy += 1f;
        if (isDown(KeyEvent.VK_W) || isDown(KeyEvent.VK_UP)) dy -= 1f;
        return dy;
    }

    public boolean isMoving() {
        return moveX() != 0f || moveY() != 0f;
    }

    public void clear() {
        pressed.clear();
    }
}
