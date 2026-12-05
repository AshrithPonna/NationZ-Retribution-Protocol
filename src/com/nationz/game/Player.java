package com.nationz.game;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.EnumMap;
import java.util.Map;

/**
 * A top-down player character driven by keyboard input. The player's position
 * lives in map-image pixel space (independent of how the map is scaled onto the
 * panel), so it stays aligned with the map at any window size.
 *
 * The sprite sheet is read as: row = facing direction, columns = animation
 * frames. If the art looks wrong (e.g. walking animates a weapon swing), tweak
 * {@code walkFrames}, the {@link Direction} row indices, or the idle column.
 */
public class Player {

    /** Tiles are 48x48 in the source sheet; we enlarge for visibility on the map. */
    private static final double RENDER_SCALE = 2.5;

    private final Map<Direction, Animation> walkAnimations = new EnumMap<>(Direction.class);
    private final Map<Direction, Animation> idleAnimations = new EnumMap<>(Direction.class);

    private float x;
    private float y;

    /** Movement speed in map-image pixels per second. */
    private float speed = 320f;

    private Direction facing = Direction.DOWN;
    private boolean moving = false;

    private final int spriteDrawSize;

    public Player(SpriteSheet sheet, int worldX, int worldY, int walkFrames, int idleColumn) {
        this.x = worldX;
        this.y = worldY;
        this.spriteDrawSize = (int) Math.round(sheet.getCroppedSprite(0, 0).getWidth() * RENDER_SCALE);

        int frames = Math.min(walkFrames, sheet.columns());
        for (Direction dir : Direction.values()) {
            BufferedImage[] walk = new BufferedImage[frames];
            for (int c = 0; c < frames; c++) {
                walk[c] = sheet.getCroppedSprite(c, dir.sheetRow);
            }
            walkAnimations.put(dir, new Animation(walk, 120));

            BufferedImage[] idle = new BufferedImage[] {
                    sheet.getCroppedSprite(Math.min(idleColumn, sheet.columns() - 1), dir.sheetRow)
            };
            idleAnimations.put(dir, new Animation(idle, 120));
        }
    }

    public void update(long deltaMillis, KeyInput input, int worldWidth, int worldHeight) {
        float mx = input.moveX();
        float my = input.moveY();
        moving = (mx != 0f || my != 0f);

        if (moving) {
            // Normalise the diagonal so it is not faster than straight movement.
            float len = (float) Math.sqrt(mx * mx + my * my);
            mx /= len;
            my /= len;

            facing = pickFacing(mx, my);

            float dt = deltaMillis / 1000f;
            x += mx * speed * dt;
            y += my * speed * dt;

            // Keep the sprite centre inside the map bounds.
            int half = spriteDrawSize / 2;
            x = Math.max(half, Math.min(worldWidth - half, x));
            y = Math.max(half, Math.min(worldHeight - half, y));
        }

        Animation anim = moving ? walkAnimations.get(facing) : idleAnimations.get(facing);
        anim.update(deltaMillis);
    }

    /** Chooses the dominant facing from the movement vector (8-dir input -> 4-dir art). */
    private static Direction pickFacing(float mx, float my) {
        if (Math.abs(mx) >= Math.abs(my)) {
            return mx > 0 ? Direction.RIGHT : Direction.LEFT;
        }
        return my > 0 ? Direction.DOWN : Direction.UP;
    }

    /**
     * Draws the player. The caller transforms panel coordinates to map-image
     * coordinates via {@code scale}/{@code offsetX}/{@code offsetY}; the player's
     * (x, y) is its centre in map-image space.
     */
    public void draw(Graphics2D g, double scale, int offsetX, int offsetY) {
        BufferedImage frame = (moving ? walkAnimations.get(facing) : idleAnimations.get(facing)).currentFrame();
        int drawSize = (int) Math.round(spriteDrawSize * scale);
        int half = drawSize / 2;
        int sx = offsetX + (int) Math.round(x * scale) - half;
        int sy = offsetY + (int) Math.round(y * scale) - half;
        g.drawImage(frame, sx, sy, drawSize, drawSize, null);
    }

    public Direction getFacing() {
        return facing;
    }

    public boolean isMoving() {
        return moving;
    }
}
