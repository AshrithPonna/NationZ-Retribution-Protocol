/**
 * Pure, windowless mirrors of the game's core rules, extracted from Main.java so the
 * JUnit tests can exercise the logic without a Swing frame, sprites, or asset files.
 *
 * Each type references the line(s) in Main.java it mirrors. All constants match the
 * real values used by the game.
 */

/** Facing directions for melee hit-cones (Main.java:7104-7112 uses Direction; renamed here
 *  to avoid the collision with Main.java:89 while keeping this file dependency-free). */
enum Facing { UP, DOWN, LEFT, RIGHT }

/** Survivor movement (Main.java:790-900): constant speed 320 px/s, diagonal moves normalised. */
final class MovementRules {
    static final float SPEED = 320f;

    /** Advances (x, y) by input vector (mx, my) for deltaMillis. Diagonals are normalised
     *  so they never travel faster than a straight move. */
    static float[] step(float x, float y, float mx, float my, float speed, long deltaMillis) {
        float len = (float) Math.hypot(mx, my);
        if (len <= 0f) {
            return new float[] { x, y };
        }
        float dt = deltaMillis / 1000f;
        x += (mx / len) * speed * dt;
        y += (my / len) * speed * dt;
        return new float[] { x, y };
    }
}

/** Melee swing hit-test (Main.java:6045-6061): hit only if within 120 px AND in the facing cone. */
final class MobCombatRules {
    static final float MELEE_RANGE = 120f;
    static final int MELEE_DAMAGE = 2;

    static float distance(float ax, float ay, float bx, float by) {
        return (float) Math.hypot(bx - ax, by - ay);
    }

    static boolean inRange(float px, float py, float ex, float ey) {
        return distance(px, py, ex, ey) <= MELEE_RANGE;
    }

    static boolean swingHits(float px, float py, Facing facing, float ex, float ey) {
        return inRange(px, py, ex, ey) && isInFront(ex - px, ey - py, facing);
    }

    /** Dominant-axis front cone, mirroring Main.java:7104-7112. */
    static boolean isInFront(float dx, float dy, Facing facing) {
        switch (facing) {
            case DOWN:  return dy > 0f && dy >= Math.abs(dx);
            case UP:    return dy < 0f && -dy >= Math.abs(dx);
            case LEFT:  return dx < 0f && -dx >= Math.abs(dy);
            case RIGHT: return dx > 0f && dx >= Math.abs(dy);
            default:    return true;
        }
    }
}

/** Survivor health and losing condition (Main.java:619, 1231-1303): 100 hp max, 10 dmg per bite. */
final class HealthRules {
    static final int MAX_HEALTH = 100;
    static final int ZOMBIE_DAMAGE = 10;

    private int health = MAX_HEALTH;
    private boolean dead;

    int health() { return health; }
    boolean isDead() { return dead; }

    void takeDamage(int amount) {
        if (dead) { return; }
        health -= amount;
        if (health <= 0) {
            health = 0;
            dead = true;
        }
    }

    void addHeal(int amount) {
        health = Math.min(MAX_HEALTH, health + amount);
        if (health > 0) { dead = false; }
    }
}

/** Boss fight and winning condition (Main.java:3235-3237, 4148-4161): 1500 hp pool, 10 dmg per hit. */
final class BossCombatRules {
    static final int MAX_HEALTH = 1500;
    static final int MELEE_DAMAGE = 10;

    private int health = MAX_HEALTH;

    int health() { return health; }
    boolean isDefeated() { return health <= 0; }

    void damage(int amount) {
        if (health <= 0) { return; }
        health -= amount;
        if (health < 0) { health = 0; }
    }
}

/** Coin scoring (Main.java:2996-3000, 5263-5331): landed coins are collectible within 36 px. */
final class CoinScoringRules {
    static final float MAGNET_RANGE = 160f;
    static final float COLLECT_RANGE = 36f;
    static final float MAGNET_ACCEL = 800f;

    private float x, y;
    private final boolean landed;
    private boolean collected;

    CoinScoringRules(float x, float y, boolean landed) {
        this.x = x;
        this.y = y;
        this.landed = landed;
    }

    boolean isCollected() { return collected; }

    /**
     * Moves the coin one tick. Returns true when the coin is collected (scored).
     * A landed coin under the survivor is picked up; otherwise a coin inside the
     * magnet range homes toward the survivor.
     */
    boolean update(float playerX, float playerY, float dt) {
        if (collected) { return false; }
        float d = MobCombatRules.distance(x, y, playerX, playerY);
        if (landed && d <= COLLECT_RANGE) {
            collected = true;
            return true;
        }
        if (landed && d <= MAGNET_RANGE && d > 0f) {
            float pull = MAGNET_ACCEL * dt;
            if (pull >= d) {
                x = playerX;
                y = playerY;
            } else {
                x += (playerX - x) / d * pull;
                y += (playerY - y) / d * pull;
            }
        }
        return false;
    }
}

/** Power-up buff lifetime and parry reflect (Main.java:2914, 2533, 5432-5435). */
final class PowerUpRules {
    static final int BUFF_MS = 10000;
    static final int FLICKER_THRESHOLD_MS = 2000;

    private int remainingMs = BUFF_MS;

    boolean active() { return remainingMs > 0; }

    int remainingMs() { return remainingMs; }

    /** The final two seconds the buff flickers (Main.java:5432). */
    boolean flickering() { return active() && remainingMs <= FLICKER_THRESHOLD_MS; }

    /** Ticks the buff down; returns true on the tick that expires it. */
    boolean tick(long deltaMs) {
        remainingMs -= (int) deltaMs;
        if (remainingMs <= 0) {
            remainingMs = 0;
            return true;
        }
        return false;
    }

    /** A parried projectile reflects 75% of its damage, floored at 1 (Main.java:2533). */
    static int reflectDamage(int damage) {
        return Math.max(1, (int) Math.round(damage * 0.75f));
    }
}
