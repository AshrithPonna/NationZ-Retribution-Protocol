package com.nationz.game;

import java.awt.image.BufferedImage;

/**
 * A simple looping frame sequence that advances based on accumulated time.
 */
public class Animation {

    private final BufferedImage[] frames;
    private final int frameDurationMillis;

    private int currentFrame;
    private long elapsed;

    public Animation(BufferedImage[] frames, int frameDurationMillis) {
        if (frames == null || frames.length == 0) {
            throw new IllegalArgumentException("Animation needs at least one frame");
        }
        this.frames = frames;
        this.frameDurationMillis = frameDurationMillis;
    }

    public void update(long deltaMillis) {
        if (frames.length <= 1) {
            return;
        }
        elapsed += deltaMillis;
        while (elapsed >= frameDurationMillis) {
            elapsed -= frameDurationMillis;
            currentFrame = (currentFrame + 1) % frames.length;
        }
    }

    public void reset() {
        currentFrame = 0;
        elapsed = 0;
    }

    public BufferedImage currentFrame() {
        return frames[currentFrame];
    }

    public int width() {
        return frames[0].getWidth();
    }

    public int height() {
        return frames[0].getHeight();
    }
}
