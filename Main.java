import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Application entry point. Opens a 2D game window showing the survivor
 * safehouse map with a keyboard-controlled player you can move around with
 * WASD / arrow keys.
 *
 * <p>Everything is in a single source file so the whole game can be launched
 * with just: java Main.java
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
        // Fit the window on the screen (macOS leaves ~25pt for the menu bar + the Dock
        // eats from the bottom), so the title button row is never clipped off-screen.
        java.awt.Dimension screen = java.awt.Toolkit.getDefaultToolkit().getScreenSize();
        int margin = 60;
        java.awt.Dimension size = frame.getSize();
        if (size.width > screen.width - margin || size.height > screen.height - margin) {
            double s = Math.min((screen.width - margin) / (double) size.width,
                    (screen.height - margin) / (double) size.height);
            frame.setSize((int) Math.round(size.width * s), (int) Math.round(size.height * s));
        }
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);

        panel.requestFocusInWindow();
        panel.startGame();
    }

    /**
     * Wires up the map + a survivor player. The survivor is layered: legs/bottom
     * (scientist.png) drawn underneath the upper body (scientist_top.png). Both are
     * 48x48 tiles sharing the same direction-row/frame-column grid, so frame N of
     * the legs lines up with frame N of the top. Directions are on rows 0,2,4,6
     * (clockwise from down) and movement uses columns 1..5; column 0 is an unused
     * death frame.
     */
    private static GamePanel buildSafehousePanel() {
        SpriteSheet legs = SpriteSheet.load(SPRITE_DIR + "/scientist.png", 48, 48);
        SpriteSheet top = SpriteSheet.load(SPRITE_DIR + "/scientist_top.png", 48, 48);
        Player player = new Player(legs, top, 960, 760, 5, 1);
        SpriteSheet zombie = SpriteSheet.load(SPRITE_DIR + "/zombie.png", 32, 32);
        GamePanel panel = new GamePanel(MAP_DIR + "/01_survivor_safehouse_furnished_2x.png", player, null);
        // Keep a live zombie at EVERY spawn point at once; each respawns at its own
        // point shortly after it dies, so all of these spots are always occupied.
        panel.setRespawnEnemy(zombie, new int[][] { { 376, 702 }, { 1356, 579 } });
        return panel;
    }
}

/**
 * Cardinal facing directions for a top-down sprite. Each direction maps to a
 * row in the sprite sheet. If the orientation/animation of a given row looks
 * wrong in-game, just change its row index here.
 */
enum Direction {
    // Directions sit on legs rows 0,2,4,6, going clockwise starting at down and
    // turning to the right: down -> right -> up -> left.
    DOWN(0),
    RIGHT(2),
    UP(4),
    LEFT(6);

    /** Row index in the sprite sheet for this facing. */
    public final int sheetRow;

    Direction(int sheetRow) {
        this.sheetRow = sheetRow;
    }
}

/**
 * Loads a sprite sheet and slices it into fixed-size tiles on a uniform grid.
 */
class SpriteSheet {

    private final BufferedImage sheet;
    private final int tileWidth;
    private final int tileHeight;

    public SpriteSheet(BufferedImage sheet, int tileWidth, int tileHeight) {
        this.sheet = sheet;
        this.tileWidth = tileWidth;
        this.tileHeight = tileHeight;
    }

    public static SpriteSheet load(String path, int tileWidth, int tileHeight) {
        try {
            BufferedImage img = ImageIO.read(new File(path));
            if (img == null) {
                throw new IOException("Unreadable image: " + path);
            }
            return new SpriteSheet(img, tileWidth, tileHeight);
        } catch (IOException e) {
            throw new RuntimeException("Failed to load sprite sheet: " + path, e);
        }
    }

    public int columns() {
        return sheet.getWidth() / tileWidth;
    }

    public int rows() {
        return sheet.getHeight() / tileHeight;
    }

    /**
     * Extracts a single sprite tile at the given column/row, copied into an
     * independent ARGB image so it can be cached safely.
     */
    public BufferedImage getCroppedSprite(int col, int row) {
        int x = col * tileWidth;
        int y = row * tileHeight;
        BufferedImage tile = new BufferedImage(tileWidth, tileHeight, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = tile.createGraphics();
        g.drawImage(sheet, 0, 0, tileWidth, tileHeight, x, y, x + tileWidth, y + tileHeight, null);
        g.dispose();
        return tile;
    }

    /** Returns a horizontally mirrored copy of the tile at the given column (row 0). */
    public BufferedImage getCroppedSpriteMirrored(int col, int row) {
        return mirror(getCroppedSprite(col, row));
    }

    /** Produces a left/right flipped copy of an image (used for single-facing art). */
    public static BufferedImage mirror(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src, src.getWidth(), 0, -src.getWidth(), src.getHeight(), null);
        g.dispose();
        return out;
    }
}

/**
 * A simple looping frame sequence that advances based on accumulated time.
 */
class Animation {

    private final BufferedImage[] frames;
    private final int frameDurationMillis;
    private final boolean loop;

    private int currentFrame;
    private long elapsed;
    private boolean finished;

    public Animation(BufferedImage[] frames, int frameDurationMillis) {
        this(frames, frameDurationMillis, true);
    }

    /**
     * @param loop when false the animation clamps on its last frame and reports
     *             {@link #isFinished()} (used for one-shot actions like hit/death).
     */
    public Animation(BufferedImage[] frames, int frameDurationMillis, boolean loop) {
        if (frames == null || frames.length == 0) {
            throw new IllegalArgumentException("Animation needs at least one frame");
        }
        this.frames = frames;
        this.frameDurationMillis = frameDurationMillis;
        this.loop = loop;
    }

    public void update(long deltaMillis) {
        if (finished || frames.length <= 1) {
            return;
        }
        elapsed += deltaMillis;
        while (elapsed >= frameDurationMillis) {
            elapsed -= frameDurationMillis;
            if (currentFrame + 1 >= frames.length) {
                if (loop) {
                    currentFrame = 0;
                } else {
                    currentFrame = frames.length - 1;
                    finished = true;
                    break;
                }
            } else {
                currentFrame++;
            }
        }
    }

    public void reset() {
        currentFrame = 0;
        elapsed = 0;
        finished = false;
    }

    /**
     * Index of the frame currently being displayed (0-based). Used to detect when a
     * one-shot action like the zombie swing reaches its "strike" frame so a hit can
     * be resolved at the correct moment in the animation rather than on frame 0.
     */
    public int getFrameIndex() {
        return currentFrame;
    }

    /** True once a non-looping animation has played through its last frame. */
    public boolean isFinished() {
        return finished;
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

/**
 * Tracks currently-held keys for smooth 8-directional movement. Supports both
 * WASD and the arrow keys.
 */
class KeyInput implements KeyListener {

    private final Set<Integer> pressed = new HashSet<>();

    /**
     * While true the input layer reports neutral: no movement, blocking, or attack,
     * regardless of which keys are physically held. Used to lock player control during
     * the intro cinematic; {@link #setLocked(boolean)} clears held keys when unlocking.
     */
    private volatile boolean locked = false;

    /** Enables/disables player control; on unlock any stale held keys are cleared. */
    public void setLocked(boolean value) {
        locked = value;
        if (!value) {
            pressed.clear();
            attackQueued = false;
        }
    }

    /**
     * Latched flag set when the attack key (E) is pressed. The game loop consumes it
     * once per press via {@link #consumeAttack()} so holding E does not auto-repeat.
     */
    private volatile boolean attackQueued = false;

    @Override
    public void keyPressed(KeyEvent e) {
        pressed.add(e.getKeyCode());
        if (e.getKeyCode() == KeyEvent.VK_E) {
            attackQueued = true;
        }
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
        return !locked && pressed.contains(keyCode);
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

    /**
     * True while the block key is held. Blocking is a momentary guard: it stays
     * active as long as the key is down and is checked each frame by the game loop.
     * Bound to F (primary) and 4 (alternate).
     */
    public boolean isBlocking() {
        return isDown(KeyEvent.VK_F) || isDown(KeyEvent.VK_4);
    }

    /**
     * Returns true exactly once per E keypress: reads and clears the latched attack
     * request. Drives the player's attack trigger from the game loop.
     */
    public boolean consumeAttack() {
        if (locked) {
            attackQueued = false;
            return false;
        }
        boolean a = attackQueued;
        attackQueued = false;
        return a;
    }

    /**
     * True while the fire key (E) is physically held and control is unlocked. Used by the
     * weapon system to spray the submachine for as long as E is down (and to repeat
     * single-shot weapons at their cooldown while held). Distinct from {@link #consumeAttack()}
     * (the melee one-shot trigger).
     */
    public boolean isAttackDown() {
        return isDown(KeyEvent.VK_E);
    }

    public void clear() {
        pressed.clear();
    }
}

/**
 * The walkable play area, expressed as a convex quadrilateral whose four vertices are the
 * independent map-pixel coordinates the art was designed around: left (178,797), top
 * (958,434), right (1707,798) and bottom (943,1185) (listed clockwise). Both the survivor
 * and the zombies are kept inside this boundary so nothing wanders off the lit arena into
 * the surrounding darkness. Each vertex is stored on its own so adjusting one never shifts
 * another.
 */
final class Arena {
    private Arena() {
    }

    /** Vertex x-coordinates, clockwise starting at the left point. */
    static final float[] VX = { 178f, 958f, 1707f, 943f };
    /** Vertex y-coordinates, clockwise starting at the left point. */
    static final float[] VY = { 797f, 434f, 798f, 1185f };
    static final int N = VX.length;

    /**
     * Clamps a sprite centre so the sprite (of half-size {@code inset}) stays inside the
     * arena. The play area is inset by {@code inset} along every edge (so the silhouette,
     * not just the centre, respects the line); points already inside the inset polygon are
     * returned unchanged, and outside points are projected onto its nearest edge.
     */
    static void clamp(float[] xy, float inset) {
        // Inward unit normal of each edge (V[i] -> V[i+1]), chosen to point to the centroid.
        float cx = 0f;
        float cy = 0f;
        for (int i = 0; i < N; i++) {
            cx += VX[i];
            cy += VY[i];
        }
        cx /= N;
        cy /= N;
        float[] nx = new float[N];
        float[] ny = new float[N];
        for (int i = 0; i < N; i++) {
            int j = (i + 1) % N;
            float ex = VX[j] - VX[i];
            float ey = VY[j] - VY[i];
            float len = (float) Math.hypot(ex, ey);
            if (len < 1e-6f) {
                len = 1e-6f;
            }
            float ox = -ey / len;
            float oy = ex / len;
            float mx = (VX[i] + VX[j]) * 0.5f;
            float my = (VY[i] + VY[j]) * 0.5f;
            if (ox * (cx - mx) + oy * (cy - my) < 0f) {
                ox = -ox;
                oy = -oy;
            }
            nx[i] = ox;
            ny[i] = oy;
        }
        // Inner polygon vertex i = intersection of the two inset edge-lines meeting at V[i].
        float[] ix = new float[N];
        float[] iy = new float[N];
        for (int i = 0; i < N; i++) {
            int p = (i - 1 + N) % N;
            float a1 = nx[p];
            float b1 = ny[p];
            float c1 = inset + a1 * VX[p] + b1 * VY[p];
            float a2 = nx[i];
            float b2 = ny[i];
            float c2 = inset + a2 * VX[i] + b2 * VY[i];
            float det = a1 * b2 - a2 * b1;
            if (Math.abs(det) < 1e-6f) {
                ix[i] = VX[i];
                iy[i] = VY[i];
            } else {
                ix[i] = (c1 * b2 - c2 * b1) / det;
                iy[i] = (a1 * c2 - a2 * c1) / det;
            }
        }
        if (insideConvex(ix, iy, xy[0], xy[1])) {
            return;
        }
        // Project onto the nearest edge of the inset polygon.
        float bestD = Float.MAX_VALUE;
        float bx = xy[0];
        float by = xy[1];
        for (int i = 0; i < N; i++) {
            int j = (i + 1) % N;
            float ax = ix[i];
            float ay = iy[i];
            float dx = ix[j] - ax;
            float dy = iy[j] - ay;
            float segLen2 = dx * dx + dy * dy;
            float t = segLen2 > 1e-6f
                    ? ((xy[0] - ax) * dx + (xy[1] - ay) * dy) / segLen2
                    : 0f;
            if (t < 0f) {
                t = 0f;
            } else if (t > 1f) {
                t = 1f;
            }
            float px = ax + t * dx;
            float py = ay + t * dy;
            float d = (px - xy[0]) * (px - xy[0]) + (py - xy[1]) * (py - xy[1]);
            if (d < bestD) {
                bestD = d;
                bx = px;
                by = py;
            }
        }
        xy[0] = bx;
        xy[1] = by;
    }

    /** True if (px,py) lies inside the convex polygon given in consistent winding order. */
    private static boolean insideConvex(float[] xs, float[] ys, float px, float py) {
        boolean pos = false;
        boolean neg = false;
        int m = xs.length;
        for (int i = 0; i < m; i++) {
            int j = (i + 1) % m;
            float cross = (xs[j] - xs[i]) * (py - ys[i]) - (ys[j] - ys[i]) * (px - xs[i]);
            if (cross > 0f) {
                pos = true;
            } else if (cross < 0f) {
                neg = true;
            }
            if (pos && neg) {
                return false;
            }
        }
        return true;
    }
}

/**
 * A top-down player character driven by keyboard input. The player's position
 * lives in map-image pixel space (independent of how the map is scaled onto the
 * panel), so it stays aligned with the map at any window size.
 *
 * The sprite sheets are read as: row = facing direction (clockwise from down),
 * columns = animation frames. The survivor is a layered sprite pack: a legs/bottom
 * sheet (scientist.png) composited underneath an upper-body sheet
 * (scientist_top.png). The two layers do NOT share a column layout: on the top,
 * column 0 is idle and columns 1.. are walk frames; on the legs the idle lives in
 * column 1 and columns 2.. are the matching walk frames (column 0 is the death
 * frame). See LEGS_COL_OFFSET. If the art still looks wrong, tweak walkFrames or
 * the Direction row indices.
 */
class Player {

    /** Tiles are 48x48 in the source sheets; we enlarge for visibility on the map. */
    private static final double RENDER_SCALE = 4.41;

    private final Map<Direction, Animation> walkAnimations = new EnumMap<>(Direction.class);
    private final Map<Direction, Animation> idleAnimations = new EnumMap<>(Direction.class);
    /**
     * One-shot attack per facing: columns 1 and 2 (the 2nd and 3rd columns) of the
     * top sheet, composited over the legs' standing frame so the lower body stays
     * planted while the upper body swings. Triggered by the E key.
     */
    private final Map<Direction, Animation> attackAnimations = new EnumMap<>(Direction.class);

    /**
     * Guard pose per facing: column 4 of the top sheet, composited over the legs'
     * standing frame so the body is planted while the arms come up to block. A
     * single-frame hold, activated while the block key (4) is held.
     */
    private final Map<Direction, Animation> blockAnimations = new EnumMap<>(Direction.class);

    /**
     * Power-up weapon "top" overrides. When an accepted power-up buff is active, the
     * survivor's upper body is swapped to a fixed weapon-holding column of the SAME top
     * sheet, layered over the normal walking/idle LEGS so movement + directionality are
     * unchanged. Keyed by the chosen top-sheet column (9 / 12 / 13), then by facing.
     */
    private final Map<Integer, Map<Direction, Animation>> weaponWalkAnimations =
            new java.util.LinkedHashMap<>();
    private final Map<Integer, Map<Direction, Animation>> weaponIdleAnimations =
            new java.util.LinkedHashMap<>();
    /** Columns that have weapon-top variants, in priority order. */
    private static final int[] WEAPON_TOP_COLS = {9, 12, 13};
    /** Current weapon-top column, or -1 when the survivor is using their normal top. */
    private volatile int weaponTopCol = -1;
    /** True while the buff "time's almost up" body flicker is running (movement allowed). */
    private volatile boolean buffFlicker = false;
    /** Running clock (ms) used only to drive the buff end-of-duration flicker cadence. */
    private long buffFlickerClock = 0;

    /** Column index of the block/guard frame on the top sheet (after the two attack cols). */
    private static final int BLOCK_TOP_COL = 4;

    /** True while the block key is held and a guard pose is being shown. */
    private boolean blocking = false;

    private float x;
    private float y;

    /**
     * Reflective block FX: a short-lived silver/white ring (ringMillis) plus a burst
     * of glint sparks (sparks) spawned at the impact point when a swing is deflected.
     */
    private int ringMillis = 0;
    private static final int RING_DURATION = 240;
    private final java.util.List<SparkFx> sparks = new java.util.ArrayList<>();
    private final java.util.Random fxRandom = new java.util.Random();

    /**
     * Parry system: {@code blockHeldMillis} counts how long the guard has been held,
     * so a swing that lands within the first {@link #PARRY_WINDOW} ms of raising the
     * block is a perfectly-timed PARRY (bigger, gold star burst + longer stun) rather
     * than a plain block. {@code parryMillis}/{@code parryX}/{@code parryY} drive the
     * on-screen pixel-art star when a parry fires.
     */
    private int blockHeldMillis = 0;
    private static final int PARRY_WINDOW = 260;
    private int parryMillis = 0;
    private static final int PARRY_DURATION = 600;
    private float parryX = 0f;
    private float parryY = 0f;

    /**
     * Sprite-sheet frames for the parry burst, loaded from ParryAsset.png (a grid of
     * tiles, read left-to-right then top-to-bottom). When present, {@link #drawBlockFx}
     * animates this sequence over the impact point instead of the procedural pixel-star.
     * Best-effort: if the asset fails to load, the list stays empty and the code falls
     * back to the drawn star so the parry still has visible feedback.
     */
    private final java.util.List<BufferedImage> parryFrames = new java.util.ArrayList<>();
    /** Width/height of one parry frame, used to keep the burst undistorted when drawn. */
    private float parryAspect = 1f;

    /** Movement speed in map-image pixels per second. */
    private float speed = 320f;

    /**
     * Body half-width (map px) used by the collision resolver to stop the player
     * from walking through the zombie. Tuned a bit smaller than the sprite so the
     * silhouettes can slightly overlap at the edges while still feeling solid.
     */
    private static final float BODY_RADIUS = 36f;

    /** Reused scratch point for {@link Arena} clamping (loop-thread only). */
    private final float[] arenaPt = new float[2];

    private Direction facing = Direction.DOWN;
    private boolean moving = false;

    /** True while the attack animation is playing; movement is locked during it. */
    private boolean attacking = false;

    /**
     * Latched for one frame when a new swing begins, so the game loop can run the
     * melee hit-check exactly once per attack press (consumed via {@link
     * #consumeAttackStart()}).
     */
    private boolean attackJustStarted = false;

    private final int spriteDrawSize;

    /** Maximum and current human health. A zombie hit takes 10; the player starts full. */
    public static final int MAX_HEALTH = 100;
    private int health = MAX_HEALTH;

    /** True once health reaches 0; the player stops acting and plays the death pose. */
    private boolean dead = false;

    /**
     * Per-facing death pose: column 0 of the legs sheet (the artist's "col 1", the
     * otherwise-unused death frame) composited under the facing's standing top so the
     * corpse reads as the same character, just collapsed. Played on a loop while dead.
     */
    private final Map<Direction, Animation> deathAnimations = new EnumMap<>(Direction.class);

    /**
     * Remaining time (ms) of the on-death body flicker. While > 0 the sprite pulses in
     * and out for a couple of seconds after dying, then settles fully visible as a corpse.
     */
    private int flickerMillis = 0;
    private static final int DEATH_FLICKER_DURATION = 2000;
    /** Running clock used to drive the flicker pulse on/off cadence. */
    private long flickerClock = 0;

    /**
     * Per-facing hit-flinch: columns 1 and 2 of the top sheet composited over the
     * facing's standing legs. This is a SEPARATE, one-shot pose used only to react to
     * taking damage; it does NOT replace the walk or idle animations.
     */
    private final Map<Direction, Animation> hurtAnimations = new EnumMap<>(Direction.class);

    /** True while the hit-flinch pose is playing (overrides walk/idle for that span). */
    private boolean hurting = false;

    /**
     * Latched for one frame when the player takes damage, so the game loop can fire a
     * red screen-edge flash exactly once per hit (consumed via {@link #consumeHitFlash()}).
     */
    private boolean hitFlashLatch = false;

    /**
     * Builds the player from two layered sheets whose grids are NOT the same:
     * the legs/bottom (scientist.png) is composited underneath and the upper-body
     * top (scientist_top.png) over it. Each facing has its OWN explicit tile lists,
     * given as {row, col}, for each layer. The bottom drives the frame count; the
     * top is cycled independently (wraps around when it has fewer frames than the
     * bottom). The first frame of a facing is also used as its idle pose.
     *
     * On the bottom sheet, column 0 is the unused death frame, so the bottom lists
     * only reference columns 1..5. Current mapping (bottom | top):
     *   DOWN  -> 0,1..0,5  |  0,0 0,1
     *   UP    -> 5,1..5,5  |  5,0 5,1
     *   LEFT  -> 2,1..2,5  |  2,0 2,1
     *   RIGHT -> 6,1..6,5  |  6,0 6,1
     */
    public Player(SpriteSheet legsSheet, SpriteSheet topSheet, int worldX, int worldY,
                  int walkFrames, int idleColumn) {
        this.x = worldX;
        this.y = worldY;
        this.spriteDrawSize = (int) Math.round(topSheet.getCroppedSprite(0, 0).getWidth() * RENDER_SCALE);

        // Bottom (legs) tiles per facing: strictly columns 1..5, never column 0.
        Map<Direction, int[][]> bottomTiles = new EnumMap<>(Direction.class);
        bottomTiles.put(Direction.DOWN, range(0));
        bottomTiles.put(Direction.UP, range(5));
        bottomTiles.put(Direction.LEFT, range(2));
        bottomTiles.put(Direction.RIGHT, range(6));

        // Top tiles per facing: their own explicit lists (unchanged for up/left/right).
        Map<Direction, int[][]> topTiles = new EnumMap<>(Direction.class);
        topTiles.put(Direction.DOWN, new int[][] { { 0, 0 }, { 0, 1 } });
        topTiles.put(Direction.UP, new int[][] { { 5, 0 }, { 5, 1 } });
        topTiles.put(Direction.LEFT, new int[][] { { 2, 0 }, { 2, 1 } });
        topTiles.put(Direction.RIGHT, new int[][] { { 6, 0 }, { 6, 1 } });

        for (Direction dir : Direction.values()) {
            int[][] bottom = bottomTiles.get(dir);
            int[][] top = topTiles.get(dir);

            BufferedImage[] walk = new BufferedImage[bottom.length];
            for (int i = 0; i < bottom.length; i++) {
                // Top cycles independently and wraps when it is shorter than bottom.
                int[] t = top[i % top.length];
                walk[i] = composite(
                        legsSheet.getCroppedSprite(bottom[i][1], bottom[i][0]),
                        topSheet.getCroppedSprite(t[1], t[0]));
            }
            walkAnimations.put(dir, new Animation(walk, 120));
            idleAnimations.put(dir, new Animation(new BufferedImage[] { walk[0] }, 120));

            // Attack (E): the 3rd and 4th columns (c2, c3) of the top sheet for this
            // facing, layered over the legs' standing frame (bottom column 1) so the
            // lower body stays planted during the swing. Uses the same directional
            // rows as movement (DOWN=0, UP=5, LEFT=2, RIGHT=6). One-shot, then
            // returns to idle. Idle/walk art above is left untouched.
            int row = top[0][0];
            BufferedImage standingLegs = legsSheet.getCroppedSprite(1, bottom[0][0]);
            BufferedImage[] attack = new BufferedImage[] {
                    composite(standingLegs, topSheet.getCroppedSprite(2, row)),
                    composite(standingLegs, topSheet.getCroppedSprite(3, row)),
            };
            attackAnimations.put(dir, new Animation(attack, 110, false));

            // Block (key 4): the guard column (c4) of the top sheet for this facing,
            // over the same planted standing legs. Single-frame hold.
            BufferedImage block = composite(standingLegs, topSheet.getCroppedSprite(BLOCK_TOP_COL, row));
            blockAnimations.put(dir, new Animation(new BufferedImage[] { block }, 120));

            // Death pose: column 0 of the legs sheet (the unused death frame, the
            // artist's "col 1") for this facing's row. The legs' death frame already
            // depicts the whole collapsed body, so the top sprite is NOT layered over it.
            BufferedImage deathLegs = legsSheet.getCroppedSprite(0, bottom[0][0]);
            deathAnimations.put(dir, new Animation(new BufferedImage[] { deathLegs }, 120));

            // Hit stagger (top col 0 then col 1) over the planted standing legs. Kept as
            // its own animation so the walk/idle art is never modified.
            BufferedImage[] hurt = new BufferedImage[] {
                    composite(standingLegs, topSheet.getCroppedSprite(0, row)),
                    composite(standingLegs, topSheet.getCroppedSprite(1, row)),
            };
            hurtAnimations.put(dir, new Animation(hurt, 90, false));

            // Weapon-top power-up variants: for each weapon column, reuse the SAME walking
            // legs frames but swap the top for that column. Idle holds only the first leg
            // frame. This keeps movement/directionality identical to the normal sprite.
            for (int wcol : WEAPON_TOP_COLS) {
                BufferedImage wTop = topSheet.getCroppedSprite(wcol, row);
                BufferedImage[] wWalk = new BufferedImage[bottom.length];
                for (int i = 0; i < bottom.length; i++) {
                    wWalk[i] = composite(
                            legsSheet.getCroppedSprite(bottom[i][1], bottom[i][0]), wTop);
                }
                weaponWalkAnimations
                        .computeIfAbsent(wcol, k -> new EnumMap<>(Direction.class))
                        .put(dir, new Animation(wWalk, 120));
                weaponIdleAnimations
                        .computeIfAbsent(wcol, k -> new EnumMap<>(Direction.class))
                        .put(dir, new Animation(new BufferedImage[] { wWalk[0] }, 120));
            }
        }
    }

    /**
     * Sets the active power-up weapon top ({@link #WEAPON_TOP_COLS}) for the buff duration,
     * or {@code -1} to revert to the survivor's normal upper body. Movement, facing and the
     * leg animation are untouched; only the composited top layer changes.
     */
    public void setWeaponTop(int col) {
        this.weaponTopCol = (weaponWalkAnimations.containsKey(col)) ? col : -1;
    }

    /** Enables/disables the buff "time's almost up" body flicker (player can still move). */
    public void setBuffFlicker(boolean on) {
        this.buffFlicker = on;
    }

    /** Builds {row, col} tiles for columns 1..5 (column 0 is the unused death frame). */
    private static int[][] range(int row) {
        return new int[][] { { row, 1 }, { row, 2 }, { row, 3 }, { row, 4 }, { row, 5 } };
    }

    /** Draws the top layer over the bottom layer onto a fresh tile. */
    private static BufferedImage composite(BufferedImage bottom, BufferedImage top) {
        int w = Math.max(bottom.getWidth(), top.getWidth());
        int h = Math.max(bottom.getHeight(), top.getHeight());
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(bottom, 0, 0, null);
        g.drawImage(top, 0, 0, null);
        g.dispose();
        return out;
    }

    public void update(long deltaMillis, KeyInput input, int worldWidth, int worldHeight) {
        // Reflective block FX ticks regardless of movement/attack state.
        if (ringMillis > 0) {
            ringMillis -= (int) deltaMillis;
        }
        if (parryMillis > 0) {
            parryMillis -= (int) deltaMillis;
        }
        updateSparks(deltaMillis);

        // Drive any active body flicker (on-death collapse OR revive reanimation) so the
        // sprite pulses for its window. Ticks independently of the dead flag so a revived
        // (alive) player still flickers for the revive window.
        if (flickerMillis > 0) {
            flickerClock += deltaMillis;
            flickerMillis -= (int) deltaMillis;
            if (flickerMillis < 0) {
                flickerMillis = 0;
            }
        }

        // While dead, the player takes no further input.
        if (dead) {
            return;
        }

        // Trigger a new attack on a fresh E press (when not already attacking).
        if (!attacking && input.consumeAttack()) {
            attacking = true;
            attackJustStarted = true;
            attackAnimations.get(facing).reset();
        }

        // While attacking, lock movement and just advance the one-shot swing.
        if (attacking) {
            Animation atk = attackAnimations.get(facing);
            atk.update(deltaMillis);
            if (atk.isFinished()) {
                attacking = false;
            }
            return;
        }

        // Hit-flinch: a brief one-shot reaction that overrides walk/idle for a moment.
        // Movement is NOT changed (we only lock it during the flinch and never alter
        // the walk/idle animations themselves).
        if (hurting) {
            moving = false;
            Animation hr = hurtAnimations.get(facing);
            hr.update(deltaMillis);
            if (hr.isFinished()) {
                hurting = false;
            }
            return;
        }

        // Blocking holds a guard pose and locks movement (a planted stance).
        boolean wasBlocking = blocking;
        blocking = input.isBlocking();
        if (blocking) {
            // Track how long the guard has been held so a swing that connects within
            // the first PARRY_WINDOW ms counts as a perfect-timed parry.
            blockHeldMillis = wasBlocking ? blockHeldMillis + (int) deltaMillis : 0;
            moving = false;
            blockAnimations.get(facing).update(deltaMillis);
            return;
        }
        blockHeldMillis = 0;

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

            // Keep the sprite inside the diamond play area.
            clampToArena();
        }

        Animation anim = moving ? walkAnimations.get(facing) : idleAnimations.get(facing);
        anim.update(deltaMillis);
        // Keep the active weapon-top animation advancing in lockstep with the base one
        // (same facing, same delta, same frame count) so the two never drift apart.
        if (weaponTopCol >= 0) {
            Map<Direction, Animation> wmap =
                    moving ? weaponWalkAnimations.get(weaponTopCol)
                            : weaponIdleAnimations.get(weaponTopCol);
            Animation wan = (wmap != null) ? wmap.get(facing) : null;
            if (wan != null) {
                wan.update(deltaMillis);
            }
        }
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
     * coordinates via scale/offsetX/offsetY; the player's (x, y) is its centre in
     * map-image space.
     */
    public void draw(Graphics2D g, double scale, int offsetX, int offsetY) {
        BufferedImage frame;
        if (dead) {
            frame = deathAnimations.get(facing).currentFrame();
        } else if (attacking) {
            frame = attackAnimations.get(facing).currentFrame();
        } else if (hurting) {
            frame = hurtAnimations.get(facing).currentFrame();
        } else if (blocking) {
            frame = blockAnimations.get(facing).currentFrame();
        } else if (weaponTopCol >= 0) {
            // Active power-up buff: same legs/facing/timing, but the weapon-top variant of
            // the walk or idle animation (kept in lockstep with the base one).
            Map<Direction, Animation> wmap =
                    moving ? weaponWalkAnimations.get(weaponTopCol)
                            : weaponIdleAnimations.get(weaponTopCol);
            Animation wan = (wmap != null) ? wmap.get(facing) : null;
            frame = (wan != null)
                    ? wan.currentFrame()
                    : (moving ? walkAnimations.get(facing) : idleAnimations.get(facing)).currentFrame();
        } else {
            frame = (moving ? walkAnimations.get(facing) : idleAnimations.get(facing)).currentFrame();
        }
        int drawSize = (int) Math.round(spriteDrawSize * scale);
        int half = drawSize / 2;
        int sx = offsetX + (int) Math.round(x * scale) - half;
        int sy = offsetY + (int) Math.round(y * scale) - half;

        // On-death body flicker: pulse the sprite's alpha for a couple of seconds so
        // the corpse blinks before settling fully visible. After the window it is
        // drawn solid.
        if (flickerMillis > 0) {
            // ~10 Hz on/off pulse while flickering (on death collapse or revive).
            boolean visible = (flickerClock / 100L) % 2 == 0;
            if (!visible) {
                return;
            }
        }
        // Buff end-of-duration flicker: pulse the alive survivor's sprite (movement is
        // untouched) to signal the buff is expiring.
        if (buffFlicker) {
            buffFlickerClock += 16;
            boolean visible = (buffFlickerClock / 120L) % 2 == 0;
            if (!visible) {
                return;
            }
        }
        g.drawImage(frame, sx, sy, drawSize, drawSize, null);
    }

    /**
     * Draws the reflective block FX (expanding silver/white ring + glint sparks) on
     * top of the player. Call after sprites so the deflection flash reads as a
     * highlight over the scene.
     */
    public void drawBlockFx(Graphics2D g, double scale, int offsetX, int offsetY) {
        if (ringMillis > 0) {
            float t = 1f - (ringMillis / (float) RING_DURATION); // 0 -> 1 as it expands
            int cx = offsetX + (int) Math.round(x * scale);
            int cy = offsetY + (int) Math.round((y - 14f) * scale);
            int base = (int) Math.round(spriteDrawSize * scale);
            int alpha = (int) Math.round(220f * (1f - t));
            // Outer white ring and an inner silver ring for a metallic double-flash.
            // Both are drawn as chunky pixel-art rings (grid of squares along the circle)
            // rather than smooth anti-aliased ovals, to match the retro look. The radius is
            // snapped to whole cell steps so the ring expands in discrete pixel jumps
            // ("pixel animation") instead of sliding smoothly.
            int cell = Math.max(3, (int) Math.round(base * 0.07f));
            int radius = (int) Math.round(base * (0.18f + 0.34f * t) / cell) * cell;
            pixelRing(g, cx, cy, radius, cell, new java.awt.Color(255, 255, 255, alpha));
            int inner = (int) Math.round(radius * 0.62f / cell) * cell;
            pixelRing(g, cx, cy, inner, cell, new java.awt.Color(198, 205, 214, alpha));
        }
        // Parry burst: when a perfectly-timed block (parry) lands, play the
        // ParryAsset.png sprite strip over the impact point. If the asset isn't
        // loaded, fall back to the procedural pixel-star so feedback is never lost.
        if (parryMillis > 0) {
            float pt = 1f - (parryMillis / (float) PARRY_DURATION); // 0 -> 1
            int pcx = offsetX + (int) Math.round(parryX * scale);
            int pcy = offsetY + (int) Math.round(parryY * scale);
            int base = (int) Math.round(spriteDrawSize * scale);
            if (!parryFrames.isEmpty()) {
                // Map the elapsed fraction onto the frame sequence so the whole
                // animation plays over the effect, then fade out over the last fifth.
                int fi = (int) Math.min(parryFrames.size() - 1L,
                        (long) Math.floor(pt * parryFrames.size()));
                BufferedImage pf = parryFrames.get(fi);
                // Keep the tile's aspect ratio (parryAspect = tileW/tileH); scale the
                // larger side from the player size so a wide burst isn't squashed.
                int pW, pH;
                if (parryAspect >= 1f) {
                    pW = Math.max(1, Math.round(base * 1.15f));
                    pH = Math.max(1, Math.round(pW / parryAspect));
                } else {
                    pH = Math.max(1, Math.round(base * 1.15f));
                    pW = Math.max(1, Math.round(pH * parryAspect));
                }
                int dx = pcx - pW / 2;
                int dy = pcy - pH / 2;
                if (pt < 0.8f) {
                    g.drawImage(pf, dx, dy, pW, pH, null);
                } else {
                    int a = (int) Math.round(255f * (1f - (pt - 0.8f) / 0.2f));
                    drawImageAlpha(g, pf, dx, dy, pW, pH, a);
                }
            } else {
                int pcell = Math.max(3, (int) Math.round(base * 0.06f));
                // Fast pop-out then hold, snapped to whole-cell arm lengths for the
                // stepped "pixel animation" feel.
                float grow = pt < 0.35f ? (pt / 0.35f) : 1f;
                int arm = (int) Math.round(base * (0.10f + 0.42f * grow) / pcell) * pcell;
                int palpha = (int) Math.round(255f * (pt < 0.6f ? 1f : (1f - (pt - 0.6f) / 0.4f)));
                pixelStar(g, pcx, pcy, arm, pcell, new java.awt.Color(255, 226, 120, palpha));
                int core = (int) Math.round(arm * 0.55f / pcell) * pcell;
                pixelStar(g, pcx, pcy, core, pcell, new java.awt.Color(255, 255, 255, palpha));
            }
        }
        for (SparkFx s : sparks) {
            int size = Math.max(1, (int) Math.round(s.size * scale));
            int px = offsetX + (int) Math.round(s.x * scale) - size / 2;
            int py = offsetY + (int) Math.round(s.y * scale) - size / 2;
            int alpha = Math.max(0, Math.min(255, (int) (255f * s.life / s.maxLife)));
            // Mix pure white and cool silver per-particle for a "reflective" shimmer.
            java.awt.Color c = s.silver
                    ? new java.awt.Color(205, 212, 222, alpha)
                    : new java.awt.Color(255, 255, 255, alpha);
            g.setColor(c);
            g.fillRect(px, py, size, size);
        }
    }

    /**
     * Draws a chunky pixel-art ring: walks the circumference in steps and stamps a
     * {@code cell}-sized square at each point (no anti-aliasing), so the ring reads as
     * retro blocky pixels instead of a smooth circle.
     */
    private static void pixelRing(Graphics2D g, int cx, int cy, int radius, int cell,
            java.awt.Color color) {
        if (radius <= 0) {
            return;
        }
        g.setColor(color);
        int steps = Math.max(8, (int) Math.round(2f * Math.PI * radius / Math.max(1, cell)));
        for (int i = 0; i < steps; i++) {
            double ang = (i / (double) steps) * Math.PI * 2.0;
            int px = cx + (int) Math.round(Math.cos(ang) * radius) - cell / 2;
            int py = cy + (int) Math.round(Math.sin(ang) * radius) - cell / 2;
            g.fillRect(px, py, cell, cell);
        }
    }

    /**
     * Draws a chunky pixel-art 8-point star centred at (cx, cy): a plus (axis arms)
     * and a diagonal cross (X arms), each built from {@code cell}-sized squares
     * stamped outward from the centre. The axis arms reach the full {@code arm}
     * length and the diagonals a little shorter, giving the classic spark/star shape.
     * All fills are axis-aligned squares, so it stays pixelated (no anti-aliasing).
     */
    private static void pixelStar(Graphics2D g, int cx, int cy, int arm, int cell,
            java.awt.Color color) {
        if (arm <= 0) {
            return;
        }
        g.setColor(color);
        // Axis arms (vertical + horizontal): stamp squares outward from the centre.
        for (int d = 0; d <= arm; d += cell) {
            g.fillRect(cx - cell / 2, cy + d - cell / 2, cell, cell);     // down
            g.fillRect(cx - cell / 2, cy - d - cell / 2, cell, cell);     // up
            g.fillRect(cx + d - cell / 2, cy - cell / 2, cell, cell);     // right
            g.fillRect(cx - d - cell / 2, cy - cell / 2, cell, cell);     // left
        }
        // Diagonal arms (shorter) for the 8-point look.
        int diag = (int) Math.round(arm * 0.62f / cell) * cell;
        for (int d = cell; d <= diag; d += cell) {
            g.fillRect(cx + d - cell / 2, cy + d - cell / 2, cell, cell);
            g.fillRect(cx - d - cell / 2, cy + d - cell / 2, cell, cell);
            g.fillRect(cx + d - cell / 2, cy - d - cell / 2, cell, cell);
            g.fillRect(cx - d - cell / 2, cy - d - cell / 2, cell, cell);
        }
    }

    /**
     * Fires the parry FX: a bright pixel-art star burst at (impactX, impactY) plus a
     * denser ring of white/gold sparks. Called by the game loop when the player blocks
     * a swing within the tight parry window. Also (re)triggers the reflective ring so a
     * parry reads as a stronger version of a normal block.
     */
    /**
     * Loads the parry burst sprite strip from a horizontal PNG filmstrip
     * (ParryAsset.png, 96x16 = six 16x16 tiles in one row). Best-effort: on any
     * error the list stays empty and {@link #drawBlockFx} falls back to the
     * procedural pixel-star.
     */
    public void loadParryFrames(String path, int cols, int rows) {
        try {
            BufferedImage sheet = javax.imageio.ImageIO.read(new java.io.File(path));
            if (sheet == null) {
                return;
            }
            int tw = sheet.getWidth() / cols;   // tile width  (768/8 = 96)
            int th = sheet.getHeight() / rows;  // tile height (160/2 = 80)
            if (tw <= 0 || th <= 0) {
                return;
            }
            parryAspect = tw / (float) th;
            // Read the grid left-to-right, then top-to-bottom.
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    BufferedImage frame = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D g = frame.createGraphics();
                    g.drawImage(sheet, 0, 0, tw, th,
                            c * tw, r * th, c * tw + tw, r * th + th, null);
                    g.dispose();
                    parryFrames.add(frame);
                }
            }
        } catch (java.io.IOException e) {
            System.err.println("Parry sheet not loaded: " + e.getMessage());
        }
    }

    /** Draws a scaled image at the given alpha by compositing a translucent copy. */
    private static void drawImageAlpha(Graphics2D g, BufferedImage img, int x, int y,
            int w, int h, int alpha) {
        java.awt.Composite old = g.getComposite();
        g.setComposite(java.awt.AlphaComposite.getInstance(
                java.awt.AlphaComposite.SRC_OVER, alpha / 255f));
        g.drawImage(img, x, y, w, h, null);
        g.setComposite(old);
    }

    public void triggerParryFx(float impactX, float impactY) {
        parryMillis = PARRY_DURATION;
        parryX = impactX;
        parryY = impactY;
        ringMillis = RING_DURATION;
        int count = 16 + fxRandom.nextInt(8);
        for (int i = 0; i < count; i++) {
            double ang = fxRandom.nextDouble() * Math.PI * 2f;
            float spd = 150f + fxRandom.nextFloat() * 190f; // punchier than a normal block
            float vx = (float) Math.cos(ang) * spd;
            float vy = (float) Math.sin(ang) * spd;
            int life = 220 + fxRandom.nextInt(140);
            int size = 2 + fxRandom.nextInt(3);
            sparks.add(new SparkFx(impactX, impactY, vx, vy, life, size, i % 3 != 0));
        }
    }

    /**
     * Fires the reflective block FX: starts the expanding silver/white ring and
     * spawns a short burst of glint sparks at (impactX, impactY) in world space.
     * Called by the game loop when a zombie swing is deflected by the guard.
     */
    public void triggerBlockFx(float impactX, float impactY) {
        ringMillis = RING_DURATION;
        int count = 10 + fxRandom.nextInt(6);
        for (int i = 0; i < count; i++) {
            double ang = fxRandom.nextDouble() * Math.PI * 2f;
            float spd = 90f + fxRandom.nextFloat() * 150f; // px/s
            float vx = (float) Math.cos(ang) * spd;
            float vy = (float) Math.sin(ang) * spd;
            int life = 160 + fxRandom.nextInt(120); // ms; quick shimmer
            int size = 2 + fxRandom.nextInt(2);     // source px
            boolean silver = fxRandom.nextBoolean();
            sparks.add(new SparkFx(impactX, impactY, vx, vy, life, size, silver));
        }
    }

    /** Ticks the glint sparks (move + gravity-free drift, fade, prune). */
    private void updateSparks(long deltaMillis) {
        if (sparks.isEmpty()) {
            return;
        }
        float dt = deltaMillis / 1000f;
        for (int i = sparks.size() - 1; i >= 0; i--) {
            SparkFx s = sparks.get(i);
            s.x += s.vx * dt;
            s.y += s.vy * dt;
            // Slow them slightly so the burst reads as a quick shimmer, not a spray.
            s.vx *= 0.9f;
            s.vy *= 0.9f;
            s.life -= (int) deltaMillis;
            if (s.life <= 0) {
                sparks.remove(i);
            }
        }
    }

    public Direction getFacing() {
        return facing;
    }

    /** True while the player is holding the guard (block) pose. */
    public boolean isBlocking() {
        return blocking;
    }

    /**
     * True when the guard has been held for no longer than {@link #PARRY_WINDOW} ms,
     * i.e. the block was raised just in time. The game loop uses this to distinguish a
     * perfectly-timed PARRY from a normal held block at the moment a swing strikes.
     */
    public boolean isInParryWindow() {
        return blocking && blockHeldMillis <= PARRY_WINDOW;
    }

    /**
     * Returns true exactly once per swing: the frame the attack begins. The game
     * loop uses this to fire the melee hit-check.
     */
    public boolean consumeAttackStart() {
        boolean v = attackJustStarted;
        attackJustStarted = false;
        return v;
    }

    public boolean isMoving() {
        return moving;
    }

    /**
     * Restores health from a successful-parry reward, clamped to {@link #MAX_HEALTH}.
     * Called in small increments over the sparkle duration so the bar climbs smoothly.
     */
    public void addHeal(int amount) {
        if (dead || amount <= 0) {
            return;
        }
        health = Math.min(MAX_HEALTH, health + amount);
    }

    /** Current human health (0..MAX_HEALTH), used by the HUD. */
    public int getHealth() {
        return health;
    }

    public int getMaxHealth() {
        return MAX_HEALTH;
    }

    /** True once the human has died; the zombie then stops attacking and idles. */
    public boolean isDead() {
        return dead;
    }

    /**
     * Applies damage to the human. When health reaches 0 the player dies: movement
     * and combat are locked, the per-facing death pose is selected, and the body
     * flicker window is started. Already-dead players ignore further damage.
     */
    public void takeDamage(int amount) {
        if (dead || amount <= 0) {
            return;
        }
        health -= amount;
        // Latch a screen-flash pulse for the game loop's damage vignette.
        hitFlashLatch = true;
        if (health <= 0) {
            health = 0;
            dead = true;
            attacking = false;
            blocking = false;
            hurting = false;
            moving = false;
            flickerMillis = DEATH_FLICKER_DURATION;
            flickerClock = 0;
            deathAnimations.get(facing).reset();
        } else {
            // Survived the hit: play the flinch pose (only when not mid-swing).
            if (!attacking) {
                hurting = true;
                hurtAnimations.get(facing).reset();
            }
        }
    }

    /** Remaining time (ms) of the on-death body flicker (>0 while the corpse blinks). */
    public int getDeathFlickerMillis() {
        return flickerMillis;
    }

    /**
     * Reanimates a dead survivor: clears the death flag, restores the given health, and
     * starts a body flicker of {@code flickerMs} so the sprite pulses back into view.
     * Resets transient combat/movement state so the revived character starts clean.
     */
    public void revive(int newHealth, int flickerMs) {
        dead = false;
        health = Math.max(1, Math.min(MAX_HEALTH, newHealth));
        attacking = false;
        blocking = false;
        hurting = false;
        moving = false;
        attackJustStarted = false;
        flickerMillis = Math.max(0, flickerMs);
        flickerClock = 0;
    }

    /**
     * Hard-resets the survivor to a fresh start-of-run state at (worldX, worldY): full
     * health, standing pose, no pending combat/FX, facing down. Used when quitting the
     * revive minigame back to the title so a re-entered run begins clean.
     */
    public void resetForNewGame(int worldX, int worldY) {
        this.x = worldX;
        this.y = worldY;
        dead = false;
        health = MAX_HEALTH;
        attacking = false;
        blocking = false;
        hurting = false;
        moving = false;
        attackJustStarted = false;
        flickerMillis = 0;
        flickerClock = 0;
        hitFlashLatch = false;
        ringMillis = 0;
        blockHeldMillis = 0;
        parryMillis = 0;
        sparks.clear();
        facing = Direction.DOWN;
        // Drop any power-up weapon top / buff flicker so a fresh run shows the normal sprite.
        weaponTopCol = -1;
        buffFlicker = false;
        buffFlickerClock = 0;
    }

    /** True (once) if a hit just landed this frame; consumed by the game loop. */
    public boolean consumeHitFlash() {
        boolean v = hitFlashLatch;
        hitFlashLatch = false;
        return v;
    }

    /** Health as a 0..1 ratio, used to scale the red damage vignette. */
    public float getHealthRatio() {
        return health / (float) MAX_HEALTH;
    }

    /**
     * On-screen sprite size in map-image pixel space (before the camera scale). Used by
     * world-space effects (health ring) to size themselves relative to the survivor.
     */
    public int getSpriteSize() {
        return spriteDrawSize;
    }

    /** Centre position in map-image pixel space. */
    public float getX() {
        return x;
    }

    public float getY() {
        return y;
    }

    /** Approximate body half-width (map px) used to keep the player from overlapping. */
    public float getBodyRadius() {
        return BODY_RADIUS;
    }

    /**
     * Offsets the player's centre by (dx, dy) and re-clamps it inside the world.
     * Used by the collision resolver to push the player out of the zombie (and any
     * future solid), so the two never occupy the same space.
     */
    public void pushApart(float dx, float dy, int worldWidth, int worldHeight) {
        x += dx;
        y += dy;
        clampToArena();
    }

    /** Projects the player centre back inside the {@link Arena} diamond (using its
     *  sprite half-size as an inset so the silhouette stays fully within the boundary). */
    private void clampToArena() {
        arenaPt[0] = x;
        arenaPt[1] = y;
        Arena.clamp(arenaPt, spriteDrawSize / 2f);
        x = arenaPt[0];
        y = arenaPt[1];
    }
}

/**
 * A top-down zombie enemy driven by the single-row action sheet zombie.png.
 *
 * <p>The sheet is laid out as one row of 32x32 tiles grouped by action (1-based
 * per the artist): 1-5 death, 6-11 hit, 12-16 idle, 17-30 attack, 31-40 walk.
 * In 0-based column terms that is:
 *   DEATH [0..4]  HIT [5..10]  IDLE [11..15]  ATTACK [16..29]  WALK [30..39]
 * The art faces a single direction (toward the viewer / down), so horizontal
 * movement mirrors the frames to face left or right.
 *
 * <p>Behaviour is intentionally simple for this step: the zombie walks toward the
 * player and plays its walk cycle while moving, or its idle cycle when stopped.
 * The hit/attack/death states are wired up so they can be triggered later (e.g.
 * from combat), but nothing invokes them yet.
 */
class Enemy {

    private static final double RENDER_SCALE = 4.41;

    /**
     * 0-based inclusive column ranges of each action on a single-row 32x32 sheet.
     * {@link #ZOMBIE_LAYOUT} matches {@code zombie.png}; {@link #WITCH_LAYOUT} matches
     * {@code WitchAsset.png}, whose hit/stagger sits at columns 7-12 (not 5-10 like the
     * zombie). The ranges are chosen per instance via {@link #layout} so an {@link Enemy}
     * built from either sheet slices the correct animation off its sheet.
     */
    private static final class Layout {
        final int deathFirst, deathLast, hitFirst, hitLast, idleFirst, idleLast,
                  attackFirst, attackLast, walkFirst, walkLast;
        Layout(int df, int dl, int hf, int hl, int idf, int idl, int af, int al, int wf, int wl) {
            deathFirst = df; deathLast = dl; hitFirst = hf; hitLast = hl;
            idleFirst = idf; idleLast = idl; attackFirst = af; attackLast = al;
            walkFirst = wf; walkLast = wl;
        }
    }
    private static final Layout ZOMBIE_LAYOUT = new Layout(0, 4, 5, 10, 11, 15, 16, 29, 30, 39);
    // Death range 0..5: frames 0-1 crouch, 2 kneel, 3-5 lying on the ground. Frame 6 is a
    // standing pose again, so ending the death clip at 5 keeps her collapsed (was 6 = standing).
    private static final Layout WITCH_LAYOUT  = new Layout(0, 5, 7, 12, 13, 20, 21, 31, 32, 39);

    private final Layout layout;

    /**
     * Builds a witch-layout {@link Enemy} (uses {@link #WITCH_LAYOUT}). {@code Main} is a
     * separate top-level class, so this public factory is how the witch gets the correct
     * animation ranges while zombies keep the default {@code zombie.png} layout.
     */
    public static Enemy createWitch(SpriteSheet sheet, int worldX, int worldY) {
        Enemy e = new Enemy(sheet, worldX, worldY, WITCH_LAYOUT);
        e.witchMode = true;
        e.speed = 150f;
        e.health = WITCH_MAX_HEALTH;
        return e;
    }

    private enum State { IDLE, WALK, ATTACK, HIT, DEATH, RECOIL }

    private final Animation idleRight;
    private final Animation walkRight;
    private final Animation attackRight;
    private final Animation hitRight;
    private final Animation deathRight;
    private final Animation idleLeft;
    private final Animation walkLeft;
    private final Animation attackLeft;
    private final Animation hitLeft;
    private final Animation deathLeft;

    private float x;
    private float y;
    private float speed = 90f; // map pixels / second; zombies shamble

    /**
     * Centre-to-centre distance (map px) where a zombie stops and swings.
     * TEST: 100f => the zombie stops ~100px from the player centre to attack.
     */
    private static final float ATTACK_RANGE = 80f;

    /**
     * Personal-space tuning for the back-off behaviour. If the player crowds the
     * zombie closer than {@code BACKOFF_TRIGGER}, the zombie stops attacking and
     * shuffles backward (facing the player, playing the walk cycle) until the gap
     * reopens to {@code BACKOFF_RELEASE}, then it re-engages. Both values are kept
     * under ATTACK_RANGE (80) so the zombie still strikes at the normal gap and only
     * gives ground when the player is essentially on top of it.
     */
    private static final float BACKOFF_TRIGGER = 52f;
    private static final float BACKOFF_RELEASE = 66f;

    /** Backward shuffle speed during a back-off (map px/s); a bit livelier than the chase. */
    private float backoffSpeed = 130f;

    // ---- Witch ranged/kiting AI ----

    /**
     * When true this {@link Enemy} runs the witch's ranged kit (kiting + summon + straight
     * projectile) instead of the zombie's melee chase. Set by {@link #createWitch}. The
     * normal melee {@link #update} path is replaced by {@link #updateWitchAI}.
     */
    public boolean witchMode = false;

    /** Higher health pool so the witch is a mini-boss rather than a one-swift shambler. */
    public static final int WITCH_MAX_HEALTH = 80;

    /**
     * Stand-off band the witch tries to hold (map px, centre-to-centre). It retreats when
     * the player closes inside {@code WITCH_MIN_DIST} and never lets the gap exceed
     * {@code WITCH_LEASH}, so it always stays reachable. Attacks only launch while the
     * player is within {@code WITCH_ATTACK_RELEASE}.
     */
    private static final float WITCH_MIN_DIST = 250f;
    private static final float WITCH_LEASH = 520f;
    private static final float WITCH_ATTACK_RELEASE = 340f;

    /** Retreat / reposition speed (map px/s). Kept under the player's 320 so it stays reachable. */
    private static final float WITCH_RETREAT_SPEED = 165f;

    /** How long the witch holds still between two consecutive projectiles. */
    private static final int WITCH_SHOT_WAIT_MS = 2000;
    /** How long the witch holds still after summoning, before its follow-up projectile. */
    private static final int WITCH_SUMMON_WAIT_MS = 1000;
    /** Projectiles fired one-at-a-time before the witch summons a pair, then repeats. */
    private static final int WITCH_VOLLEY_SHOTS = 3;
    /** Cooldown after firing a projectile before the witch re-positions and attacks again. */
    private static final int WITCH_COOLDOWN_MS = 1500;
    /** Forced back-off the witch takes after every attack (so "it moves back after every attack"). */
    private static final int WITCH_RETREAT_MS = 550;

    /**
     * Sub-state machine driving the witch's turn-based ranged sequence. The witch alternates
     * its two attacks: a zombie summon followed (after a pause) by a projectile, then a longer
     * cooldown before it summons again.
     */
    private enum WitchPhase { ENGAGE, ATTACK_ANIM, RETREAT, WAIT }

    private WitchPhase witchPhase = WitchPhase.ENGAGE;
    /** True while the next attack to run is the summon; false means the projectile fires next.
     *  Starts on a projectile so the opening move is a volley of shots. */
    private boolean witchNextIsSummon = false;
    /** Projectiles still owed in the current volley; when it hits 0 the next swing summons. */
    private int witchVolleyLeft = WITCH_VOLLEY_SHOTS;
    /** Countdown (ms) used by the RETREAT / WAIT phases. */
    private int witchTimer = 0;
    /** Latched for one frame when the witch should fade in two zombies (consumed by GamePanel). */
    private boolean witchSummonLatched = false;
    /** Latched for one frame when the witch launches its projectile (consumed by GamePanel). */
    private boolean witchProjectileLatched = false;

    /**
     * Latched for one frame when a swing begins so the game loop can test for a
     * block exactly once per attack (consumed via {@link #consumeAttackStart()}).
     */
    private boolean attackJustStarted = false;

    /**
     * Index (into the 14-frame swing) at which the zombie's arm finishes pulling
     * back and begins the push-forward lunge. Damage / block / parry are all
     * resolved when the swing reaches this frame, so the player is never punished
     * during the wind-up.
     */
    private static final int STRIKE_FRAME = 6;

    /** True once the current swing has already resolved its strike (no double hits). */
    private boolean strikeResolved = false;

    /**
     * Latched for one frame when the swing reaches {@link #STRIKE_FRAME}; consumed by
     * the game loop via {@link #consumeStrike()} so the hit/block check fires exactly
     * once, at the push-forward moment.
     */
    private boolean strikeLatched = false;

    /**
     * Longer, snappier recoil used when a swing is blocked by the player's guard,
     * selling the deflection with a bigger stumble than a normal back-off.
     */
    private void recoilFromBlock() {
        state = State.RECOIL;
    }

    private State state = State.IDLE;
    private boolean facingLeft = false;
    private final int spriteDrawSize;

    /**
     * Body half-width (map px) for the collision resolver. The player's radius is
     * the same, so two bodies stop about 72px apart. This is intentionally kept
     * just under ATTACK_RANGE (80px) so the zombie can still close in and swing.
     */
    private static final float BODY_RADIUS = 36f;

    /**
     * Remaining time (ms) of the red hit-flash. While > 0 the zombie sprite is
     * tinted red. Set by {@link #takeHit(float, float)}.
     */
    private int flashMillis = 0;
    private static final int FLASH_DURATION = 180;

    /**
     * Parry knockback velocity (map px/s). A successful parry shoves the zombie away
     * from the player; the velocity is exponentially damped each frame in
     * {@link #update(long, Player, int, int)} so the push slides then settles.
     */
    private float knockVx = 0f;
    private float knockVy = 0f;

    /** Reused scratch point for {@link Arena} clamping (loop-thread only). */
    private final float[] arenaPt = new float[2];

    /** Projects the zombie centre back inside the {@link Arena} diamond (using its
     *  sprite half-size as an inset so the silhouette stays fully within the boundary). */
    private void clampToArena() {
        arenaPt[0] = x;
        arenaPt[1] = y;
        Arena.clamp(arenaPt, spriteDrawSize / 2f);
        x = arenaPt[0];
        y = arenaPt[1];
    }
    private static final float PARRY_PUSH_SPEED = 420f;

    /** Maximum and current zombie health. A melee swing takes 2; the zombie starts full. */
    public static final int MAX_HEALTH = 25;
    private int health = MAX_HEALTH;

    /** Damage applied to the zombie by a single player melee swing. */
    public static final int MELEE_DAMAGE = 2;

    /**
     * Post-death "vanish": once the death animation finishes, the corpse flickers a
     * couple of times and then disappears (the zombie stops being drawn entirely).
     */
    private boolean vanishing = false;
    private boolean gone = false;
    private int vanishMillis = 0;
    private long vanishClock = 0;
    private static final int VANISH_DURATION = 1200;

    /**
     * 2D pixel-art blood particles spawned on a hit. Positions are in map-image
     * pixel space (same as the zombie centre) so they transform with the scene.
     */
    private final java.util.List<BloodParticle> blood = new java.util.ArrayList<>();
    private final java.util.Random bloodRandom = new java.util.Random();

    /**
     * The player centre this zombie chases, and the world bounds. Passed in via
     * update() each frame so the enemy can steer and clamp itself.
     */
    public Enemy(SpriteSheet sheet, int worldX, int worldY) {
        this(sheet, worldX, worldY, ZOMBIE_LAYOUT);
    }

    public Enemy(SpriteSheet sheet, int worldX, int worldY, Layout layout) {
        this.x = worldX;
        this.y = worldY;
        this.layout = layout;
        this.spriteDrawSize = (int) Math.round(sheet.getCroppedSprite(0, 0).getWidth() * RENDER_SCALE);

        idleRight   = build(sheet, layout.idleFirst, layout.idleLast, false, 160, true);
        walkRight   = build(sheet, layout.walkFirst, layout.walkLast, false, 120, true);
        attackRight = build(sheet, layout.attackFirst, layout.attackLast, false, 80, false);
        hitRight    = build(sheet, layout.hitFirst, layout.hitLast, false, 90, false);
        deathRight  = build(sheet, layout.deathFirst, layout.deathLast, false, 120, false);

        idleLeft   = build(sheet, layout.idleFirst, layout.idleLast, true, 160, true);
        walkLeft   = build(sheet, layout.walkFirst, layout.walkLast, true, 120, true);
        attackLeft = build(sheet, layout.attackFirst, layout.attackLast, true, 80, false);
        hitLeft    = build(sheet, layout.hitFirst, layout.hitLast, true, 90, false);
        deathLeft  = build(sheet, layout.deathFirst, layout.deathLast, true, 120, false);
    }

    /**
     * When true the enemy neither chases nor swings: it simply idles in place. Used by
     * the witch's screech cutscene so it holds still while the camera pushes in; the game
     * loop clears it once the camera has eased back out to the wide play view.
     */
    private volatile boolean frozen = false;

    public void setFrozen(boolean f) {
        frozen = f;
    }

    public boolean isFrozen() {
        return frozen;
    }

    private static Animation build(SpriteSheet sheet, int first, int last,
                                   boolean mirror, int frameMillis, boolean loop) {
        int count = last - first + 1;
        BufferedImage[] frames = new BufferedImage[count];
        for (int i = 0; i < count; i++) {
            frames[i] = mirror ? sheet.getCroppedSpriteMirrored(first + i, 0)
                               : sheet.getCroppedSprite(first + i, 0);
        }
        return new Animation(frames, frameMillis, loop);
    }

    public boolean isDead() {
        return state == State.DEATH;
    }

    /** Centre position in map-image pixel space (same convention as Player). */
    public float getX() {
        return x;
    }

    public float getY() {
        return y;
    }

    /** Approximate body half-width (map px) used to keep the zombie from overlapping. */
    public float getBodyRadius() {
        return BODY_RADIUS;
    }

    /**
     * On-sheet draw size (map px, unscaled) of this enemy's sprite; the power-up target
     * reticle (TargetAsset) uses it to size itself relative to whoever it is locked to.
     */
    public int getSpriteDrawSize() {
        return spriteDrawSize;
    }

    /** True once the corpse has fully vanished from the field (no longer targetable). */
    public boolean gone() {
        return gone;
    }

    /** Centre-to-centre distance (map px) from this zombie to the given player. */
    private float distanceTo(Player other) {
        float ddx = other.getX() - x;
        float ddy = other.getY() - y;
        return (float) Math.sqrt(ddx * ddx + ddy * ddy);
    }

    /**
     * Offsets the zombie's centre by (dx, dy) and re-clamps it inside the world.
     * Used by the collision resolver to push the zombie out of the player.
     */
    public void pushApart(float dx, float dy, int worldWidth, int worldHeight) {
        x += dx;
        y += dy;
        clampToArena();
    }

    /** Begins the death animation; the zombie stops chasing once dead. */
    public void kill() {
        if (state == State.DEATH) {
            return;
        }
        state = State.DEATH;
        (facingLeft ? deathLeft : deathRight).reset();
    }

    /**
     * Registers a melee hit: flashes the zombie red, plays the one-shot hit
     * animation (interrupting whatever it was doing, except death), and spawns a
     * burst of 2D pixel-art blood at the given world point. No health/death logic
     * is applied yet.
     *
     * @param sourceX world x the blow came from (player centre), used to bias the
     *                blood spray direction
     * @param sourceY world y the blow came from
     */
    public void takeHit(float sourceX, float sourceY) {
        if (state == State.DEATH) {
            return;
        }
        health -= MELEE_DAMAGE;
        flashMillis = FLASH_DURATION;
        boolean killing = health <= 0;
        // The killing blow gets a far bigger, gushier splatter.
        spawnBlood(sourceX, sourceY, killing);
        if (killing) {
            health = 0;
            // Killing blow: skip the hit pose and go straight to the death animation.
            kill();
            return;
        }
        state = State.HIT;
        Animation h = facingLeft ? hitLeft : hitRight;
        h.reset();
    }

    /**
     * A successful player parry: the zombie's landed swing is deflected so cleanly that
     * it is knocked off-balance into its stagger (HIT) pose with an extended red flash,
     * giving the player a free punish window. The zombie is also shoved backward away
     * from the player (see {@code knockVx}/{@code knockVy}) so the parry visibly pushes
     * it back a step. No health is lost by the player, and the zombie takes no damage
     * from the parry itself.
     *
     * @param sourceX world x the parry came from (player centre), used for push direction
     * @param sourceY world y the parry came from
     */
    public void parryStagger(float sourceX, float sourceY) {
        if (state == State.DEATH) {
            return;
        }
        state = State.HIT;
        flashMillis = FLASH_DURATION * 2; // lingering flash sells the long stagger
        // Knock the zombie directly away from the player who parried it.
        float kdx = x - sourceX;
        float kdy = y - sourceY;
        float klen = (float) Math.sqrt(kdx * kdx + kdy * kdy);
        if (klen < 1e-3f) {
            kdx = facingLeft ? -1f : 1f;
            kdy = 0f;
            klen = 1f;
        }
        knockVx = (kdx / klen) * PARRY_PUSH_SPEED;
        knockVy = (kdy / klen) * PARRY_PUSH_SPEED;
        facingLeft = sourceX < x; // keep glaring at the player while staggering
        Animation h = facingLeft ? hitLeft : hitRight;
        h.reset();
    }

    /** Current zombie health (0..MAX_HEALTH), used by the HUD. */
    public int getHealth() {
        return health;
    }

    public int getMaxHealth() {
        return MAX_HEALTH;
    }

    /**
     * Spawns a violent pixel-art blood spray biased away from the blow source. Tuned to
     * read as "adamant"/gory: lots of chunky droplets, a wide fan, fast outward velocity,
     * varied red tones and elongated motion streaks. When {@code killing} is true the
     * burst is dramatically amplified (extra drops, bigger sizes, a geyser pop) so the
     * death blow really splatters.
     */
    private void spawnBlood(float sourceX, float sourceY, boolean killing) {
        // Spray roughly along the hit direction (away from the attacker), fanned out.
        float dirX = x - sourceX;
        float dirY = y - sourceY;
        float len = (float) Math.sqrt(dirX * dirX + dirY * dirY);
        if (len < 1e-3f) {
            dirX = facingLeft ? -1f : 1f;
            dirY = 0f;
        } else {
            dirX /= len;
            dirY /= len;
        }
        // Base ~28 drops, ~90 on the killing blow.
        int drops = killing ? 60 + bloodRandom.nextInt(30) : 22 + bloodRandom.nextInt(14);
        // Wider fan + faster spray when it's the killing blow.
        double fan = killing ? (Math.PI * 1.4) : (Math.PI / 1.2);
        float spdMin = killing ? 120f : 80f;
        float spdVar = killing ? 360f : 240f;
        for (int i = 0; i < drops; i++) {
            // Fan the velocity around the hit direction.
            double spread = (bloodRandom.nextDouble() - 0.5) * fan;
            double cos = Math.cos(spread);
            double sin = Math.sin(spread);
            float nvx = (float) (dirX * cos - dirY * sin);
            float nvy = (float) (dirX * sin + dirY * cos);
            float spd = spdMin + bloodRandom.nextFloat() * spdVar; // map px / second
            nvx *= spd;
            nvy *= spd;
            // Upward-outward pop (geyser-ish on the kill), then gravity pulls it down.
            nvy -= (killing ? 80f : 35f) + bloodRandom.nextFloat() * (killing ? 120f : 60f);
            int life = 320 + bloodRandom.nextInt(killing ? 420 : 260); // ms
            int size = 2 + bloodRandom.nextInt(killing ? 5 : 3); // source-art pixels (chunky)
            // ~45% of drops are fast motion streaks for a spray feel.
            boolean streak = bloodRandom.nextFloat() < 0.45f;
            int tone = bloodRandom.nextInt(3); // arterial / mid / clotted
            blood.add(new BloodParticle(x, y - 6f, nvx, nvy, life, size, tone, streak));
        }
    }

    /** Advances blood particles (and prunes dead ones) by the frame delta. */
    private void updateBlood(long deltaMillis) {
        float dt = deltaMillis / 1000f;
        final float gravity = 520f; // px / s^2
        for (int i = blood.size() - 1; i >= 0; i--) {
            BloodParticle p = blood.get(i);
            p.vy += gravity * dt;
            p.x += p.vx * dt;
            p.y += p.vy * dt;
            p.life -= (int) deltaMillis;
            if (p.life <= 0) {
                blood.remove(i);
            }
        }
    }

    /**
     * Returns a red-tinted copy of a sprite for the hit flash: opaque pixels are
     * multiplied toward pure red while the alpha (silhouette) is preserved, so the
     * flash reads as the actual sprite shape rather than a flat rectangle.
     */
    private static BufferedImage redTint(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int py = 0; py < h; py++) {
            for (int px = 0; px < w; px++) {
                int argb = src.getRGB(px, py);
                int a = (argb >>> 24) & 0xFF;
                if (a == 0) {
                    out.setRGB(px, py, 0);
                    continue;
                }
                int r = (argb >>> 16) & 0xFF;
                int g = (argb >>> 8) & 0xFF;
                int b = argb & 0xFF;
                // Brighten the red channel and crush green/blue but keep some shape
                // via luminance so pixel detail remains visible while glowing red.
                int lum = (r + g + b) / 3;
                int nr = Math.min(255, 170 + lum / 2);
                int ng = lum / 4;
                int nb = lum / 4;
                out.setRGB(px, py, (a << 24) | (nr << 16) | (ng << 8) | nb);
            }
        }
        return out;
    }

    /**
     * Advances the zombie: steers toward the player, picks the matching animation,
     * and plays it. When one-shot states (hit/death) finish, it returns to idle.
     */
    public void update(long deltaMillis, Player player, int worldWidth, int worldHeight) {
        // Visual effects tick regardless of state.
        if (flashMillis > 0) {
            flashMillis -= (int) deltaMillis;
        }
        updateBlood(deltaMillis);

        // Parry knockback: slide the zombie backward, damping quickly (runs in every
        // live state so the push reads even while the stagger animation plays).
        if (state != State.DEATH && !frozen && (knockVx != 0f || knockVy != 0f)) {
            float kdt = deltaMillis / 1000f;
            x += knockVx * kdt;
            y += knockVy * kdt;
            float damp = (float) Math.pow(0.0025, kdt); // ~0.9 per frame at 60fps
            knockVx *= damp;
            knockVy *= damp;
            if (Math.abs(knockVx) < 4f && Math.abs(knockVy) < 4f) {
                knockVx = 0f;
                knockVy = 0f;
            }
            clampToArena();
        }

        if (state == State.DEATH) {
            Animation d = facingLeft ? deathLeft : deathRight;
            d.update(deltaMillis);
            // Once the collapse finishes, flicker a couple of times and disappear.
            if (d.isFinished() && !vanishing && !gone) {
                vanishing = true;
                vanishMillis = VANISH_DURATION;
                vanishClock = 0;
            }
            if (vanishing && !gone) {
                vanishClock += deltaMillis;
                vanishMillis -= (int) deltaMillis;
                if (vanishMillis <= 0) {
                    vanishing = false;
                    gone = true;
                }
            }
            return;
        }
        if (state == State.HIT) {
            Animation h = facingLeft ? hitLeft : hitRight;
            h.update(deltaMillis);
            if (h.isFinished()) {
                state = State.IDLE;
            }
            return;
        }
        // Frozen (e.g. the witch mid-screech): hold position and just idle. Placed after
        // the death/hit one-shot handlers above so those animations still resolve cleanly.
        if (frozen) {
            state = State.IDLE;
            (facingLeft ? idleLeft : idleRight).update(deltaMillis);
            return;
        }
        // With the human dead, the zombie loses its quarry: stop chasing/swinging and
        // just idle in place. (Death/hit one-shots above are allowed to finish first.)
        if (player != null && player.isDead()) {
            state = State.IDLE;
            (facingLeft ? idleLeft : idleRight).update(deltaMillis);
            return;
        }
        // Witch: ranged/kiting kit replaces the melee chase entirely. Death/hit/frozen
        // (handled above) still take priority so stagger/parry/cutscene states resolve.
        if (witchMode) {
            updateWitchAI(deltaMillis, player);
            return;
        }
        if (state == State.ATTACK) {
            // If the player has crowded right on top of us (closer than personal
            // space), break out of the swing and shuffle backward to reopen the gap.
            if (player != null && distanceTo(player) <= BACKOFF_TRIGGER) {
                state = State.RECOIL;
                // fall through to the RECOIL handler below this frame
            } else {
                Animation atk = facingLeft ? attackLeft : attackRight;
                atk.update(deltaMillis);
                // The blow actually lands on the push-forward frame (not the wind-up):
                // latch a one-shot strike the first time the swing reaches STRIKE_FRAME.
                if (!strikeResolved && atk.getFrameIndex() >= STRIKE_FRAME) {
                    strikeResolved = true;
                    strikeLatched = true;
                }
                // One-shot: return to idle once the swing finishes, so the zombie can
                // re-approach and attack again.
                if (atk.isFinished()) {
                    state = State.IDLE;
                }
                return;
            }
        }

        // Back-off: keep facing the player and walk backwards (using the walk cycle)
        // until enough room has reopened, then resume normal behaviour. The player is
        // never pushed; only the zombie gives ground.
        if (state == State.RECOIL) {
            float rdx = player.getX() - x;
            float rdy = player.getY() - y;
            float rdist = (float) Math.sqrt(rdx * rdx + rdy * rdy);
            // Still look at the player while retreating.
            facingLeft = rdx < 0f;

            if (rdist >= BACKOFF_RELEASE) {
                state = State.IDLE; // room restored; the chase will re-engage next frame
            } else if (rdist > 1f) {
                // Step directly away from the player.
                float dt = deltaMillis / 1000f;
                x -= (rdx / rdist) * backoffSpeed * dt;
                y -= (rdy / rdist) * backoffSpeed * dt;
                clampToArena();
            }
            (facingLeft ? walkLeft : walkRight).update(deltaMillis);
            return;
        }

        // Chase the player: steer by the delta, pick facing, then move toward it.
        float dx = 0f;
        float dy = 0f;
        if (player != null) {
            dx = player.getX() - x;
            dy = player.getY() - y;
        }
        float dist = (float) Math.sqrt(dx * dx + dy * dy);
        boolean moving = dist > 1f;

        if (moving) {
            facingLeft = dx < 0f;

            // Once we are within striking distance, stop walking in and swing
            // instead. Keeping this gap means the zombie stays just outside the
            // player rather than overlapping (and being hidden behind) its sprite.
            if (dist <= ATTACK_RANGE) {
                state = State.ATTACK;
                attackJustStarted = true;
                // Fresh swing: arm the one-shot strike so it can re-fire next lunge.
                strikeResolved = false;
                strikeLatched = false;
                Animation atk = facingLeft ? attackLeft : attackRight;
                atk.reset();
                atk.update(deltaMillis);
                return;
            }

            float dt = deltaMillis / 1000f;
            x += (dx / dist) * speed * dt;
            y += (dy / dist) * speed * dt;

            clampToArena();
            state = State.WALK;
        } else {
            state = State.IDLE;
        }

        Animation a = state == State.WALK ? (facingLeft ? walkLeft : walkRight)
                                          : (facingLeft ? idleLeft : idleRight);
        a.update(deltaMillis);
    }

    /** True while the zombie is mid-swing, so the renderer can draw it in front. */
    public boolean isAttacking() {
        return state == State.ATTACK;
    }

    /** True when this enemy's sprite is mirrored to face left (used to bias the witch's shot). */
    public boolean isFacingLeft() {
        return facingLeft;
    }

    /**
     * Returns true exactly once per swing, on the frame the zombie begins its
     * attack. The game loop uses this to test whether the player is blocking and,
     * if so, deflect the blow.
     */
    public boolean consumeAttackStart() {
        boolean v = attackJustStarted;
        attackJustStarted = false;
        return v;
    }

    /**
     * Returns true exactly once per swing, on the frame the zombie's arm reaches its
     * push-forward (strike) pose. The game loop resolves damage / block / parry here,
     * so the player is only ever hit (or can only block) when the blow actually lands,
     * never during the wind-up.
     */
    public boolean consumeStrike() {
        boolean v = strikeLatched;
        strikeLatched = false;
        return v;
    }

    /**
     * Called when the player blocks this zombie's swing: cancels the attack and
     * makes the zombie stumble backward (a snappier RECOIL) so the block visibly
     * deflects it. No health/damage is applied.
     */
    public void blockedBackoff() {
        if (state == State.DEATH) {
            return;
        }
        recoilFromBlock();
    }

    /** True when the zombie has fully vanished and should no longer be drawn or affect the scene. */
    public boolean isGone() {
        return gone;
    }

    /** Draws the zombie; same coordinate transform convention as Player.draw. */
    public void draw(Graphics2D g, double scale, int offsetX, int offsetY) {
        // Once vanished, the corpse has disappeared entirely.
        if (gone) {
            return;
        }
        // Post-death vanish: skip drawing on alternating windows so it flickers out.
        if (vanishing && (vanishClock / 120L) % 2 == 1) {
            return;
        }
        Animation a = currentAnimation();
        BufferedImage frame = a.currentFrame();
        // While flashing red, draw the tinted silhouette instead of the raw sprite.
        if (flashMillis > 0) {
            frame = redTint(frame);
        }
        int drawSize = (int) Math.round(spriteDrawSize * scale);
        int half = drawSize / 2;
        int sx = offsetX + (int) Math.round(x * scale) - half;
        int sy = offsetY + (int) Math.round(y * scale) - half;
        g.drawImage(frame, sx, sy, drawSize, drawSize, null);
    }

    /**
     * Draws the blood particles as chunky axis-aligned squares in panel space.
     * Uses NEAREST_NEIGHBOR-friendly plain fills so they stay crisp pixel art.
     * Call after the sprites so the spray reads as on top of the zombie.
     */
    public void drawBlood(Graphics2D g, double scale, int offsetX, int offsetY) {
        if (blood.isEmpty()) {
            return;
        }
        for (BloodParticle p : blood) {
            int size = Math.max(2, (int) Math.round(p.size * scale));
            int px = offsetX + (int) Math.round(p.x * scale) - size / 2;
            int py = offsetY + (int) Math.round(p.y * scale) - size / 2;
            // Darken + desaturate toward clotted as the particle ages for depth.
            int fade = Math.max(110, Math.min(255, (int) (255f * p.life / p.maxLife)));
            // Three arterial tones: bright, mid, dark clotted.
            java.awt.Color base;
            if (p.tone == 0) {
                base = new java.awt.Color(220, 24, 30, fade);
            } else if (p.tone == 1) {
                base = new java.awt.Color(170, 12, 18, fade);
            } else {
                base = new java.awt.Color(110, 6, 12, fade);
            }
            g.setColor(base);
            if (p.streak) {
                // Motion streak: stamp a short line of squares back along velocity so
                // fast droplets read as pixel-art splatter trails.
                float vlen = (float) Math.sqrt(p.vx * p.vx + p.vy * p.vy);
                if (vlen > 1e-3f) {
                    float ux = p.vx / vlen;
                    float uy = p.vy / vlen;
                    int lenPx = Math.max(size, (int) Math.round(vlen * scale * 0.035f));
                    int steps = Math.max(2, lenPx / Math.max(1, size));
                    for (int s = 0; s <= steps; s++) {
                        int sxp = px - (int) Math.round(ux * (s * size * 0.9f));
                        int syp = py - (int) Math.round(uy * (s * size * 0.9f));
                        int ss = Math.max(1, size - (s * size) / (steps + 1)); // taper
                        g.fillRect(sxp, syp, ss, ss);
                    }
                } else {
                    g.fillRect(px, py, size, size);
                }
            } else {
                g.fillRect(px, py, size, size);
            }
        }
    }

    private Animation currentAnimation() {
        switch (state) {
            case DEATH:  return facingLeft ? deathLeft : deathRight;
            case HIT:    return facingLeft ? hitLeft : hitRight;
            case ATTACK: return facingLeft ? attackLeft : attackRight;
            case WALK:   return facingLeft ? walkLeft : walkRight;
            // A back-off reuses the walk cycle (the zombie "faces" the player and
            // shuffles in reverse), so RECOIL animates exactly like WALK.
            case RECOIL: return facingLeft ? walkLeft : walkRight;
            case IDLE:
            default:     return facingLeft ? idleLeft : idleRight;
        }
    }

    /**
     * The witch's ranged/kiting turn machine. It alternates two attacks (zombie summon,
     * then a straight projectile) and retreats after every one, while always keeping the
     * player within reach (never fleeing past {@code WITCH_LEASH}). The phase flow is:
     * <pre>
     * ENGAGE      hold stand-off distance; when in range -> ATTACK_ANIM (summon or shot)
     * ATTACK_ANIM play the swing; on finish latch the summon/projectile event -> RETREAT
     * RETREAT     forced back-off (toward the leash edge) -> ENGAGE (shot) or WAIT (summon)
     * WAIT        stand still ~2s after a summon -> ATTACK_ANIM (the follow-up projectile)
     * </pre>
     * Death / hit / frozen are resolved by the caller before this runs, so the witch is
     * always live here. {@code player} is non-null (the caller idles when they are dead).
     */
    private void updateWitchAI(long deltaMillis, Player player) {
        float dt = deltaMillis / 1000f;
        // Always glare at the player so attacks and the retreat read as deliberate.
        facingLeft = player.getX() < x;
        float dx = player.getX() - x;
        float dy = player.getY() - y;
        float dist = (float) Math.sqrt(dx * dx + dy * dy);
        if (dist < 1e-3f) {
            dist = 1e-3f;
        }

        switch (witchPhase) {
            case ENGAGE: {
                // Kite to hold a stand-off: back off if the player crowds us, otherwise
                // stalk toward them until they're inside the attack band. Closing only
                // to WITCH_ATTACK_RELEASE (never past the crowd line) keeps the witch
                // reachable for the player while still attacking on its own terms.
                state = State.WALK;
                Animation mv = facingLeft ? walkLeft : walkRight;
                if (dist < WITCH_MIN_DIST) {
                    x -= (dx / dist) * WITCH_RETREAT_SPEED * dt;
                    y -= (dy / dist) * WITCH_RETREAT_SPEED * dt;
                    clampToArena();
                } else if (dist <= WITCH_ATTACK_RELEASE) {
                    state = State.IDLE;
                    mv = facingLeft ? idleLeft : idleRight;
                    beginWitchAttack();
                    return;
                } else {
                    x += (dx / dist) * WITCH_RETREAT_SPEED * dt;
                    y += (dy / dist) * WITCH_RETREAT_SPEED * dt;
                    clampToArena();
                }
                mv.update(deltaMillis);
                return;
            }
            case ATTACK_ANIM: {
                state = State.ATTACK;
                Animation atk = facingLeft ? attackLeft : attackRight;
                atk.update(deltaMillis);
                if (atk.isFinished()) {
                    // The swing's end is the release moment: fire the latched event.
                    if (witchNextIsSummon) {
                        witchSummonLatched = true;
                    } else {
                        witchProjectileLatched = true;
                    }
                    state = State.RECOIL; // reuse the walk-backward pose for the retreat
                    witchPhase = WitchPhase.RETREAT;
                    witchTimer = WITCH_RETREAT_MS;
                }
                return;
            }
            case RETREAT: {
                // "Moves back after every attack": step away, but stop at the leash edge.
                state = State.RECOIL;
                Animation mv = facingLeft ? walkLeft : walkRight;
                if (dist <= WITCH_LEASH) {
                    x -= (dx / dist) * WITCH_RETREAT_SPEED * dt;
                    y -= (dy / dist) * WITCH_RETREAT_SPEED * dt;
                    clampToArena();
                }
                mv.update(deltaMillis);
                witchTimer -= (int) deltaMillis;
                if (witchTimer <= 0) {
                    if (witchNextIsSummon) {
                        // Just finished a summon: open the next run of shots (one at a time).
                        witchNextIsSummon = false;
                        witchVolleyLeft = WITCH_VOLLEY_SHOTS;
                        witchPhase = WitchPhase.ENGAGE;
                    } else {
                        // Just finished a shot. Count it; once 3 are spent the next swing
                        // summons a pair, then the cycle repeats. Hold a 2s beat between
                        // consecutive shots (WAIT → ENGAGE → fire).
                        witchVolleyLeft--;
                        if (witchVolleyLeft <= 0) {
                            witchNextIsSummon = true;
                            witchPhase = WitchPhase.ENGAGE;
                        } else {
                            witchPhase = WitchPhase.WAIT;
                            witchTimer = WITCH_SHOT_WAIT_MS;
                        }
                    }
                }
                return;
            }
            case WAIT:
            default: {
                // The 2s "doing nothing" beat between summon and the projectile.
                state = State.IDLE;
                Animation idle = facingLeft ? idleLeft : idleRight;
                idle.update(deltaMillis);
                witchTimer -= (int) deltaMillis;
                if (witchTimer <= 0) {
                    beginWitchAttack(); // now witchNextIsSummon == false -> projectile
                }
                return;
            }
        }
    }

    /** Starts a one-shot swing for the pending attack (summon if flag set, else projectile). */
    private void beginWitchAttack() {
        witchPhase = WitchPhase.ATTACK_ANIM;
        state = State.ATTACK;
        Animation atk = facingLeft ? attackLeft : attackRight;
        atk.reset();
        atk.update(0L);
    }

    /** True exactly once on the frame the witch finishes a summon swing (GamePanel fades in 2 zombies). */
    public boolean consumeWitchSummon() {
        boolean v = witchSummonLatched;
        witchSummonLatched = false;
        return v;
    }

    /** True exactly once on the frame the witch releases its straight projectile (GamePanel spawns it). */
    public boolean consumeWitchProjectile() {
        boolean v = witchProjectileLatched;
        witchProjectileLatched = false;
        return v;
    }

    /**
     * Applies a fixed amount of damage from a non-melee source (the witch's redirected
     * projectile). Flashes red, bleeds, staggers, and dies like {@link #takeHit} but with
     * a caller-chosen damage number instead of {@code MELEE_DAMAGE}.
     */
    public void applyDamage(int amount, float sourceX, float sourceY) {
        if (state == State.DEATH) {
            return;
        }
        health -= amount;
        flashMillis = FLASH_DURATION;
        boolean killing = health <= 0;
        spawnBlood(sourceX, sourceY, killing);
        if (killing) {
            health = 0;
            kill();
            return;
        }
        state = State.HIT;
        (facingLeft ? hitLeft : hitRight).reset();
    }
}

/**
 * A single short-lived 2D pixel-art blood droplet. Positions and velocities are
 * in map-image pixel space (the same units as sprite centres) so they transform
 * with the scene. {@code size} is in source-art pixels (rendered chunky).
 */
/**
 * A single short-lived reflective glint spark for the block FX. Positions and
 * velocities are in map-image pixel space (like BloodParticle). {@code silver}
 * picks the cool-metal tint versus pure white.
 */
class SparkFx {
    float x;
    float y;
    float vx;
    float vy;
    int life;
    final int maxLife;
    final int size;
    final boolean silver;

    SparkFx(float x, float y, float vx, float vy, int lifeMillis, int size, boolean silver) {
        this.x = x;
        this.y = y;
        this.vx = vx;
        this.vy = vy;
        this.life = lifeMillis;
        this.maxLife = lifeMillis;
        this.size = size;
        this.silver = silver;
    }
}

class BloodParticle {
    float x;
    float y;
    float vx;
    float vy;
    int life;
    final int maxLife;
    final int size;
    /** Red shade variant: 0 = bright arterial, 1 = mid, 2 = dark clotted. */
    final int tone;
    /** When true the droplet is drawn as an elongated motion streak, not a dot. */
    final boolean streak;

    BloodParticle(float x, float y, float vx, float vy, int lifeMillis, int size,
            int tone, boolean streak) {
        this.x = x;
        this.y = y;
        this.vx = vx;
        this.vy = vy;
        this.life = lifeMillis;
        this.maxLife = lifeMillis;
        this.size = size;
        this.tone = tone;
        this.streak = streak;
    }
}

/**
 * A coin dropped when a zombie is fully killed. It performs an 8-bit-style "intro"
 * (drops in from slightly above with a small bounce), then spins in place on the
 * ground using the first 7 frames of CoinAsset.png. When the player comes within a
 * set radius it magnetises toward them, and on pickup it plays the last 4 frames of
 * the sheet as a sparkle burst before vanishing.
 *
 * <p>This is a plain data holder; the game loop drives its physics/state machine so
 * the pickup logic can read the player position and shared timing.
 */
class CoinPickup {
    /** Lifecycle states. */
    static final int DROPPING = 0; // intro fall + resting spin
    static final int MAGNET = 1;   // travelling toward the player
    static final int SPARKLE = 2;  // collected; playing the sparkle burst

    /** Intro drop height (map px) and fall tuning (map px/s, map px/s^2). */
    static final float DROP_HEIGHT = 64f;
    static final float GRAVITY = 1500f;
    static final float RESTITUTION = 0.32f;
    /** A bounce is only played when the impact speed exceeds this. */
    static final float BOUNCE_MIN = 120f;

    float x;
    float y;
    final float restY;  // the y the coin settles at
    float vx;           // horizontal velocity while magnetised
    float vy;           // vertical velocity during the fall / while magnetised
    boolean landed = false;

    int state = DROPPING;
    int animClock;      // ms accumulator for the current animation's frame advance
    int frame;          // current frame index within the active animation

    CoinPickup(float x, float y) {
        this.x = x;
        this.restY = y;
        this.y = y - DROP_HEIGHT; // start a little above and drop in
        this.vy = 0f;
    }
}

/**
 * A rare Power-Up pickup dropped (alongside a coin) in Wave Two. It first lands and plays
 * its idle loop — PowerUpAsset frames 1-4 (row 0 of the 4x2 sheet) — spinning on the ground
 * until the player wanders within {@link GamePanel#POWERUP_PICK_RANGE}. Once collected it
 * plays frames 5-8 (row 1, the "collect" animation) while travelling in a STRAIGHT line
 * from its ground spot directly into the player, then triggers the weapon-choice freeze.
 * Positions are in map-image pixel space (like {@link CoinPickup}).
 */
class PowerUpPickup {
    /** Lifecycle states. */
    static final int IDLE = 0;     // landed, looping frames 1-4 on the ground
    static final int COLLECT = 1;  // travelling to the player on frames 5-8
    static final int DONE = 2;     // absorbed; the choice flow has been triggered
    static final int INTRO = 3;    // spawning: PowerUpIntroAsset plays, then lands as IDLE

    float x;
    float y;
    float startX;   // where the linear collect path begins
    float startY;
    /** ms accumulator for the current frame advance. */
    int animClock = 0;
    /** Frame index within the active animation (0..3). */
    int frame = 0;
    /** 0..1 progress along the straight collect line toward the player. */
    float travel = 0f;
    int state = IDLE;

    PowerUpPickup(float x, float y) {
        this.x = x;
        this.y = y;
        this.startX = x;
        this.startY = y;
    }
}

/**
 * A single witch projectile: travels in a straight line at a fixed velocity toward the
 * spot the player was standing when it was fired. The player can dodge by moving; it is
 * parryable (the guard deflects it back at the witch) but cannot be blocked. Positions
 * and velocities are in map-image pixel space (like BloodParticle). Once reflected it
 * homes toward the witch's centre (re-aimed each frame) and, on landing, deals a reduced
 * chunk of its damage.
 */
class WitchProjectile {
    float x, y;
    float vx, vy;
    /** True after the player has parried it: it now flies back toward the witch. */
    boolean reflected = false;
    /** Damage it would do to the player (a quarter of their max health). */
    final int damage;
    /** Damage it does back to the witch when reflected (75% of {@link #damage}). */
    final int reflectDamage;
    /** One-shot animation clock (ms) and frame index for the WitchProjectileAsset strip. */
    int animClock = 0;
    int frame = 0;

    WitchProjectile(float x, float y, float vx, float vy, int damage) {
        this.x = x;
        this.y = y;
        this.vx = vx;
        this.vy = vy;
        this.damage = damage;
        this.reflectDamage = Math.max(1, (int) Math.round(damage * 0.75f));
    }
}

/**
 * The SummonZombiesAsset fade-in burst played at the witch when it calls two zombies in.
 * A short one-shot loop (the asset already encodes the fade) drawn centred on a world
 * point; it is purely cosmetic and is dropped once its frames run out.
 */
class SummonFx {
    float x, y;
    int clock = 0;
    SummonFx(float x, float y) {
        this.x = x;
        this.y = y;
    }
}

/**
 * The WitchProjectileImpactAsset burst played where a reflected projectile strikes the
 * witch. One-shot; removed when its frames complete.
 */
class ImpactFx {
    float x, y;
    int clock = 0;
    ImpactFx(float x, float y) {
        this.x = x;
        this.y = y;
    }
}

/**
 * A boss missile in flight: a straight projectile (drawn from the accepted missile weapon's
 * art) launched by the Harebinger at the survivor. Detonates a cosmetic impact burst and
 * damages the player on contact, or simply fizzles once its short fuse runs out.
 */
class BossMissile {
    float x, y;
    float vx, vy;
    int clock = 0;
    int frame = 0;
    final int damage;
    BossMissile(float x, float y, float vx, float vy, int damage) {
        this.x = x;
        this.y = y;
        this.vx = vx;
        this.vy = vy;
        this.damage = damage;
    }
}

/**
 * A boss arcane/fire beam: a telegraphed world-space line that the Harebinger lances along
 * the direction it faced at launch. After a brief windup the beam goes "hot" and damages the
 * survivor once if they are standing within its width along its length. Purely aimed at
 * launch, so the player can step out of the line to avoid it.
 */
class BossBeam {
    float x, y;          // origin (the boss, at launch)
    float ang;           // world angle (radians) of the beam direction
    float len;           // reach in map px
    int clock = 0;       // elapsed ms since launched
    boolean hit = false; // already damaged the player this cast
    BossBeam(float x, float y, float ang, float len) {
        this.x = x;
        this.y = y;
        this.ang = ang;
        this.len = len;
    }
}

/**
 * Per-weapon art + tuning for the accepted power-up weapons (sniper / submachine / missile).
 * Holds the loaded shot-strip and impact-grid frames plus fire-rate, damage and projectile
 * behaviour. A single shared instance per weapon type lives on the panel; {@link #fireMs}
 * gates the rate (no reload). Populated once at boot in {@code loadWeaponFx}.
 */
class WeaponDef {
    /** Single-row shot strip (tracer/rocket) played flying toward the target. */
    final java.util.List<BufferedImage> projFrames = new java.util.ArrayList<>();
    /** 8x2 impact burst played where the shot lands. */
    final java.util.List<BufferedImage> impactFrames = new java.util.ArrayList<>();
    float projAspect = 1f;
    float impactAspect = 1f;
    /** ms between shots (the only fire-rate gate). */
    int fireMs = 500;
    int damage = 1;
    /** Ignite the target outright (sniper) regardless of its hp bar. */
    boolean instakill = false;
    /** Detonate an area burst (missile). */
    boolean splash = false;
    float splashRadius = 0f;
    /** Travel speed of the shot in map px / second. */
    float projSpeed = 600f;
    int projDraw = 48;
    int projFrameMs = 60;
    int impactDraw = 100;
    int impactFrameMs = 55;
    /**
     * When true the projectile strip is anchored by its TAIL at the muzzle and extends forward
     * along its velocity (nose ahead), rather than being centred on the shot point. Use this for
     * long tracers (the sniper beam) so the streak leaves the survivor instead of half of it
     * rendering behind them.
     */
    boolean forwardAnchored = false;
}

/** A single accepted-weapon shot in flight, homing on {@code target} until it connects. */
class WeaponShot {
    float x, y;
    float vx, vy;
    Enemy target;
    WeaponDef def;
    int clock = 0;
    int frame = 0;
    WeaponShot(float x, float y, float vx, float vy, Enemy target) {
        this.x = x;
        this.y = y;
        this.vx = vx;
        this.vy = vy;
        this.target = target;
    }
}

/** A one-shot weapon FX burst (currently used for impacts) drawn centred on a world point. */
class WeaponFx {
    final WeaponDef def;
    float x, y;
    int clock = 0;
    WeaponFx(WeaponDef def, float x, float y) {
        this.def = def;
        this.x = x;
        this.y = y;
    }
}

/**
 * 2D game panel that renders a top-down map (e.g. the survivor safehouse) and a
 * keyboard-driven player over it for NationZ: Retribution Protocol.
 *
 * <p>The map is scaled to fit the panel and centered. The player lives in map-image
 * pixel coordinates and is drawn through the same transform, so it stays glued to the
 * map regardless of window size. A fixed-timestep-ish loop drives updates and repaints.
 */
class GamePanel extends JPanel implements Runnable {

    private static final int TARGET_FPS = 60;

    private final BufferedImage mapImage;
    private final Player player;
    /**
     * All live zombies, indexed by spawn point. Each entry is the enemy currently
     * occupying that spawn point, or {@code null} while its zombie is dead and waiting
     * out the respawn delay. {@link #respawnTimers} runs parallel to this and counts
     * down (ms) the pause before a fresh zombie drops in at that point; a value of
     * {@code -1} means a live zombie currently occupies the slot. Keeping one zombie
     * per point alive simultaneously is what makes ALL spawn points active at once.
     */
    private Enemy[] enemySlots = new Enemy[0];
    private int[] respawnTimers = new int[0];
    private final KeyInput input = new KeyInput();

    /**
     * Respawn wiring: {@code enemySheet} is kept so the panel can build a fresh zombie
     * at {@code enemySpawnX/Y} after the current one vanishes. {@code enemyRespawnMillis}
     * counts down the brief pause before the next zombie appears. Set via {@link #setRespawnEnemy}.
     */
    private SpriteSheet enemySheet;
    /**
     * Spawn points (map px). The time-based Wave One director
     * ({@link #updateWaveSpawns}) drops zombies into whichever of these are currently free,
     * so at most one zombie occupies each point at a time. Point 0 is the intro zombie's
     * spot.
     */
    private int[][] enemySpawns = {
            { 376, 702 }, { 1356, 579 },
            { 250, 250 }, { 1650, 260 },
            { 300, 1200 }, { 1620, 1240 },
            { 960, 180 }, { 960, 1380 }
    };
    private static final int ENEMY_RESPAWN_DELAY = 1200;

    /**
     * Wave director. The scripted opening pair (the first two zombies, dropped by
     * {@link #releaseEnemyWave}) plays out first; the timed horde only starts once BOTH of
     * those are killed. From then on, every {@link #WAVE_SPAWN_EVERY_MS} (4 s) a random
     * batch of {@link #WAVE_SPAWN_MIN}..{@link #WAVE_SPAWN_MAX} (1-3) zombies drop into the
     * two main spawn locations ({@link #WAVE_SPAWN_POINTS}), each into whichever is free.
     */
    private static final int WAVE_INTRO_PAIR_KILLS = 2;     // gate: kill the opening pair first
    private static final int WAVE_SPAWN_EVERY_MS = 12000;   // horde cadence: every 12 s
    private static final int WAVE_SPAWN_MIN = 2;            // fixed batch: a pair
    private static final int WAVE_SPAWN_MAX = 2;            // fixed batch: a pair
    private static final int WAVE_SPAWN_POINTS = 2;         // drops only into the 2 main points
    private int waveKills = 0;
    /** ms since the player took control, and the countdown to the next director spawn. */
    private int waveElapsedMillis = 0;
    private int waveSpawnTimerMillis = 0;
    /** True once the opening pair is dead and the timed horde has taken over. */
    private boolean waveDirectorArmed = false;
    /** Picks the random batch size and the random spawn location each beat. */
    private final java.util.Random waveRandom = new java.util.Random();
    /** Rotates which free spawn point the next zombie drops into, so they spread out. */
    private int waveSpawnCursor = 0;

    /**
     * Parry health reward: after a successful parry finishes, a looping sparkle sprite
     * ({@code HealthAsset.png}, 368x96 = 8x2 grid of 46x48 tiles) rides the survivor while their
     * health climbs a small amount, animated up over {@link #HEALTH_SPARKLE_MS} so the bar
     * visibly fills for the duration of the effect. {@code healthSparkleMillis} counts the
     * remaining effect time (single-writer on the loop thread).
     */
    private final java.util.List<BufferedImage> healthSparkleFrames = new java.util.ArrayList<>();
    /** Width/height of one HealthAsset tile so the heal sprite is drawn undistorted. */
    private float healthSparkleAspect = 1f;
    private static final int HEALTH_SPARKLE_MS = 1600;
    private static final int HEALTH_SPARKLE_FRAME_MS = 80;
    private static final int HEALTH_SPARKLE_HEAL = 10;
    /**
     * The HealthAsset ring is sized relative to the survivor so it fully encircles them:
     * its drawn height is the player's on-screen sprite size multiplied by this factor.
     */
    private static final float HEALTH_SPARKLE_COVER = 1.5f;
    /** Frame timing for the communication + respawn overlay animations. */
    private static final int OVERLAY_FRAME_MS = 70;

    /**
     * Speech-bubble animation ({@code CommunicationAsset.png}, 8x3 grid = 24 tiles of
     * 36x36) shown floating above the survivor's head whenever they are the one talking
     * (the current dialogue line's speaker is {@code "SURVIVOR"}). Loops while active.
     */
    private final java.util.List<BufferedImage> communicationFrames = new java.util.ArrayList<>();
    private int communicationClockMillis = 0;
    private boolean communicationWasActive = false;

    /**
     * Reanimation burst ({@code RespawnAsset.png}, 8x2 grid = 16 tiles of 48x64) played
     * once at the survivor's feet the instant they come back to life (the {@code ???}
     * "welcome back" line that follows the heart minigame). {@code respawnMillis} counts
     * the remaining one-shot playback.
     */
    private final java.util.List<BufferedImage> respawnFrames = new java.util.ArrayList<>();
    private float respawnAspect = 1f;
    private int respawnMillis = 0;
    /**
     * When set at revive, the burst waits until the welcome-back dialogue has faded
     * (respawnQueued -> respawnPendingMillis) and then plays for RESPAWN_ANIM_MS. This
     * makes the heavenly reanimation land AFTER the dialogue rather than on top of it.
     */
    private boolean respawnQueued = false;
    private int respawnPendingMillis = 0;
    /** Longer one-shot playback of the heavenly reanimation burst. */
    private static final int RESPAWN_ANIM_MS = 1600;
    /** Delay after the welcome-back dialogue fades before the burst starts. */
    private static final int RESPAWN_DIALOGUE_GAP_MS = 1000;
    /**
     * Heavenly halo ({@code HealthAsset.png} ring) that rides just above the survivor's
     * crown. It ignites the instant the heart-reanimate minigame is completed and stays
     * on through the revive; once control returns to the survivor it holds for
     * {@link #HALO_LINGER_MS} more before fading out. {@code haloMillis} is the effect's
     * own loop clock (for the ring's idle animation), {@code haloActive} gates drawing,
     * and {@code haloLingerMillis} counts the post-control fade delay. Loop-thread only.
     */
    private boolean haloActive = false;
    private int haloMillis = 0;
    private int haloLingerMillis = 0;
    private static final int HALO_LINGER_MS = 1000;
    /** Halo ring size relative to the survivor's on-screen sprite (a touch smaller than the heal sparkle). */
    private static final float HALO_COVER = 1.15f;
    /** Gap between the ring's centre and the crown of the head, as a fraction of its height. */
    private static final float HALO_HEAD_GAP = 0.55f;
    /** Matches Player.PARRY_DURATION: the sparkle starts after the parry star clears. */
    private static final int PARRY_FX_DURATION = 600;
    private int healthSparkleMillis = 0;
    private int healthSparklePendingMillis = 0; // wait for the parry star to finish first
    private int healthSparkleHealed = 0;        // HP already paid out this sparkle

    /** Total coins collected, shown by the HUD coin counter. */
    private int coinsCollected = 0;

    private volatile boolean running = false;
    private Thread gameThread;

    // Map-to-panel transform, recomputed each paint and reused for the player.
    private double scale = 1.0;
    private int offsetX = 0;
    private int offsetY = 0;

    // TEMP: hover coordinate readout (in map-image pixel space, the same units
    // the Player(worldX, worldY, ...) constructor uses). Toggle with the H key.
    private volatile boolean showCoords = false; // debug overlay stays off by default
    private volatile int mousePanelX = -1;
    private volatile int mousePanelY = -1;

    /**
     * Damage feedback overlays. {@code hitFlashMillis} drives a quick red screen-edge
     * flash on each hit; the redder full-frame vignette scales with missing health.
     * The heart-pop frames + {@code deathOverlayMillis} drive the on-death red screen
     * and centered "life lost" heart animation.
     */
    private static final int HIT_FLASH_DURATION = 380;
    private int hitFlashMillis = 0;
    private final java.util.List<BufferedImage> heartFrames = new java.util.ArrayList<>();
    private static final int HEART_FRAME_MS = 110;
    private int deathOverlayMillis = 0;
    private static final int DEATH_FADE_IN_MS = 700;
    /** Delay after the death flicker ends before the heart pops (ms). */
    private static final int HEART_START_DELAY = 300;

    /**
     * Health-bar UI (top-right): {@code barUnder} is the empty track, {@code barFill}
     * the red health fill (clipped to the player's health ratio), and {@code barOver}
     * the frame drawn on top. {@code HEALTH_BAR_PAD} keeps the widget off the exact
     * corner so it reads as spaced/padded HUD furniture.
     */
    private BufferedImage barUnder;
    private BufferedImage barFill;
    private BufferedImage barOver;
    // Larger padding keeps the HUD well clear of the panel edge; the bar is drawn
    // at a fraction of its native 256x40 size so it reads as a compact widget.
    private static final int HEALTH_BAR_PAD = 48;
    private static final float HEALTH_BAR_SCALE = 0.5f;

    /**
     * Coin pickup system: {@code coinSpin} holds the first 7 frames of
     * CoinAsset.png (the idle spin loop), {@code coinSparkle} the last 4 frames
     * (the pickup sparkle). Coins are spawned once the enemy fully vanishes and
     * then live in {@code coins} until collected.
     */
    private final java.util.List<BufferedImage> coinSpin = new java.util.ArrayList<>();
    private final java.util.List<BufferedImage> coinSparkle = new java.util.ArrayList<>();
    private final java.util.List<CoinPickup> coins = new java.util.ArrayList<>();

    // ---- Power-Up pickup + weapon-choice runtime state --------------------------------
    /** Idle loop = PowerUpAsset frames 1-4 (row 0); collect burst = frames 5-8 (row 1). */
    private final java.util.List<BufferedImage> powerUpIdle = new java.util.ArrayList<>();
    private final java.util.List<BufferedImage> powerUpCollect = new java.util.ArrayList<>();
    /** The centered PowerUpAnimationAsset reveal frames (played during REVEALING). */
    private final java.util.List<BufferedImage> powerUpReveal = new java.util.ArrayList<>();
    /** Aspect ratio (w/h) of one PowerUpAnimationAsset tile, for centered sizing. */
    private float powerUpRevealAspect = 1f;
    /** Live ground power-ups awaiting collection. */
    private final java.util.List<PowerUpPickup> powerUps = new java.util.ArrayList<>();
    /** Intro burst frames (PowerUpIntroAsset.png, 8x2 grid) played at a spawn spot. */
    private final java.util.List<BufferedImage> powerUpIntroFrames = new java.util.ArrayList<>();
    /** Aspect ratio (w/h) of one PowerUpIntroAsset tile. */
    private float powerUpIntroAspect = 1f;
    /** Current weapon-choice flow stage (world is frozen while not {@code NONE}). */
    private volatile PowerUpStage powerUpStage = PowerUpStage.NONE;
    /** The single power-up driving the active collect/reveal (null when idle). */
    private PowerUpPickup activePowerUp = null;
    /** Index into {@link #POWERUP_WEAPONS} chosen for the current prompt. */
    private int powerUpChoice = -1;
    /** True once Wave Two's guaranteed first-kill power-up has dropped; resets each Wave Two. */
    private boolean powerUpFirstDropDone = false;
    /** ms clock for the centered reveal animation. */
    private int powerUpRevealClock = 0;
    /** ms clock used to drive the rainbow/wave text animation in the prompt. */
    private long powerUpPromptMillis = 0;
    /** Accept / Deny hit-rects (written in paint, read by the click handler). */
    private volatile java.awt.Rectangle powerUpAcceptRect = new java.awt.Rectangle();
    private volatile java.awt.Rectangle powerUpDenyRect = new java.awt.Rectangle();

    /** The looping BuffAsset.gif frames shown beside the survivor while the buff is active. */
    private final java.util.List<BufferedImage> buffFrames = new java.util.ArrayList<>();
    /** Aspect ratio (w/h) of one BuffAsset tile. */
    private float buffAspect = 40f / 48f;
    /** True while the accepted power-up buff timer is running. */
    private volatile boolean buffActive = false;
    /** Set when the player accepts; consumed to start the buff once control returns. */
    private boolean buffGranted = false;
    /**
     * Top-sheet column of the ACCEPTED weapon's upper body (mapped from {@link #powerUpChoice}
     * at resolve time, since the choice index is cleared just before the buff starts).
     * {@code 0} means none. SMG=9, Sniper=12, Missile=13.
     */
    private int buffWeaponCol = 0;
    /** ms left on the buff (counts down from {@link #POWERUP_BUFF_MS}). */
    private volatile int buffRemainingMs = 0;
    /** ms clock driving the buff frame loop + its fade-in. */
    private volatile int buffClockMs = 0;
    private static final int POWERUP_BUFF_MS = 10000;
    private static final int POWERUP_BUFF_FADE_MS = 500;
    private static final int BUFF_FRAME_MS = 90;
    private static final int BUFF_ICON_DRAW = 30;   // screen px of the hourglass buff icon
    private static final int BUFF_DRAW = 52;        // screen px height of the beside-head gif

    // ---- Target reticle (TargetAsset) shown for the duration of an accepted power-up -----
    /** TargetAsset.png loop frames (4 tiles, 1 row). Frames 1-4 play on lock and on travel. */
    private final java.util.List<BufferedImage> targetFrames = new java.util.ArrayList<>();
    /** Aspect ratio (w/h) of one TargetAsset tile. */
    private float targetAspect = 1f;
    /** ms per reticle frame (TargetAsset frames 1-4). */
    private static final int TARGET_FRAME_MS = 110;
    /** ms the reticle takes to glide from its old spot to a newly clicked enemy. */
    private static final int TARGET_TRAVEL_MS = 320;
    /**
     * Reticle draw size, as a fraction of the targeted enemy's sprite size. Sized to cover the
     * head/face (not the whole body) so the mark reads as sitting directly on the face.
     */
    private static final float TARGET_DRAW_FRAC = 0.62f;
    /**
     * How far above an enemy's centre (fraction of its sprite size) the face sits. The zombie
     * sprite is drawn centred on its body, with the head/face occupying roughly the top 30%,
     * so the reticle anchors there to cover the face (not float above the head).
     */
    private static final float TARGET_HEAD_LIFT_FRAC = 0.29f;
    /** Continuously running clock that drives the 1-2-3-4 reticle loop (never freezes). */
    private int targetAnimClock = 0;
    /** Extra half-width (map px) added to an enemy body radius when hit-testing a click. */
    private static final float TARGET_CLICK_PAD = 16f;
    /** World-space centre of the reticle (eased toward the live target while traveling). */
    private float targetCurX = 0f;
    private float targetCurY = 0f;
    /** World-space spot the reticle started its current glide from. */
    private float targetFromX = 0f;
    private float targetFromY = 0f;
    /** ms clock since the current (re)lock began; drives the eased glide + 1-4 frame play. */
    private int targetTravelClock = 0;
    /** The enemy the reticle is currently locked to (null = none). Loop-thread only. */
    private Enemy targetRef = null;
    /** True while the reticle should be shown for the active buff. Cleared with the buff. */
    private volatile boolean targetActive = false;
    /** Pending re-target request from a click (EDT writes, loop thread consumes). */
    private volatile boolean targetClickPending = false;
    /** Map-space click position captured on the EDT for {@link #targetClickPending}. */
    private volatile float targetClickX = 0f;
    private volatile float targetClickY = 0f;
    /** ms clock of how long the reticle has been active this buff (for its fade-in). */
    private int targetOnClock = 0;
    /** ms left on the reticle fade-out once the buff has ended (counts down to hide). */
    private int targetFadeMs = 0;
    /** True while the reticle is doing its end-of-buff fade-out. */
    private boolean targetFading = false;
    /** ms the reticle takes to fade out when the buff expires. */
    private static final int TARGET_FADE_MS = 500;
    /** True until the reticle's first (on-accept) lock onto an enemy has been placed. */
    private boolean targetPlaced = false;

    // ---- Accepted-weapon firing (E key) — sniper / submachine / missile -------------------
    /**
     * Per-weapon art + behaviour. The accepted buff grants one of three weapon defs (chosen by
     * {@link #buffWeaponCol}); pressing E fires it at the reticle's current target. No reloading
     * — a per-weapon cooldown gate ({@code fireMs}) is the only restriction. {@code null} until
     * loaded.
     */
    private final WeaponDef sniperDef = new WeaponDef();
    private final WeaponDef smgDef = new WeaponDef();
    private final WeaponDef missileDef = new WeaponDef();
    /** The def the survivor is currently wielding (loop-thread only; null = bare hands). */
    private WeaponDef currentWeapon = null;
    /** ms since the last shot; a shot fires once this reaches the weapon's fireMs. */
    private int weaponFireClock = 0;
    /** Live shots in flight toward their targets (loop-thread only). */
    private final java.util.List<WeaponShot> weaponShots = new java.util.ArrayList<>();
    /** One-shot muzzle/attack bursts at the survivor (loop-thread only). */
    private final java.util.List<WeaponFx> weaponMuzzles = new java.util.ArrayList<>();
    /** One-shot impact bursts on the field (loop-thread only). */
    private final java.util.List<WeaponFx> weaponImpacts = new java.util.ArrayList<>();

    /** Draw size (map px) of the 16x16 source coin tiles. */
    private static final int COIN_DRAW_SIZE = 56;
    /** Centre-to-centre distance within which a coin starts homing on the player. */
    private static final float COIN_MAGNET_RANGE = 160f;
    /** Distance within which a magnetised coin is considered collected. */
    private static final float COIN_COLLECT_RANGE = 36f;
    /** Magnet acceleration (map px/s^2) toward the player; ramps the closer it gets. */
    private static final float COIN_MAGNET_ACCEL = 800f;
    /** Speed the sparkle animation advances at (ms per frame). */
    private static final int COIN_SPARKLE_MS = 70;
    /** Speed the spin animation advances at (ms per frame). */
    private static final int COIN_SPIN_MS = 90;

    // ---- Power-Up pickup + weapon-choice flow ---------------------------------------
    /** Centre-to-centre distance (map px) within which a landed power-up starts collecting. */
    private static final float POWERUP_PICK_RANGE = 170f;
    /** Ground draw size (map px) of the 80x80 source power-up tiles. */
    private static final int POWERUP_DRAW_SIZE = 64;
    /** ms per idle frame (PowerUpAsset frames 1-4 loop). */
    private static final int POWERUP_IDLE_MS = 160;
    /** ms per collect frame (PowerUpAsset frames 5-8), also the collect travel duration. */
    private static final int POWERUP_COLLECT_MS = 110;
    /** ms per reveal frame (PowerUpAnimationAsset). */
    private static final int POWERUP_REVEAL_MS = 130;
    /** Fraction of the panel height the centered reveal animation is sized to. */
    private static final double POWERUP_REVEAL_FRAC = 0.42;
    /** Chance (out of 1000) that a Wave Two kill drops a power-up in addition to its coin. */
    private static final int POWERUP_DROP_PERMILLE = 140;
    /** ms per intro-burst frame (PowerUpIntroAsset, 16 frames). */
    private static final int POWERUP_INTRO_FRAME_MS = 130;
    /** Ground draw height (map px) of the 104x112 intro tiles. */
    private static final int POWERUP_INTRO_DRAW = 84;
    /** How often (ms) a fresh power-up spawns during Wave Three. */
    private static final long POWERUP_INTRO_INTERVAL_MS = 12000;
    /** Max simultaneous ground power-ups (intro spawner stops above this). */
    private static final int POWERUP_MAX_LIVE = 3;
    /** Min distance (map px) the intro spawn keeps from the boss body. */
    private static final float POWERUP_SPAWN_MIN_BOSS_DIST = 420f;

    /** ms for the gray wash (and reveal animation) to fade in. */
    private static final int POWERUP_BG_FADE_MS = 420;
    /** ms for the prompt text + buttons to fade in (and back out on a click). */
    private static final int POWERUP_PROMPT_FADE_MS = 340;
    /** how long (ms) the world stays frozen after the outro animation finishes. */
    private static final int POWERUP_RESUME_HOLD_MS = 1000;
    /**
     * Index into the reveal sheet where the first half (played before the prompt) ends.
     * The frames from here to the end are the "rest" played after Accept/Deny.
     */
    private static final int POWERUP_REVEAL_SPLIT = 8;

    /** The three selectable weapons (the reveal prompt shows ONE, picked at random). */
    private static final String[] POWERUP_WEAPONS = {
        "MISSILE LAUNCHER", "SNIPER", "SUBMACHINE GUN"
    };

    /**
     * Stages of the power-up weapon-choice flow. {@link #NONE} means no flow is active.
     * While anything but {@link #NONE} is set the world is frozen (enemies and the player
     * stop) and the survivor's input is locked.
     */
    private enum PowerUpStage {
        NONE,
        COLLECTING, // power-up is being absorbed (linear fly-to-player)
        REVEALING,  // first half of PowerUpAnimationAsset plays + wash fades in
        CHOOSING,   // animation held; weapon-name + Accept/Deny prompt is up
        OUTRO,      // prompt/wash fade out, the rest of the animation plays
        WAITING     // animation done; brief freeze before control returns
    }

    /** On-screen (px) size of the HUD heart/coin icons (enlarged so the heart matches
     *  the coin) and the pixel digit cell. */
    private static final int HUD_ICON_SIZE = 40;
    private static final int HUD_ICON_GAP = 10;
    private static final int HUD_DIGIT_CELL = 6; // screen px per pixel-font "pixel"

    /**
     * Dialogue/chat box: appears {@link #DIALOGUE_TRIGGER_MS} after the panel loads. The
     * top shows the contact portrait (tile 0,0 of contact_scientist_top.png = 293x250);
     * below it, the speaker name and a wavy, animated 8-bit pixel-text line. Sample
     * script in {@link #DIALOGUE_LINES}; click to advance. All state is on EDT + loop
     * thread, guarded by {@code volatile}/single-writer conventions used elsewhere.
     */
    private BufferedImage dialoguePortrait;
    private static final String[][] DIALOGUE_LINES = {
            {"SURVIVOR", "..."},
            {"SURVIVOR", "Huh, where am I?"},
            {"???", "Here arrives our hero, the last hope of humanity."},
            {"SURVIVOR", "Who are you?"},
            {"???", "In time...you'll see. "},
            {"SURVIVOR", "I don't know what you're talking about-"},
            {"ZOMBIE", "*Roars*"},
            {"SURVIVOR", "WHAT IS THAT??"},
            {"???", "Your downfall, now the game begins..."},
            {"???", "You'll figure it out."},
    };

    /**
     * Death→reanimate dialogue, spoken by the {@code ???} narrator. The exact wording is
     * required by design; the heart minigame begins right after the last line.
     */
    private static final String[][] DEATH_LINES = {
            {"???", "Oh, no, no, no, your journey isn't over yet."},
            {"???", "This is just the beginning, my friend!"},
            {"???", "Click the heart to reanimate."},
    };
    /** Spoken once the heart minigame succeeds, just before the survivor flickers back. */
    private static final String[][] RETURN_LINES = {
            {"???", "Welcome back, we missed you."},
    };

    /**
     * Wave One→Two intermission, spoken by the {@code ???} narrator after every zombie
     * dies when the Wave One countdown hits zero, immediately before the Wave Two title
     * card fires.
     */
    private static final String[][] INTERMISSION_LINES = {
            {"???", "Impressive. You are more intuitive than I thought."},
            {"???", "You definitely aren't ready for my minions..."},
    };

    /**
     * Wave Three finale beat 1: the Harebinger concedes after wiping the field. (The {@code ???}
     * narrator and the Harebinger are the same entity, so once it commits to appearing it speaks
     * under its own name for the rest of the cinematic.)
     */
    private static final String[][] FINALE_CONCEDE_LINES = {
            {"THE HAREBINGER", "You've surprised me, I must admit."},
    };
    /**
     * Finale beat 2: the Harebinger offers to let the survivor walk, prompting the survivor to
     * demand a confrontation (camera pushes in on the survivor to speak it).
     */
    private static final String[][] FINALE_LETGO_LINES = {
            {"THE HAREBINGER", "I guess, with this, I'll have to let you go..."},
    };
    /** Spoken by the SURVIVOR while the camera is tight on them. */
    private static final String[][] FINALE_SURVIVOR_LINES = {
            {"SURVIVOR", "No...you are the cause of all of this, face me."},
    };
    /** The Harebinger answers the demand with silence (camera eases back out). */
    private static final String[][] FINALE_SILENCE_LINES = {
            {"THE HAREBINGER", "*Silence*"},
    };
    /**
     * The Harebinger announces its own arrival. The word "Harebinger" renders in animated
     * rainbow (see {@link #finaleRainbowToken}) while the whole line waves.
     */
    private static final String[][] FINALE_ANNOUNCE_LINES = {
            {"THE HAREBINGER", "The Harebinger has arrived."},
    };
    /** Spoken by the Harebinger itself once it drops on the field (camera on the hare). */
    private static final String[][] FINALE_HARE_LINES = {
            {"THE HAREBINGER", "The time has arrived."},
    };
    /** The Harebinger's last words on defeat (camera zoomed in on it). */
    private static final String[][] BOSS_DEFEAT_LINES = {
            {"THE HAREBINGER", "NOOOOOO. I'll be back, prepare well."},
    };
    /** The token in the announcement line that should read as rainbow text. */
    private static final String FINALE_RAINBOW_TOKEN = "Harebinger";

    /**
     * Wave One finale (Harebinger) cinematic state. Set true for the whole scripted
     * sequence that runs when Wave One's countdown expires; the camera re-targets to the
     * survivor / hare based on {@link #finaleFocus} while it is active. {@link #hareSpawned}
     * drops the on-field hare sprite at the leftmost spawn point; {@link #finaleFocus} is
     * 0 = wide, 1 = survivor, 2 = hare; {@link #finaleRainbowToken} (nullable) makes the
     * dialogue renderer paint that word in animated rainbow. Loop-thread only.
     */
    private boolean finaleActive = false;
    private int finaleFocus = 0;
    private boolean hareSpawned = false;
    private String finaleRainbowToken = null;
    private double finaleFocusX = 0.0;
    private double finaleFocusY = 0.0;
    /** Per-frame idle clock for the on-field hare sprite. */
    private long hareAnimMillis = 0;

    // ===================== Wave Three boss combat (the Harebinger) =====================

    /**
     * Lines the Harebinger cycles through (one chosen at random each time it teleports).
     * Drawn under the {@code THE HAREBINGER} name + narrator portrait, like the finale beats.
     */
    private static final String[][] BOSS_TAUNTS = {
            {"THE HAREBINGER", "You're not getting away with this."},
            {"THE HAREBINGER", "Your end is inevitable."},
            {"THE HAREBINGER", "Hahahahaha, close one...if that were true."},
            {"THE HAREBINGER", "Your demise awaits."},
    };

    /** Teleport cadence and the witch-summon cadence (ms). */
    private static final int BOSS_TELEPORT_INTERVAL_MS = 10000;
    private static final int BOSS_WITCH_INTERVAL_MS = 15000;
    /** The boss moves/attacks a beat after teleporting so it isn't instant on arrival. */
    private static final int BOSS_TELEPORT_DURATION_MS = 1200;

    /** Boss missile tuning: speed (map px/s), per-hit damage, and draw size (map px). */
    private static final float BOSS_MISSILE_SPEED = 360f;
    private static final int BOSS_MISSILE_DAMAGE = Player.MAX_HEALTH / 6;
    private static final int BOSS_MISSILE_DRAW = 64;
    private static final int BOSS_MISSILE_FRAME_MS = 55;
    private static final int BOSS_MISSILE_FUSE_MS = 2600;
    /** How many missiles a single barrage spreads in a fan. */
    private static final int BOSS_MISSILE_COUNT = 3;

    /** Boss beam tuning: windup before it ignites, how long it stays hot, width, and reach. */
    private static final int BOSS_BEAM_WINDUP_MS = 650;
    private static final int BOSS_BEAM_HOT_MS = 450;
    private static final float BOSS_BEAM_WIDTH = 46f;
    private static final float BOSS_BEAM_LEN = 1200f;
    private static final int BOSS_BEAM_DAMAGE = Player.MAX_HEALTH / 5;

    /**
     * Live boss combat state (loop-thread only). {@link #bossActive} gates the whole system
     * and is set true once Wave Three begins. {@link #bossX}/{@link #bossY} are the boss's
     * world position (it starts at the finale spawn point and teleports around the arena).
     * The two clocks drive the 20 s teleport cycle and the 15 s witch-summon cycle; {@link
     * #bossAttackIndex} cycles missiles → witch-summon → beam on each teleport. The teleport
     * burst is played as a second, moving copy of the {@link #bossTeleportFrames} at {@link
     * #bossTeleportMillis}.
     */
    private boolean bossActive = false;
    private double bossX = 0.0;
    private double bossY = 0.0;
    private long bossTeleportClockMs = 0;
    private long bossWitchClockMs = 0;
    private int bossAttackIndex = 0;
    /** Counts up during a teleport burst (0 → BOSS_TELEPORT_DURATION_MS), then resets. */
    private long bossTeleportMillis = -1;
    private double bossTeleportFromX = 0.0;
    private double bossTeleportFromY = 0.0;
    private double bossTeleportToX = 0.0;
    private double bossTeleportToY = 0.0;
    private final java.util.List<BossMissile> bossMissiles = new java.util.ArrayList<>();
    private final java.util.List<BossBeam> bossBeams = new java.util.ArrayList<>();
    private final java.util.Random bossRandom = new java.util.Random();
    /** Cap on how many witches the boss may field at once: exactly one, so the
     *  survivor faces a single witch instead of an accumulating crowd. */
    private static final int BOSS_MAX_WITCHES = 1;
    /** Boss health pool: 300 hp (melee chips 10/swing; weapon damage scales with the gun). */
    private static final int BOSS_MAX_HEALTH = 1500;
    /** Damage the survivor's melee swing does to the boss per hit. */
    private static final int BOSS_MELEE_DAMAGE = 10;
    /** Wave Three spawn point (map px): the Harebinger drops in the lower-left of the arena. */
    private static final double BOSS_SPAWN_X = 508.0;
    private static final double BOSS_SPAWN_Y = 832.0;
    /**
     * Kite behaviour (mirrors the witch's stand-off band): the boss backs away while the
     * player is inside {@link #BOSS_MIN_DIST} and pushes back in when the gap exceeds
     * {@link #BOSS_LEASH}, so it always faces the player and stays reachable.
     */
    private static final float BOSS_MIN_DIST = 200f;
    private static final float BOSS_LEASH = 600f;
    /** Boss walk speed (map px/s). Under the player's 320 so the survivor can close in. */
    private static final float BOSS_MOVE_SPEED = 130f;
    /**
     * The boss does not back off every frame: it holds its ground for a random
     * BEAT, then retreats for a random BEAT, alternating — "moving back sometimes".
     */
    private static final long BOSS_BEAT_MIN_MS = 1200;
    private static final long BOSS_BEAT_MAX_MS = 3200;
    /** How long (ms) the boss death fade plays before it is cleared from the field. */
    private static final int BOSS_DEATH_FADE_MS = 1400;
    /** ms per frame of the boss walk animation (slow, heavy steps). */
    private static final int BOSS_WALK_FRAME_MS = 200;
    /** The black fade that runs after the boss's last words, before the victory screen. */
    private static final int VICTORY_FADE_MS = 1200;
    /** ms after a hit during which the boss flashes red. */
    private static final int BOSS_HIT_FLASH_MS = 150;
    /** Witch-summon gate: the boss only starts summoning this far into Wave Three. */
    private static final long BOSS_WITCH_GATE_MS = 30000;
    /** Boss claw (melee) attack: 15 s cadence, telegraph, then a swing. */
    private static final long BOSS_CLAW_INTERVAL_MS = 15000;
    /** ms the AttackIndicatorBoss telegraph plays before the swing. */
    private static final int BOSS_CLAW_INDICATOR_MS = 900;
    /** ms per telegraph frame (AttackIndicatorBoss, 4 frames). */
    private static final int BOSS_CLAW_INDICATOR_FRAME_MS = 225;
    /** ms per frame while the BossAttack strip cycles during the linear travel. */
    private static final int BOSS_CLAW_TRAVEL_FRAME_MS = 86;
    /** Speed (map px/s) of the travelling claw projectile. */
    private static final float BOSS_CLAW_PROJ_SPEED = 520f;
    /** Max travel (map px) from the boss before the claw dissipates unhitted. */
    private static final float BOSS_CLAW_MAX_DIST = 720f;
    /** Distance (map px) from the claw head at which it connects with the survivor. */
    private static final float BOSS_CLAW_HEAD_RADIUS = 70f;
    /** ms per impact frame (BossAttackImpact, 8 frames). */
    private static final int BOSS_CLAW_IMPACT_FRAME_MS = 85;
    /**
     * How far in front of the boss (toward the player) the claw's strike point — and thus
     * its AttackIndicatorBoss telegraph — is locked, so the cue reads as coming from the
     * boss rather than marking the survivor.
     */
    private static final float BOSS_CLAW_STRIKE_DIST = 220f;
    /** Ground draw size (map px) of the claw telegraph/impact bursts. */
    private static final int BOSS_CLAW_DRAW = 150;
    /** Boss meteor attack: 20 s cadence, target marker, then a falling meteor. */
    private static final long BOSS_METEOR_INTERVAL_MS = 20000;
    /** ms the MeteorTarget marker plays. */
    private static final int BOSS_METEOR_TARGET_MS = 1400;
    /** ms per target-marker frame (MeteorTarget, 8 frames). */
    private static final int BOSS_METEOR_TARGET_FRAME_MS = 175;
    /** ms the MeteorAttack fall animation plays. */
    private static final int BOSS_METEOR_FALL_MS = 700;
    /** ms of screen shake after the meteor lands. */
    private static final int BOSS_METEOR_SHAKE_MS = 650;
    /** Radius (map px) around the impact point that deals damage. */
    private static final float BOSS_METEOR_RADIUS = 230f;
    /** Ground draw size (map px) of the meteor target marker. */
    private static final int BOSS_METEOR_TARGET_DRAW = 190;
    /** Boss claw/meteor damage to the survivor: a quarter of max health (25). */
    private static final int BOSS_MELEE_DAMAGE_TO_PLAYER = Player.MAX_HEALTH / 4;
    private static final int BOSS_METEOR_DAMAGE = Player.MAX_HEALTH / 4;

    enum BossClawPhase { IDLE, INDICATOR, TRAVEL }
    enum BossMeteorPhase { IDLE, TARGET, FALL }

    /** Boss health (loop-thread only); the bar reads bossHealthRatio. */
    private int bossHealth = BOSS_MAX_HEALTH;
    /** True once the boss has died; the death fade plays, then it is cleared. */
    private boolean bossDefeated = false;
    /** ms into the death fade (0..BOSS_DEATH_FADE_MS) once defeated. */
    private long bossDeathClockMs = 0;
    /** ms the boss hit-flash has been running (counts down). */
    private int bossHitFlashMs = 0;
    /** Total ms the boss has been alive in Wave Three (drives the witch gate). */
    private long bossWaveElapsedMs = 0;
    /** Current locomotion beat: true = holding, false = backing off (random durations). */
    private boolean bossBeatHolding = true;
    /** ms left in the current locomotion beat. */
    private long bossBeatRemainingMs = 0;
    /** True on the frame the boss actually stepped (walk art) vs. holding (idle art). */
    private boolean bossMovingNow = false;
    /** ms accumulator for the boss walk animation (ticks only while stepping). */
    private long bossWalkAnimMs = 0;
    /** ms accumulator for the boss idle animation (ticks only while standing). */
    private long bossIdleAnimMs = 0;
    /** ms accumulator for the 15 s claw cycle. */
    private long bossMeleeClockMs = 0;
    /** ms accumulator for the 20 s meteor cycle. */
    private long bossMeteorClockMs = 0;
    /** Current claw phase. */
    private BossClawPhase bossClawPhase = BossClawPhase.IDLE;
    /** ms within the current claw phase. */
    private long bossClawPhaseMs = 0;
    /** Where the claw was aimed when the telegraph started (locked to the player). */
    private float bossClawStrikeX = 0f;
    private float bossClawStrikeY = 0f;
    /** ms clock for the one-shot impact burst (-1 = none playing). */
    private long bossClawImpactMs = -1;
    private float bossClawImpactX = 0f;
    private float bossClawImpactY = 0f;
    /** Claw projectile origin (the boss body centre) locked when it launches. */
    private float bossClawOrigX = 0f;
    private float bossClawOrigY = 0f;
    /** Locked launch angle (radians) of the travelling claw. */
    private double bossClawAng = 0.0;
    /** How far (map px) the claw has travelled from its origin. */
    private float bossClawProjDist = 0f;
    /** Current meteor phase. */
    private BossMeteorPhase bossMeteorPhase = BossMeteorPhase.IDLE;
    /** ms within the current meteor phase. */
    private long bossMeteorPhaseMs = 0;
    /** The point the meteor is aimed at (chosen at the start of the target phase). */
    private float bossMeteorX = 0f;
    private float bossMeteorY = 0f;
    /** ms of screen shake remaining after the meteor lands (counts down). */
    private long bossMeteorShakeMs = 0;
    /** Free-running clock for the meteor shake sines. */
    private long bossShakeClockMs = 0;
    /** True while the reticle is locked on the boss instead of an enemy. */
    private boolean targetBossLocked = false;
    /** ms accumulator for the 12 s power-up intro spawner (Wave Three only). */
    private long powerUpIntroClockMs = 0;

    /** The witch's spawn beat: a single {@code WITCH} screech, no portrait. */
    private static final String[][] WITCH_SCREECH_LINES = {
            {"WITCH", "*Screeches*"},
    };

    /**
     * The dialogue currently being painted/advanced. Defaults to the intro {@link
     * #DIALOGUE_LINES}; the death sequence swaps in {@link #DEATH_LINES}/{@link
     * #RETURN_LINES} so both flows reuse the same typewriter renderer.
     */
    private volatile String[][] dialogueScript = DIALOGUE_LINES;

    // ---- Death → reanimate state machine ----
    /**
     * Where the player is in the death→reanimate flow. {@code NONE} = normal play. On
     * death the red wash + narrator dialogue plays (DIALOGUE), then the heart minigame
     * (MINIGAME), then a short "welcome back" beat (RETURN), then a 2s window where the
     * survivor flickers and the zombies are frozen (RESUME) before control returns.
     */
    private enum DeathPhase { NONE, DIALOGUE, MINIGAME, RETURN, RESUME }
    private volatile DeathPhase deathPhase = DeathPhase.NONE;
    private int deathPhaseMillis = 0;         // loop-thread only (current phase clock)
    private int deathWashMillis = 0;          // loop-thread only (red wash fade-in)
    private volatile float heartFill = 0f;    // EDT click writes, loop drains (0..1 meter)
    private float deathLineElapsed = 0f;      // loop-thread only (auto-advance clock)
    /** Heart click-target, recomputed each paint so the loop-thread click can hit-test it. */
    private volatile java.awt.Rectangle heartClickRect = new java.awt.Rectangle();
    /** SKIP button shown during the intro dialogue cinematic; EDT-paint writes, click reads. */
    private volatile java.awt.Rectangle skipButtonRect = new java.awt.Rectangle();
    /** SKIP button for the death→reanimate narrator dialogue (DIALOGUE phase only). */
    private volatile java.awt.Rectangle deathSkipButtonRect = new java.awt.Rectangle();
    /** QUIT button on the death→reanimate screens (DIALOGUE + MINIGAME) → title screen. */
    private volatile java.awt.Rectangle deathQuitButtonRect = new java.awt.Rectangle();
    /** Wave-skip buttons (WAVE 1/2/3) shown only during an active wave; bottom-centre row. */
    private volatile java.awt.Rectangle waveSkip1Rect = new java.awt.Rectangle();
    private volatile java.awt.Rectangle waveSkip2Rect = new java.awt.Rectangle();
    private volatile java.awt.Rectangle waveSkip3Rect = new java.awt.Rectangle();
    // ---- Victory sequence (after the boss dies) ----
    /** True once the boss's last words finish and the black fade is running. */
    private boolean victoryFadeStarted = false;
    /** ms into the victory fade (0..VICTORY_FADE_MS). */
    private long victoryFadeMillis = 0;
    /** Clock for the victory screen (title-style; advances in GameState.VICTORY). */
    private volatile long victoryMillis = 0;
    private volatile java.awt.Rectangle victoryRestartRect = new java.awt.Rectangle();
    private volatile java.awt.Rectangle victoryQuitRect = new java.awt.Rectangle();
    /** Countdown (ms) for the post-intro "Press E to attack" hint toast. */
    private volatile long introHintMillis = 0;
    /** Countdown (ms) for the post-power-up "lock-on" hint toast. */
    private volatile long targetHintMillis = 0;
    /** Latch: the lock-on hint toast shows only on the FIRST accepted power-up of a run. */
    private boolean targetHintShown = false;
    /** Health restored to the survivor when they reanimate. */
    private static final int REVIVE_HEALTH = 60;
    /** Per-frame drain (fraction/sec) of the heart blood meter while the player idles. */
    private static final float HEART_DRAIN_PER_SEC = 0.22f;
    /** Blood added per heart click (fraction). */
    private static final float HEART_CLICK_GAIN = 0.09f;
    /** How long the reanimation hold must be sustained before success (ms). */
    private static final int HEART_SUCCESS_HOLD_MS = 450;
    private int heartHoldMillis = 0;          // loop-thread only (time meter has stayed full)
    private static final int RESUME_FREEZE_MS = 2000; // zombies frozen / flicker duration
    private static final int DEATH_LINE_HOLD_MS = 2400; // linger after a death line reveals
    /**
     * How long the on-death heart animation plays (with a ~1 s hold after it pops) before
     * the narrator dialogue begins. Covers the heart-pop frames + a beat so the dialogue
     * reads as following the breaking-heart animation.
     */
    private static final int DEATH_SETTLE_MS = 2200;
    /** Blood level (0..1) that, once reached, instantly completes the reanimate minigame. */
    private static final float HEART_SUCCESS_LEVEL = 0.92f;
    /**
     * How long the screen stays clear (red wash removed) after the heart is filled, before
     * the survivor flickers back and the narrator's "welcome back" line plays together.
     */
    private static final int RETURN_GAP_MS = 1000;

    private volatile boolean dialogueTriggered = false;
    private volatile boolean dialogueActive = false;
    private volatile int dialogueIndex = 0;
    private long panelUptimeMillis = 0;     // loop-thread only
    private int dialogueLineMillis = 0;     // loop-thread only (typewriter reveal)
    private long dialogueWaveMillis = 0;    // loop-thread only (wave phase)
    private static final int DIALOGUE_TRIGGER_MS = 2000;  // delay before the first prompt appears
    private static final int DIALOGUE_CELL = 3;       // screen px per pixel-font pixel
    private static final int DIALOGUE_CHAR_MS = 26;   // ms revealed per dialogue character
    private static final int DIALOGUE_WAVE_MS = 1100; // duration of the one-shot wave wobble

    /**
     * Intro-cinematic gating. The dialogue auto-plays (no clicking) starting
     * {@link #DIALOGUE_TRIGGER_MS} after load. A single zombie is released
     * {@link #INTRO_ZOMBIE_DELAY_MS} after the first prompt and the survivor portrait is
     * hidden for the duration of that beat. Gameplay begins IMMEDIATELY after the last
     * dialogue line ({@link #INTRO_GRACE_MS} is 0): control unlocks and the rest of the
     * respawn wave drops in while the camera eases back out to the wide play view. All
     * state is single-writer on the loop thread except {@code controlsEnabled}, which
     * the input layer also reads.
     */
    private volatile boolean controlsEnabled = false;
    private boolean introZombieSpawned = false;   // loop-thread only
    private boolean waveReleased = false;         // loop-thread only
    /** True once the Wave One finale has run (guards re-triggering it from the clock). */
    private boolean waveOneFinished = false;      // loop-thread only
    /**
     * True once the Wave Two finale has run (the 1:30 countdown expired, every witch and
     * zombie was wiped, and the narrator dialogue fired). Guards the wave clock from
     * re-triggering the wipe and stops {@link #respawnWitchesIfNeeded} from re-seeding
     * witches onto the field while the cutscene plays.
     */
    private boolean waveTwoFinished = false;      // loop-thread only
    /** True once the Wave Two witch has been released (so it spawns exactly once). */
    private boolean witchSpawned = false;         // loop-thread only
    /** Index into {@link #enemySpawns} of the left spawn point used by the witch. */
    private static final int WITCH_SPAWN_INDEX = 2; // {250,250}: leftmost point
    /**
     * Index into {@link #enemySpawns} of the RIGHT spawn point used for the second witch.
     * After the initial solo witch dies, {@link #WITCH_SPAWN_INDEX} and this point each
     * release one witch (a flanking pair); they keep respawning as a pair for the rest of
     * Wave Two.
     */
    private static final int WITCH_SPAWN_INDEX2 = 3; // {1650,260}: rightmost-ish point
    private int introGraceMillis = -1;            // loop-thread only (-1 = not started)
    private static final int INTRO_ZOMBIE_DELAY_MS = 2000; // after first prompt
    private static final int INTRO_GRACE_MS = 0;           // game starts right after the last line
    private static final int DIALOGUE_HOLD_MS = 2400;      // linger after a line is revealed
    private static final int DIALOGUE_FADE_IN_MS = 600;    // first-line fade-in (new conversation)
    private static final int DIALOGUE_FADE_OUT_MS = 700;   // last-line fade-out tail

    /**
     * Cinematic camera. The world transform is the fit-to-panel scale multiplied by
     * {@code camZoom} and re-centred on the focus point ({@code camX}, {@code camY}
     * in map px). During the intro the camera zooms in on the survivor, slides over
     * to the zombie the moment it spawns, returns to the survivor when they next
     * speak, and zooms back out to the normal fit view the instant play begins.
     * Targets are stepped toward exponentially each frame ({@link #CAM_EASE_RATE})
     * so every switch eases smoothly in and out instead of snapping. {@code
     * introFocus}: 0 = wide/neutral, 1 = follow the player, 2 = hold on the intro
     * zombie. Loop-thread writes, paint reads, hence {@code volatile}.
     */
    private static final double CAM_INTRO_ZOOM = 2.4;
    private static final double CAM_EASE_RATE = 4.0; // higher = snappier moves
    private volatile double camZoom = 1.0;
    private volatile double camX = 0.0;
    private volatile double camY = 0.0;
    private int introFocus = 0;                     // loop-thread only

    /**
     * Witch screech cinematic. While {@link #witchScreechActive} the camera overrides its
     * normal targeting to push in on the witch ({@link #witchRef}) for the duration of the
     * screech line, then eases back out to the wide play view; the witch is frozen
     * ({@link Enemy#setFrozen}) until that pull-out has settled. {@link #witchPhase}: 0 =
     * zoom in / hold during the screech, 1 = zoom back out. Loop-thread only except the
     * fields the camera paints from, which are volatile.
     */
    private static final double CAM_WITCH_ZOOM = 2.8;
    private static final double CAM_WITCH_SETTLE = 1.06; // zoom considered "back out" below this
    /** Tight push-in used by the Wave One finale when it focuses the survivor or the hare. */
    private static final double CAM_FINALE_ZOOM = 2.6;
    private volatile boolean witchScreechActive = false; // loop-thread writes, paint/camera reads
    private int witchPhase = 0;                     // loop-thread only
    private Enemy witchRef;                         // loop-thread only

    /**
     * Post-intro "Wave One" title card. It fires the instant gameplay begins (the same
     * beat the camera zooms back out): a big wavy "Wave One: The Apocalypse" banner
     * holds for {@link #WAVE_BANNER_MS} with a decaying screen shake on the world, then
     * cross-fades into a {@link #WAVE_COUNTDOWN_MS} countdown timer with a looping
     * hourglass (TimeAsset.png, 15 tiles of 42x42) to its left. The banner text waves
     * continuously; the countdown waves once and settles. Both are centred in the top
     * portion of the screen and fade out at the end. {@code waveOverlayMillis} is
     * loop-thread only; {@code shakeX/Y} are read by paint, hence {@code volatile}.
     */
    private static final int WAVE_BANNER_MS = 5000;     // banner hold
    private static final int WAVE_SHAKE_MS = 900;       // impact-shake burst as banner hits
    private static final int WAVE_COUNTDOWN_MS = 45000; // Wave One timer: 45 s after the banner
    /** Wave Two is a longer 1:30 countdown ("The Puppets"). */
    private static final int WAVE2_COUNTDOWN_MS = 90000;
    /**
     * Wave Three ("The Harebinger") overlay hold. There is no countdown timer for this wave
     * (it is replaced by the boss health bar), so the wave overlay only shows the banner plus
     * a short hold before fading out; the persistent bar is driven separately by
     * {@link #bossBarMillis}.
     */
    private static final int WAVE3_COUNTDOWN_MS = 600;
    private static final int WAVE_FADE_MS = 600;        // cross-fade / fade-out
    /**
     * The active wave's banner text + countdown length. {@link #waveNumber} tracks which
     * wave is currently on-screen (1 = The Apocalypse, 2 = The Puppets) so the director
     * knows what to trigger when a timer runs out. These fields let {@link
     * #paintWaveOverlay} / {@link #updateWaveOverlay} render ANY wave, not just Wave One.
     */
    private int waveNumber = 0;
    private String waveBannerText = "Wave One: The Apocalypse";
    private long waveCountdownMs = WAVE_COUNTDOWN_MS;
    private static final int WAVE_BANNER_CELL = 6;      // big banner text
    private static final int WAVE_COUNT_CELL = 4;       // smaller countdown text
    private static final int WAVE_SETTLE_MS = 1200;     // countdown one-shot wave settle
    private static final int HOURGLASS_MS = 90;         // per-frame time of the hourglass loop
    private static final int HOURGLASS_DRAW = 52;       // screen px size of the hourglass tile
    private volatile boolean waveOverlayActive = false;
    private long waveOverlayMillis = 0;                 // loop-thread only
    private volatile int shakeX = 0;
    private volatile int shakeY = 0;
    private final java.util.List<BufferedImage> hourglassFrames = new java.util.ArrayList<>();

    /**
     * Witch enemy sprite sheet ({@code WitchAsset.png}, a single-row strip laid out
     * identically to {@code zombie.png}: 40 tiles of 32x32). Because the layout matches,
     * the witch is just an {@link Enemy} built from this sheet, reusing all zombie AI and
     * combat. {@code null} (best-effort) if the file is missing, in which case no witch
     * spawns. Loaded in the constructor.
     */
    private SpriteSheet witchSheet;

    /**
     * Witch ranged-kit runtime state (all loop-thread only). {@code witchProjectiles} holds
     * the live straight projectiles; {@code summonFx} and {@code impactFx} hold the cosmetic
     * one-shot bursts; {@code extraEnemies} holds zombies the witch has summoned (kept out of
     * {@code enemySlots} so the horde director never respawns into them). The frame lists are
     * sliced once from the three sprite sheets in the constructor.
     */
    private final java.util.List<WitchProjectile> witchProjectiles = new java.util.ArrayList<>();
    private final java.util.List<SummonFx> summonFx = new java.util.ArrayList<>();
    private final java.util.List<ImpactFx> impactFx = new java.util.ArrayList<>();
    private final java.util.List<Enemy> extraEnemies = new java.util.ArrayList<>();

    private final java.util.List<BufferedImage> witchProjFrames = new java.util.ArrayList<>();
    private float witchProjAspect = 1f;
    private final java.util.List<BufferedImage> summonFrames = new java.util.ArrayList<>();
    private float summonAspect = 1f;
    private final java.util.List<BufferedImage> impactFrames = new java.util.ArrayList<>();
    private float impactAspect = 1f;

    /** Frame cadence (ms) for the three witch FX animations. */
    private static final int WITCH_PROJ_FRAME_MS = 70;
    private static final int SUMMON_FRAME_MS = 110;
    private static final int IMPACT_FRAME_MS = 70;
    /** Draw sizes (map px) and animation lengths (ms) for the FX. */
    private static final int WITCH_PROJ_DRAW = 64;
    private static final int SUMMON_DRAW = 240;
    private static final int IMPACT_DRAW = 150;
    /** Speed (map px/s) of the straight projectile. Fast enough to threaten, slow enough to dodge. */
    private static final float WITCH_PROJ_SPEED = 560f;
    /** Damage the witch projectile deals to the player: a quarter of their max health (25). */
    private static final int WITCH_PROJ_DAMAGE = Player.MAX_HEALTH / 4;
    /** Centre-to-centre distance at which a projectile is considered to have hit its target. */
    private static final float WITCH_PROJ_HIT_RADIUS = 46f;
    /** How many zombies the witch summons per cast. */
    private static final int WITCH_SUMMON_COUNT = 2;

    /**
     * Lightweight dialogue-driven cutscene state, shared by the Wave One→Two intermission
     * (the {@code ???} narrator) and the witch's spawn screech. When {@code true}, the
     * scripted runner {@link #updateScriptedDialogue} owns the on-screen dialogue and the
     * normal intro {@link #updateDialogue} defers to it (and the wave spawn director pauses
     * so the field stays clear while a line plays). Single-writer on the loop thread.
     */
    private volatile boolean scriptedDialogue = false;
    private Runnable scriptedDialogueOnComplete;        // loop-thread only
    private String[][] scriptedScript;                  // loop-thread only (current cutscene)

    /**
     * Title-screen state machine. The game boots into {@link GameState#TITLE}: an 8-bit
     * wavy "NationZ: Retribution Protocol" logo with blood drips, a fog-shrouded Narrator
     * bunny that walks in from the left and idles near centre, and a Play button (with
     * Update Log + Credits side-by-side beneath it) that fade in after the logo reveals.
     * {@link GameState#TRANSITION} black-fades out of the title and hands off to the
     * in-game intro cinematic (camera zoom + auto dialogue). UPDATE_LOG / CREDITS are
     * simple sub-views reached from the title. All title clocks are single-writer on the
     * loop thread; the button rects are derived from the panel size on the EDT so paint
     * and click handling agree.
     */
    enum GameState { TITLE, UPDATE_LOG, CREDITS, TRANSITION, PLAYING, VICTORY }
    private volatile GameState state = GameState.TITLE;

    /** Narrator bunny sprite frames: row 2 of the sheet = idle loop, row 3 = walk loop. */
    private final java.util.List<BufferedImage> bunnyIdleFrames = new java.util.ArrayList<>();
    private final java.util.List<BufferedImage> bunnyWalkFrames = new java.util.ArrayList<>();

    /** Clock for the whole title screen; advances every frame in TITLE. Written on the
     *  loop thread, read by paint + the click handler on the EDT, hence volatile. */
    private volatile long titleMillis = 0;
    /** Clock for the fade-to-black transition into gameplay (loop-writes, paint-reads). */
    private volatile long transitionMillis = 0;

    // ---- Title pacing constants (ms) ----
    private static final int BUNNY_FADE_IN_MS = 2200;  // narrator fades in (slow)
    private static final int BUNNY_WALK_MS = 5200;     // slow, menacing walk to centre
    private static final int TITLE_REVEAL_MS = 2600;   // logo typed/wave reveal window (slow)
    private static final int BTN_PLAY_AT_MS = 3800;    // Play fades in as the bunny nears centre
    private static final int BTN_SIDE_AT_MS = 4400;    // Update+Credits fade in after Play
    private static final int BTN_FADE_MS = 500;        // per-button fade duration
    /**
     * A title clock value far enough past every fade-in step (logo, bunny, and all three
     * buttons) that the title paints fully settled. Used when returning from Credits /
     * Update Log so the intro animation is not replayed.
     */
    private static final long TITLE_SETTLED_MS = 8000L;
    private static final int BUNNY_FRAME_MS = 160;     // per-frame of the idle loop
    private static final int WALK_FRAME_MS = 80;       // per-frame of the walk loop (fast legs)
    private static final int TRANSITION_MS = 1400;     // title→world vertical slide

    public GamePanel(String mapPath, Player player) {
        this(mapPath, new Dimension(1100, 920), player, null);
    }

    public GamePanel(String mapPath, Player player, Enemy enemy) {
        this(mapPath, new Dimension(1100, 920), player, enemy);
    }

    public GamePanel(String mapPath, Dimension displaySize, Player player) {
        this(mapPath, displaySize, player, null);
    }

    public GamePanel(String mapPath, Dimension displaySize, Player player, Enemy enemy) {
        this.mapImage = loadMap(mapPath);
        this.player = player;
        // Camera starts framed on the whole map (zoom 1, centred).
        if (mapImage != null) {
            camX = mapImage.getWidth() / 2.0;
            camY = mapImage.getHeight() / 2.0;
        }
        // Legacy single-enemy path: wrap it in a one-slot array. The multi-spawn
        // setup is wired through setRespawnEnemy(...) which overwrites these.
        if (enemy != null) {
            this.enemySlots = new Enemy[] { enemy };
            this.respawnTimers = new int[] { -1 };
        }
        setPreferredSize(displaySize);
        setBackground(java.awt.Color.BLACK);

        // Input: the panel must be focusable, and arrow keys must not be swallowed
        // by Swing's focus-traversal.
        setFocusable(true);
        addKeyListener(input);
        setFocusTraversalKeysEnabled(false);
        // Player control stays locked until the intro cinematic finishes.
        input.setLocked(true);
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                // On the title screen (and its sub-views) clicks drive the menu; in-game
                // clicks drive the SKIP control and the heart-reanimate minigame.
                if (state != GameState.PLAYING && state != GameState.TRANSITION) {
                    handleTitleClick(e.getX(), e.getY());
                } else if (state == GameState.PLAYING) {
                    handlePlayingClick(e.getX(), e.getY());
                }
            }
        });

        // TEMP: track the mouse so we can show exact map-image coordinates on hover.
        addMouseMotionListener(new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                mousePanelX = e.getX();
                mousePanelY = e.getY();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                mousePanelX = e.getX();
                mousePanelY = e.getY();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                mousePanelX = -1;
                mousePanelY = -1;
            }
        });

        // TEMP: toggle the coordinate readout with the H key.
        addKeyListener(new java.awt.event.KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_H) {
                    showCoords = !showCoords;
                }
            }
        });

        loadHeartFrames();
        loadHealthBar();
        loadCoinFrames();
        loadDialoguePortrait();
        loadHourglassFrames();
        loadHealthSparkleFrames();
        loadCommunicationFrames();
        loadRespawnFrames();
        loadBunnyFrames();
        loadWitchSheet();
        loadWitchFx();
        loadBossTeleportFx();
        loadBossAttackFx();
        loadPowerUpFx();
        player.loadParryFrames(Main.SPRITE_DIR + "/ParryAsset.png", 8, 2);
    }

    /**
     * Best-effort load of the witch sprite sheet ({@code WitchAsset.png}, 32x32 tiles in a
     * single row laid out exactly like {@code zombie.png}). If missing, {@link #witchSheet}
     * stays null and no witch spawns.
     */
    private void loadWitchSheet() {
        try {
            witchSheet = SpriteSheet.load(Main.SPRITE_DIR + "/WitchAsset.png", 32, 32);
        } catch (RuntimeException e) {
            System.err.println("Witch sheet not loaded: " + e.getMessage());
        }
    }

    /**
     * Slices the three witch ranged-kit sprite sheets into frame lists (best-effort, via
     * {@link #sliceGrid}): the projectile strip (WitchProjectileAsset.png, 544x32 = 8x1),
     * the summon burst (SummonZombiesAsset.png, 509x184 = 3x2), and the impact burst
     * (WitchProjectileImpactAsset.png, 528x128 = 8x2). Missing files simply leave the
     * relevant list empty, in which case that effect is skipped (the gameplay still runs).
     */
    private void loadWitchFx() {
        float[] a = new float[1];
        sliceGrid(Main.SPRITE_DIR + "/WitchProjectileAsset.png", 8, 1,
                witchProjFrames, a, "Witch projectile");
        if (a[0] > 0f) {
            witchProjAspect = a[0];
        }
        a[0] = 0f;
        sliceGrid(Main.SPRITE_DIR + "/SummonZombiesAsset.png", 3, 2,
                summonFrames, a, "Summon zombies");
        if (a[0] > 0f) {
            summonAspect = a[0];
        }
        a[0] = 0f;
        sliceGrid(Main.SPRITE_DIR + "/WitchProjectileImpactAsset.png", 8, 2,
                impactFrames, a, "Witch projectile impact");
        if (a[0] > 0f) {
            impactAspect = a[0];
        }
    }

    /**
     * Loads the two power-up sheets (best-effort; missing files simply leave the relevant
     * lists empty so the feature silently no-ops):
     * <ul>
     *   <li>{@code PowerUpAsset.png} (320x80 = 4x2 grid of 80x80 tiles). Row 0 holds the
     *       four idle/land frames (1-4) and row 1 the four collect frames (5-8).</li>
     *   <li>{@code PowerUpAnimationAsset.png} (448x144 = 8x2 grid of 56x72 tiles), the
     *       centered reveal animation played while the world is frozen.</li>
     * </ul>
     */
    private void loadPowerUpFx() {
        try {
            BufferedImage sheet = ImageIO.read(new File(Main.SPRITE_DIR + "/PowerUpAsset.png"));
            if (sheet != null) {
                int tw = sheet.getWidth() / 4;
                int th = sheet.getHeight() / 2;
                if (tw > 0 && th > 0) {
                    for (int c = 0; c < 4; c++) {
                        powerUpIdle.add(cropTile(sheet, c, 0, tw, th));
                        powerUpCollect.add(cropTile(sheet, c, 1, tw, th));
                    }
                }
            }
        } catch (IOException e) {
            System.err.println("PowerUpAsset sheet not loaded: " + e.getMessage());
        }
        float[] a = new float[1];
        sliceGrid(Main.SPRITE_DIR + "/PowerUpAnimationAsset.png", 8, 2,
                powerUpReveal, a, "PowerUp reveal");
        if (a[0] > 0f) {
            powerUpRevealAspect = a[0];
        }
        // BuffAsset.png (320x96 = 8x2 grid of 40x48 tiles) is the looping buff gif shown
        // beside the survivor's head for the duration of the accepted power-up timer.
        float[] b = new float[1];
        sliceGrid(Main.SPRITE_DIR + "/BuffAsset.png", 8, 2, buffFrames, b, "Buff");
        if (b[0] > 0f) {
            buffAspect = b[0];
        }
        // TargetAsset.png (384x96 = 4x1 grid of 96x96 tiles) is the reticle that locks onto an
        // enemy when a power-up is accepted and re-locks + glides when the player clicks a new
        // enemy. Its 4 frames (1-4) play on lock and on each travel.
        float[] t = new float[1];
        sliceGrid(Main.SPRITE_DIR + "/TargetAsset.png", 4, 1, targetFrames, t, "Target");
        if (t[0] > 0f) {
            targetAspect = t[0];
        }
        loadWeaponFx();
    }

    /**
     * Loads the shot (attack) + impact art for each accepted weapon into its {@link WeaponDef}.
     * The attack PNG is a single-row strip (the tracer/rocket that flies at the target, drawn
     * rotated toward it); the impact PNG is an 8x2 burst played where the shot lands.
     *
     * <ul>
     *   <li>Sniper — SniperAttackAsset (4x1) / SniperImpactAsset (8x2): 0.75s/shot, 75 dmg,
     *       fast pinpoint round (no instakill — the boss needs many shots).</li>
     *   <li>Submachine — SubmachineAttackAsset (7x1) / SubmachineImpactAsset (8x2): sprays,
     *       2 hp per bullet.</li>
     *   <li>Missile — MissileAttackAsset (6x1) / MissileAttackImpactAsset (8x2): 0.5s/shot,
     *       20 hp + splash to every enemy in the blast radius.</li>
     * </ul>
     */
    private void loadWeaponFx() {
        sniperDef.fireMs = 750; // 0.75s between shots
        sniperDef.damage = 75; // 20 shots to the 1500 hp boss; still strong on mobs
        sniperDef.projSpeed = 1150f;
        sniperDef.projDraw = 96;
        sniperDef.projFrameMs = 60;
        sniperDef.forwardAnchored = true; // long tracer: keep it in front of the muzzle
        sniperDef.impactDraw = 110;
        sniperDef.impactFrameMs = 55;
        sliceGrid(Main.SPRITE_DIR + "/SniperAttackAsset.png", 4, 1,
                sniperDef.projFrames, new float[] { 0f }, "Sniper shot");
        sniperDef.projAspect = aspectOf(sniperDef.projFrames);
        sliceGrid(Main.SPRITE_DIR + "/SniperImpactAsset.png", 8, 2,
                sniperDef.impactFrames, new float[] { 0f }, "Sniper impact");
        sniperDef.impactAspect = aspectOf(sniperDef.impactFrames);

        smgDef.fireMs = 90; // spray
        smgDef.damage = 2;
        smgDef.projSpeed = 950f;
        smgDef.projDraw = 40;
        smgDef.projFrameMs = 30;
        smgDef.impactDraw = 54;
        smgDef.impactFrameMs = 40;
        sliceGrid(Main.SPRITE_DIR + "/SubmachineAttackAsset.png", 7, 1,
                smgDef.projFrames, new float[] { 0f }, "Submachine shot");
        smgDef.projAspect = aspectOf(smgDef.projFrames);
        sliceGrid(Main.SPRITE_DIR + "/SubmachineImpactAsset.png", 8, 2,
                smgDef.impactFrames, new float[] { 0f }, "Submachine impact");
        smgDef.impactAspect = aspectOf(smgDef.impactFrames);

        missileDef.fireMs = 500; // 0.5s between shots
        missileDef.damage = 20;
        missileDef.splash = true;
        missileDef.splashRadius = 180f;
        missileDef.projSpeed = 620f;
        missileDef.projDraw = 80;
        missileDef.projFrameMs = 55;
        missileDef.impactDraw = 170;
        missileDef.impactFrameMs = 55;
        sliceGrid(Main.SPRITE_DIR + "/MissileAttackAsset.png", 6, 1,
                missileDef.projFrames, new float[] { 0f }, "Missile shot");
        missileDef.projAspect = aspectOf(missileDef.projFrames);
        sliceGrid(Main.SPRITE_DIR + "/MissileAttackImpactAsset.png", 8, 2,
                missileDef.impactFrames, new float[] { 0f }, "Missile impact");
        missileDef.impactAspect = aspectOf(missileDef.impactFrames);
    }

    /** Aspect ratio (w/h) of one frame in a sliced strip, or 1 when empty. */
    private static float aspectOf(java.util.List<BufferedImage> frames) {
        if (frames.isEmpty()) {
            return 1f;
        }
        BufferedImage f = frames.get(0);
        return f.getHeight() > 0 ? f.getWidth() / (float) f.getHeight() : 1f;
    }

    /**
     * Maps a wielding buff column to its {@link WeaponDef} (12 sniper, 9 submachine,
     * 13 missile). Returns null for the unarmed column.
     */
    private WeaponDef weaponForColumn(int col) {
        if (col == 12) {
            return sniperDef;
        }
        if (col == 9) {
            return smgDef;
        }
        if (col == 13) {
            return missileDef;
        }
        return null;
    }

    /**
     * Called every world tick while control is live: if E is held/pressed and the wielding
     * weapon's cooldown has elapsed, fire a shot at the current reticle target. There is no
     * reload — only the per-weapon {@code fireMs} cooldown gates the rate.
     */
    private void updateWeaponFiring(long deltaMillis) {
        weaponFireClock += (int) deltaMillis;
        if (currentWeapon == null || currentWeapon.projFrames.isEmpty()) {
            return;
        }
        if (!input.isAttackDown()) {
            return;
        }
        if (weaponFireClock < currentWeapon.fireMs) {
            return;
        }
        weaponFireClock = 0;
        fireWeapon();
    }

    /** Fires one shot of the wielding weapon toward the reticle's current target. */
    private void fireWeapon() {
        WeaponDef def = currentWeapon;
        if (def == null || player == null) {
            return;
        }
        float px = player.getX();
        float py = player.getY();
        // Aim at the reticle's live target when present (boss or enemy); otherwise fire
        // along the survivor's facing so a stray E (with no marked target) still shoots
        // sensibly ahead of them.
        float tx;
        float ty;
        if (targetBossLocked && bossActive && !bossDefeated) {
            tx = (float) bossX;
            ty = (float) bossY - bossBodyCenterOffset();
        } else if (targetRef != null) {
            tx = targetRef.getX();
            ty = targetRef.getY();
        } else {
            tx = px + facingDX() * 400f;
            ty = py + facingDY() * 400f;
        }
        float dx = tx - px;
        float dy = ty - py;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-3f) {
            dx = 1f;
            dy = 0f;
            len = 1f;
        }
        float vx = (dx / len) * def.projSpeed;
        float vy = (dy / len) * def.projSpeed;
        WeaponShot shot = new WeaponShot(px, py, vx, vy, targetRef);
        shot.def = def;
        weaponShots.add(shot);
    }

    /**
     * Advances every live shot toward its (moving) target and resolves hits: on contact with
     * the target — or when the shot overruns it — it deals damage (splash for missiles), plays
     * the impact burst, and is removed. Shots that leave the arena are discarded.
     */
    private void updateWeaponShots(long deltaMillis) {
        if (weaponShots.isEmpty()) {
            return;
        }
        float dt = deltaMillis / 1000f;
        java.util.Iterator<WeaponShot> it = weaponShots.iterator();
        while (it.hasNext()) {
            WeaponShot s = it.next();
            WeaponDef def = s.def;
            s.clock += (int) deltaMillis;
            if (!def.projFrames.isEmpty()) {
                s.frame = (s.clock / def.projFrameMs) % def.projFrames.size();
            }
            // Home on a still-live target so fast/long shots connect (re-aim each tick).
            Enemy tgt = s.target;
            if (tgt != null && !tgt.isDead() && !tgt.gone()) {
                float dx = tgt.getX() - s.x;
                float dy = tgt.getY() - s.y;
                float dl = (float) Math.sqrt(dx * dx + dy * dy);
                if (dl > 1e-3f) {
                    s.vx = (dx / dl) * def.projSpeed;
                    s.vy = (dy / dl) * def.projSpeed;
                }
            }
            s.x += s.vx * dt;
            s.y += s.vy * dt;

            // The boss (not an Enemy) is hit-tested directly by proximity to its body centre.
            if (bossActive && !bossDefeated
                    && dist(s.x, s.y, (float) bossX, (float) bossY - bossBodyCenterOffset()) <= 110f) {
                damageBoss(def.damage, s.x, s.y);
                weaponImpacts.add(new WeaponFx(def, s.x, s.y));
                it.remove();
                continue;
            }

            // Hit test: contact with the intended target, or any enemy within a small radius.
            Enemy hit = def.splash ? null : enemyAlongShot(s);
            if (hit == null && tgt != null && !tgt.isDead() && !tgt.gone()
                    && dist(s.x, s.y, tgt.getX(), tgt.getY()) <= tgt.getBodyRadius() + 10f) {
                hit = tgt;
            }

            if (def.splash) {
                // Missile detonates when it reaches its (live) target; if the target died or
                // vanished mid-flight, it travels a short fuse then detonates where it is.
                boolean targetLive = tgt != null && !tgt.isDead() && !tgt.gone();
                boolean arrived = targetLive
                        ? dist(s.x, s.y, tgt.getX(), tgt.getY()) <= tgt.getBodyRadius() + 14f
                        : s.clock >= 600;
                if (arrived) {
                    explodeMissile(def, s.x, s.y);
                    it.remove();
                    continue;
                }
            } else if (hit != null) {
                hitEnemyShot(def, hit, s.x, s.y);
                it.remove();
                continue;
            }

            // Cull shots that flew far outside the arena.
            if (mapImage != null) {
                int m = 120;
                if (s.x < -m || s.y < -m || s.x > mapImage.getWidth() + m
                        || s.y > mapImage.getHeight() + m) {
                    it.remove();
                }
            }
        }
    }

    /** First live enemy whose body contains the shot point (for sniper/smg direct hits). */
    private Enemy enemyAlongShot(WeaponShot s) {
        for (Enemy e : enemySlots) {
            if (e != null && !e.isDead() && !e.gone()
                    && dist(s.x, s.y, e.getX(), e.getY()) <= e.getBodyRadius() + 6f) {
                return e;
            }
        }
        for (Enemy e : extraEnemies) {
            if (e != null && !e.isDead() && !e.gone()
                    && dist(s.x, s.y, e.getX(), e.getY()) <= e.getBodyRadius() + 6f) {
                return e;
            }
        }
        return null;
    }

    /** Applies a non-splash shot's damage + impact burst on a single enemy. */
    private void hitEnemyShot(WeaponDef def, Enemy e, float ix, float iy) {
        e.applyDamage(def.damage, ix, iy);
        weaponImpacts.add(new WeaponFx(def, ix, iy));
    }

    /**
     * Missile detonation: one big impact burst at the point plus {@link WeaponDef#damage} to
     * every enemy within {@link WeaponDef#splashRadius} (closest to the blast take the full
     * 20; farther ones are linearly falloff, min 1) so it "impacts all mobs in the vicinity".
     */
    private void explodeMissile(WeaponDef def, float ex, float ey) {
        weaponImpacts.add(new WeaponFx(def, ex, ey));
        java.util.List<Enemy> pool = new java.util.ArrayList<>();
        for (Enemy e : enemySlots) {
            if (e != null && !e.isDead() && !e.gone()) {
                pool.add(e);
            }
        }
        for (Enemy e : extraEnemies) {
            if (e != null && !e.isDead() && !e.gone()) {
                pool.add(e);
            }
        }
        for (Enemy e : pool) {
            float d = dist(ex, ey, e.getX(), e.getY());
            if (d <= def.splashRadius) {
                float falloff = 1f - (d / (def.splashRadius + 1f)) * 0.6f; // 1.0 near, 0.4 edge
                int dmg = Math.max(1, Math.round(def.damage * falloff));
                e.applyDamage(dmg, ex, ey);
            }
        }
        // Missile splash also chunks the boss if it detonates near its body.
        if (bossActive && !bossDefeated
                && dist(ex, ey, (float) bossX, (float) bossY - bossBodyCenterOffset())
                        <= def.splashRadius + 60f) {
            damageBoss(def.damage, ex, ey);
        }
    }

    /** Vertical offset (map px) from the boss's feet to its body centre (the hit point). */
    private int bossBodyCenterOffset() {
        return HARE_TARGET_MAP_H / 2;
    }

    /**
     * Applies damage to the boss: decrements its 1500 hp pool, flashes it red, and triggers
     * the death fade (then field clear) at zero. Loop-thread only.
     */
    private void damageBoss(int amount, float sx, float sy) {
        if (!bossActive || bossDefeated || amount <= 0) {
            return;
        }
        bossHealth -= amount;
        bossHitFlashMs = BOSS_HIT_FLASH_MS;
        if (bossHealth <= 0) {
            bossHealth = 0;
            bossDefeated = true;
            bossDeathClockMs = 0;
            beginBossDefeatSequence();
        }
        bossHealthRatio = Math.max(0f, bossHealth / (float) BOSS_MAX_HEALTH);
    }

    /**
     * The boss is dead: lock control, wipe the field (done on the defeat clock), zoom
     * the camera in on it, and play its last words. When the dialogue finishes the
     * screen fades to black like the power-up screen, then hands off to the victory
     * screen (coins stat + restart/quit).
     */
    private void beginBossDefeatSequence() {
        input.setLocked(true);
        controlsEnabled = false;
        // Camera zoom on the boss (the finale focus == 2 path).
        finaleActive = true;
        finaleFocus = 2;
        finaleFocusX = bossX;
        finaleFocusY = bossY;
        startScriptedDialogue(BOSS_DEFEAT_LINES, () -> {
            finaleActive = false;
            finaleFocus = 0;
            victoryFadeStarted = true;
            victoryFadeMillis = 0;
        });
    }

    /** Every other mob on the field dies the moment the boss falls. */
    private void wipeFieldOnBossDeath() {
        for (int i = 0; i < enemySlots.length; i++) {
            if (enemySlots[i] != null) {
                enemySlots[i].kill();
                enemySlots[i] = null;
                respawnTimers[i] = -2;
            }
        }
        for (int i = extraEnemies.size() - 1; i >= 0; i--) {
            extraEnemies.get(i).kill();
            extraEnemies.remove(i);
        }
        witchRef = null;
        witchSpawned = false;
        witchScreechActive = false;
        witchProjectiles.clear();
        summonFx.clear();
        impactFx.clear();
    }

    /** Advances the one-shot impact bursts and drops finished ones. */
    private void updateWeaponFx(long deltaMillis) {
        tickWeaponFxList(weaponImpacts, deltaMillis);
    }

    private void tickWeaponFxList(java.util.List<WeaponFx> list, long deltaMillis) {
        java.util.Iterator<WeaponFx> it = list.iterator();
        while (it.hasNext()) {
            WeaponFx f = it.next();
            f.clock += (int) deltaMillis;
            int dur = Math.max(1, f.def.impactFrames.size()) * f.def.impactFrameMs;
            if (f.clock >= dur) {
                it.remove();
            }
        }
    }

    /** Draws every live shot, rotated to its velocity so it reads as flying at the target. */
    private void drawWeaponShots(Graphics2D g2d) {
        if (weaponShots.isEmpty()) {
            return;
        }
        Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        for (WeaponShot s : weaponShots) {
            WeaponDef def = s.def;
            if (def.projFrames.isEmpty()) {
                continue;
            }
            BufferedImage img = def.projFrames.get(
                    Math.min(s.frame, def.projFrames.size() - 1));
            double drawH = def.projDraw * scale;
            double drawW = drawH * (def.projAspect > 0f ? def.projAspect : 1f);
            double px = offsetX + s.x * scale;
            double py = offsetY + s.y * scale;
            double ang = Math.atan2(s.vy, s.vx);
            java.awt.geom.AffineTransform old = g2d.getTransform();
            g2d.translate(px, py);
            g2d.rotate(ang);
            // Long tracers (sniper) are tail-anchored at the muzzle and run forward; short shots
            // stay centred on the projectile point.
            int drawX = def.forwardAnchored ? 0 : (int) Math.round(-drawW / 2);
            g2d.drawImage(img, drawX, (int) Math.round(-drawH / 2),
                    (int) Math.round(drawW), (int) Math.round(drawH), null);
            g2d.setTransform(old);
        }
        if (prev != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
        }
    }

    /** Draws the one-shot weapon impact bursts (world-space, centred on their points). */
    private void drawWeaponImpacts(Graphics2D g2d) {
        if (weaponImpacts.isEmpty()) {
            return;
        }
        Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        for (WeaponFx f : weaponImpacts) {
            WeaponDef def = f.def;
            if (def.impactFrames.isEmpty()) {
                continue;
            }
            int fi = f.clock / def.impactFrameMs;
            if (fi >= def.impactFrames.size()) {
                fi = def.impactFrames.size() - 1;
            }
            BufferedImage img = def.impactFrames.get(fi);
            int drawH = Math.max(1, (int) Math.round(def.impactDraw * scale));
            int drawW = Math.max(1,
                    (int) Math.round(drawH * (def.impactAspect > 0f ? def.impactAspect : 1f)));
            int sx = offsetX + (int) Math.round(f.x * scale) - drawW / 2;
            int sy = offsetY + (int) Math.round(f.y * scale) - drawH / 2;
            g2d.drawImage(img, sx, sy, drawW, drawH, null);
        }
        if (prev != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
        }
    }

    /** Clears all transient weapon state (shots, bursts, cooldown) — used on buff end/reset. */
    private void clearWeaponState() {
        currentWeapon = null;
        weaponFireClock = 0;
        weaponShots.clear();
        weaponMuzzles.clear();
        weaponImpacts.clear();
    }

    /** Unit x of the survivor's current facing (for a no-target fallback shot direction). */
    private float facingDX() {
        if (player == null) {
            return 1f;
        }
        switch (player.getFacing()) {
            case LEFT: return -1f;
            case RIGHT: return 1f;
            case UP: case DOWN: default: return 0f;
        }
    }

    /** Unit y of the survivor's current facing (screen y grows downward). */
    private float facingDY() {
        if (player == null) {
            return 1f;
        }
        switch (player.getFacing()) {
            case UP: return -1f;
            case DOWN: return 1f;
            case LEFT: case RIGHT: default: return 0f;
        }
    }

    /**
     * Loads the Narrator bunny from NarratorAsset.png. The sheet is 180x256 laid out as a
     * 4x4 grid of 45x64 cells (the rabbit art is ~38x57 inside each cell, sitting on the
     * transparent gutter). Row 0 is the 4-frame idle loop (the bunny bobs in place); row 2
     * is the 4-frame walk loop (it leans/steps to the right). Each cell is cropped WHOLE
     * (full 45x64) so nothing of the rabbit is ever cut off. Best-effort: if the file is
     * missing the title still shows, just without the bunny.
     */
    private void loadBunnyFrames() {
        try {
            BufferedImage sheet = ImageIO.read(new File(Main.SPRITE_DIR + "/NarratorAsset.png"));
            if (sheet == null) {
                return;
            }
            int tileW = 45;
            int tileH = 64;
            int cols = Math.min(4, sheet.getWidth() / tileW);
            // Four animations down the sheet; row 2 is the idle loop and row 3 is the walk
            // cycle. Each row's 4 columns are the 4 frames of that animation.
            for (int c = 0; c < cols; c++) {
                bunnyIdleFrames.add(cropTile(sheet, c, 2, tileW, tileH));
                bunnyWalkFrames.add(cropTile(sheet, c, 3, tileW, tileH));
            }
        } catch (IOException e) {
            System.err.println("Narrator bunny sheet not loaded: " + e.getMessage());
        }
    }

    /** Copies one tileWidth x tileHeight tile at (col,row) into a fresh ARGB image. */
    private static BufferedImage cropTile(BufferedImage sheet, int col, int row,
                                          int tileW, int tileH) {
        BufferedImage tile = new BufferedImage(tileW, tileH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = tile.createGraphics();
        g.drawImage(sheet, 0, 0, tileW, tileH,
                col * tileW, row * tileH, col * tileW + tileW, row * tileH + tileH, null);
        g.dispose();
        return tile;
    }

    /**
     * Loads the parry health-reward animation (assets/sprites/HealthAsset.png, an 8x2
     * grid = 16 tiles of 46x48) that rides the survivor after a successful parry.
     * Best-effort: if the file is missing the heal still applies, just without the sprite.
     */
    private void loadHealthSparkleFrames() {
        float[] aspect = new float[1];
        sliceGrid(Main.SPRITE_DIR + "/HealthAsset.png", 8, 2, healthSparkleFrames, aspect,
                "Health sparkle sheet");
        if (aspect[0] > 0f) {
            healthSparkleAspect = aspect[0];
        }
    }

    /**
     * Loads the speech-bubble animation (CommunicationAsset.png, 8x3 grid = 24 tiles of
     * 36x36) shown above the survivor's head while they talk. Best-effort.
     */
    private void loadCommunicationFrames() {
        sliceGrid(Main.SPRITE_DIR + "/CommunicationAsset.png", 8, 3, communicationFrames,
                new float[1], "Communication sheet");
    }

    /**
     * Loads the reanimation burst (RespawnAsset.png, 8x2 grid = 16 tiles of 48x64) played
     * once when the survivor comes back to life. Best-effort.
     */
    private void loadRespawnFrames() {
        float[] aspect = new float[1];
        sliceGrid(Main.SPRITE_DIR + "/RespawnAsset.png", 8, 2, respawnFrames, aspect,
                "Respawn sheet");
        if (aspect[0] > 0f) {
            respawnAspect = aspect[0];
        }
    }

    /**
     * Reads a PNG sprite sheet sliced into a uniform {@code cols}x{@code rows} grid and
     * appends the tiles (row-major: left-to-right, then top-to-bottom) to {@code out}.
     * Writes the tile width/height ratio to {@code aspectOut[0]}. Best-effort: on any
     * error {@code out} is left untouched so callers can fall back to no sprite.
     */
    private void sliceGrid(String path, int cols, int rows,
            java.util.List<BufferedImage> out, float[] aspectOut, String label) {
        try {
            BufferedImage sheet = ImageIO.read(new File(path));
            if (sheet == null) {
                return;
            }
            int tw = sheet.getWidth() / cols;
            int th = sheet.getHeight() / rows;
            if (tw <= 0 || th <= 0) {
                return;
            }
            if (aspectOut != null && aspectOut.length > 0) {
                aspectOut[0] = tw / (float) th;
            }
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    out.add(cropTile(sheet, c, r, tw, th));
                }
            }
        } catch (IOException e) {
            System.err.println(label + " not loaded: " + e.getMessage());
        }
    }

    /**
     * Loads the looping hourglass animation from TimeAsset.png (630x42 = 15 tiles of
     * 42x42 in a single row). Best-effort: if the file is missing the countdown still
     * shows, just without the hourglass beside it.
     */
    private void loadHourglassFrames() {
        try {
            BufferedImage strip = ImageIO.read(new File(Main.SPRITE_DIR + "/TimeAsset.png"));
            if (strip == null) {
                return;
            }
            int tile = strip.getHeight(); // square 42x42 tiles
            int frames = strip.getWidth() / tile;
            for (int i = 0; i < frames; i++) {
                BufferedImage f = new BufferedImage(tile, tile, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = f.createGraphics();
                g.drawImage(strip, 0, 0, tile, tile,
                        i * tile, 0, (i + 1) * tile, tile, null);
                g.dispose();
                hourglassFrames.add(f);
            }
        } catch (IOException e) {
            System.err.println("Hourglass strip not loaded: " + e.getMessage());
        }
    }

    /**
     * Loads the coin sprite sheet (assets/sprites/CoinAsset.png, 176x16 = 11 tiles of
     * 16x16 in a single row). The first 7 tiles are the spinning-pickup loop and the
     * last 4 are the sparkle burst played when the coin is collected. Best-effort: if
     * the file is missing, no coins are drawn.
     */
    private void loadCoinFrames() {
        try {
            BufferedImage sheet = ImageIO.read(new File(Main.SPRITE_DIR + "/CoinAsset.png"));
            if (sheet == null) {
                return;
            }
            int tile = sheet.getHeight(); // square 16x16 tiles
            int frames = sheet.getWidth() / tile; // 11
            for (int i = 0; i < frames; i++) {
                BufferedImage f = new BufferedImage(tile, tile, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = f.createGraphics();
                g.drawImage(sheet, 0, 0, tile, tile,
                        i * tile, 0, (i + 1) * tile, tile, null);
                g.dispose();
                if (i <= 6) {
                    coinSpin.add(f);
                } else {
                    coinSparkle.add(f);
                }
            }
        } catch (IOException e) {
            System.err.println("Coin sheet not loaded: " + e.getMessage());
        }
    }

    /**
     * Loads the plain health-bar assets (empty track, red fill, frame) from the sprites
     * directory. Best-effort: if any file is missing the bar simply isn't drawn.
     */
    private void loadHealthBar() {
        try {
            barUnder = ImageIO.read(new File(Main.SPRITE_DIR + "/bar_plain_under.png"));
            barFill = ImageIO.read(new File(Main.SPRITE_DIR + "/fill_plain_health.png"));
            barOver = ImageIO.read(new File(Main.SPRITE_DIR + "/bar_plain_over.png"));
        } catch (IOException e) {
            System.err.println("Health bar assets not loaded: " + e.getMessage());
        }
    }

    /**
     * Loads the 8-frame heart-pop strip (assets/sprites/heart_pop_strip8.png, 768x96 =
     * 8 tiles of 96x96) used for the on-death "life lost" animation. Best-effort: if the
     * file is missing the death screen still shows the red overlay, just without hearts.
     */
    private void loadHeartFrames() {
        try {
            BufferedImage strip = ImageIO.read(new File(Main.SPRITE_DIR + "/heart_pop_strip8.png"));
            if (strip == null) {
                return;
            }
            int frameW = strip.getWidth() / 8;
            for (int i = 0; i < 8; i++) {
                BufferedImage tile = new BufferedImage(frameW, strip.getHeight(), BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = tile.createGraphics();
                g.drawImage(strip, 0, 0, frameW, strip.getHeight(),
                        i * frameW, 0, (i + 1) * frameW, strip.getHeight(), null);
                g.dispose();
                heartFrames.add(tile);
            }
        } catch (IOException e) {
            System.err.println("Heart pop strip not loaded: " + e.getMessage());
        }
    }

    /**
     * Advances the screen-overlay timers: triggers the red edge-flash pulse when the
     * player was just hit, decays it, and starts/advances the on-death overlay once the
     * death-flicker finishes (so the red screen + heart pop appear AFTER the corpse blinks).
     */
    private void tickOverlays(long deltaMillis) {
        if (player.consumeHitFlash()) {
            hitFlashMillis = HIT_FLASH_DURATION;
        }
        if (hitFlashMillis > 0) {
            hitFlashMillis -= (int) deltaMillis;
            if (hitFlashMillis < 0) {
                hitFlashMillis = 0;
            }
        }
        if (player.isDead() && deathPhase == DeathPhase.NONE) {
            if (player.getDeathFlickerMillis() <= 0) {
                // Collapse flicker finished: count a short settle, then start the
                // narrator reanimate sequence.
                deathOverlayMillis = deathOverlayMillis == 0 ? 1 : deathOverlayMillis + (int) deltaMillis;
                if (deathOverlayMillis >= DEATH_SETTLE_MS) {
                    beginDeathSequence();
                }
            }
        } else if (deathPhase != DeathPhase.NONE) {
            updateDeathSequence(deltaMillis);
        }
        if (scriptedDialogue) {
            // A narrator/witch cutscene owns the dialogue box; the intro runner defers to it.
            updateScriptedDialogue(deltaMillis);
        } else {
            updateDialogue(deltaMillis);
        }
        updateCamera(deltaMillis);
        updateWaveOverlay(deltaMillis);
        updateOverlaysFx(deltaMillis);
    }

    /**
     * Eases the cinematic camera toward its current target every frame. Exponential
     * approach (frame-rate independent) gives a smooth accelerate-out / settle-in move
     * for both zoom level and focus point, so camera switches read as animated pans
     * rather than hard cuts.
     */
    private void updateCamera(long deltaMillis) {
        double targetZoom = 1.0;
        double targetX = mapImage != null ? mapImage.getWidth() / 2.0 : 0.0;
        double targetY = mapImage != null ? mapImage.getHeight() / 2.0 : 0.0;
        if (introFocus == 1 && player != null) {
            targetZoom = CAM_INTRO_ZOOM;
            targetX = player.getX();
            targetY = player.getY();
        } else if (introFocus == 2) {
            targetZoom = CAM_INTRO_ZOOM;
            // Hold on the intro zombie's spawn point (falls back to the map centre
            // if the multi-spawn wiring hasn't armed any points).
            if (enemySpawns.length > 0) {
                targetX = enemySpawns[0][0];
                targetY = enemySpawns[0][1];
            }
        }
        // The witch screech takes precedence over the intro targeting: push in (and hold)
        // on the witch for the duration of the screech line, then ease back out to the
        // wide play view. The witch itself is frozen until the pull-out has settled.
        if (witchScreechActive && witchRef != null) {
            if (witchPhase == 0) {
                targetZoom = CAM_WITCH_ZOOM;
                targetX = witchRef.getX();
                targetY = witchRef.getY();
            }
            // witchPhase == 1: leave the wide targets in place so the camera eases out.
        }
        // The Wave One finale cutscene owns the camera while active: push in on the survivor
        // (finaleFocus == 1) or the freshly-dropped Harebinger (finaleFocus == 2) using the
        // focus point captured by the beat that set it; 0 = stay wide. This takes precedence
        // over the (non-overlapping) witch screech targeting.
        if (finaleActive && finaleFocus != 0) {
            targetZoom = CAM_FINALE_ZOOM;
            targetX = finaleFocusX;
            targetY = finaleFocusY;
        }
        // Wave Three boss: return to the wide play view (the finale's push-in has ended) while
        // gently tracking the teleporting Harebinger, so the camera glides to each new perch
        // instead of hard cutting. Only used when no finale beat is currently owning the camera.
        if (bossActive && !finaleActive) {
            targetZoom = 1.0;
            targetX = bossX;
            targetY = bossY;
        }
        double k = 1.0 - Math.exp(-CAM_EASE_RATE * (deltaMillis / 1000.0));
        camZoom += (targetZoom - camZoom) * k;
        camX += (targetX - camX) * k;
        camY += (targetY - camY) * k;
        // End the cinematic once the pull-out has (nearly) reached the wide view; the
        // witch unfreezes here, i.e. after the zoom-out is visually complete. NOTE: we
        // deliberately KEEP witchRef pointing at the live witch after the screech ends —
        // the parry-reflect homing in updateWitchProjectiles relies on it to send a
        // deflected bolt back at the witch. witchRef is only cleared when the witch is
        // removed (clearFieldKeepWitch / quitToTitle) or it dies.
        if (witchScreechActive && witchPhase == 1 && camZoom <= CAM_WITCH_SETTLE) {
            witchScreechActive = false;
            if (witchRef != null) {
                witchRef.setFrozen(false);
            }
        }
        // Advance the on-field Harebinger's idle animation + spawn-sequence clocks while it
        // is on screen. The spawn clock drives the teleport burst, fade-in and shrink.
        if (hareSpawned) {
            hareAnimMillis += deltaMillis;
            hareSpawnMillis += (long) deltaMillis;
            // Boss anim: walk frames only while stepping, idle frames while holding.
            if (bossMovingNow) {
                bossWalkAnimMs += deltaMillis;
            } else {
                bossIdleAnimMs += deltaMillis;
            }
        }
        // Count down the arrival hold; when the BossTeleport + fade-in + shrink finishes, run
        // the parked beat (the Harebinger then speaks its line and the finale hands to Wave 3).
        if (hareArriveHoldMillis > 0) {
            hareArriveHoldMillis -= (long) deltaMillis;
            if (hareArriveHoldMillis <= 0 && hareArriveNext != null) {
                Runnable next = hareArriveNext;
                hareArriveNext = null;
                hareArriveHoldMillis = 0;
                next.run();
            }
        }
    }

    /**
     * Draws the finale Harebinger in world space at its spawn point (tracks the camera) and
     * plays its one-shot arrival sequence, driven by {@link #hareSpawnMillis}:
     * <ol>
     *   <li>A {@link #HARE_TELEPORT_MS} BossTeleport burst (the hare stays hidden — the portal
     *       is "opening").</li>
     *   <li>Then over {@link #HARE_SPAWN_MS} the hare FADES IN while SHRINKING from its dramatic
     *       intro height ({@link #HARE_MAP_H}) down to survivor scale
     *       ({@link #HARE_TARGET_MAP_H}), settling there for the rest of Wave Three.</li>
     * </ol>
     * The burst is drawn after the hare so the light wraps its feet.
     */
    private void paintFinaleHare(Graphics2D g2d) {
        if (bunnyIdleFrames.isEmpty() && bunnyWalkFrames.isEmpty()) {
            return;
        }
        // The boss stands at (and teleports around) its world position; the finale seeds
        // bossX/bossY to the spawn point so the value is always valid here.
        Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);

        // Phase timing. During the teleport burst the hare is invisible (alpha 0); it then
        // fades in while shrinking to survivor scale.
        float appear = Math.max(0f, (hareSpawnMillis - HARE_TELEPORT_MS) / (float) HARE_SPAWN_MS);
        appear = Math.min(1f, appear);
        float alpha = appear;
        // While the boss is mid-teleport during Wave Three it is hidden and only the
        // BossTeleport burst (drawn by drawBossTeleportBurst) is shown at its gliding spot.
        if (bossTeleportMillis >= 0) {
            alpha = 0f;
        }
        // On defeat the boss fades out over BOSS_DEATH_FADE_MS before being cleared.
        if (bossDefeated) {
            alpha *= Math.max(0f, 1f - (float) bossDeathClockMs / (float) BOSS_DEATH_FADE_MS);
        }
        // easeOut for the shrink so it snaps in tall then settles.
        float eased = 1f - (1f - appear) * (1f - appear);
        double mapH = HARE_MAP_H + (HARE_TARGET_MAP_H - HARE_MAP_H) * eased;
        int drawH = Math.max(1, (int) Math.round(mapH * scale));

        // The boss uses the row-3 walk frames (4 images) so its legs animate while it
        // kites around the arena; the walk art faces RIGHT, so it is mirrored when the
        // survivor is on the boss's LEFT (hareFacingRight == false).
        // Walk frames (row 3) only while the boss is stepping; idle frames (row 2)
        // while it holds. Each animation has its own clock so neither jumps on switch.
        boolean walking = bossMovingNow && !bunnyWalkFrames.isEmpty();
        java.util.List<BufferedImage> bossFrames;
        long animMs;
        int frameMs;
        if (walking) {
            bossFrames = bunnyWalkFrames;
            animMs = bossWalkAnimMs;
            frameMs = BOSS_WALK_FRAME_MS;
        } else {
            bossFrames = bunnyIdleFrames.isEmpty() ? bunnyWalkFrames : bunnyIdleFrames;
            animMs = bossIdleAnimMs;
            frameMs = BUNNY_FRAME_MS;
        }
        int fi = (int) ((animMs / frameMs) % bossFrames.size());
        BufferedImage frame = bossFrames.get(Math.min(fi, bossFrames.size() - 1));
        // Flash red while a hit is registering.
        if (bossHitFlashMs > 0) {
            frame = bossHitTint(frame);
        }
        int drawW = Math.max(1, Math.round(drawH * (frame.getWidth() / (float) frame.getHeight())));
        int cx = offsetX + (int) Math.round(bossX * scale);
        int groundY = offsetY + (int) Math.round(bossY * scale);
        int sx = cx - drawW / 2;
        int sy = groundY - drawH;
        if (alpha > 0.001f) {
            if (!hareFacingRight) {
                java.awt.geom.AffineTransform old = g2d.getTransform();
                g2d.translate(sx + drawW, sy);
                g2d.scale(-1.0, 1.0);
                g2d.setComposite(java.awt.AlphaComposite.getInstance(
                        java.awt.AlphaComposite.SRC_OVER, alpha));
                g2d.drawImage(frame, 0, 0, drawW, drawH, null);
                g2d.setTransform(old);
                g2d.setComposite(java.awt.AlphaComposite.SrcOver);
            } else {
                java.awt.Composite oldc = g2d.getComposite();
                g2d.setComposite(java.awt.AlphaComposite.getInstance(
                        java.awt.AlphaComposite.SRC_OVER, alpha));
                g2d.drawImage(frame, sx, sy, drawW, drawH, null);
                g2d.setComposite(oldc);
            }
        }

        // BossTeleport burst: play once across the whole arrival window, anchored at the feet.
        if (!bossTeleportFrames.isEmpty() && hareSpawnMillis < (HARE_TELEPORT_MS + HARE_SPAWN_MS)) {
            long t = Math.min(hareSpawnMillis, HARE_TELEPORT_MS + HARE_SPAWN_MS - 1);
            int frameIdx = (int) ((t / BOSS_TELEPORT_FRAME_MS) % bossTeleportFrames.size());
            BufferedImage bf = bossTeleportFrames.get(Math.min(frameIdx, bossTeleportFrames.size() - 1));
            int bh = (int) Math.round((HARE_TARGET_MAP_H * 1.15) * scale);
            int bw = Math.max(1, (int) Math.round(bh * (bossTeleportAspect > 0f ? bossTeleportAspect : 1f)));
            int bx = cx - bw / 2;
            int by = groundY - bh;
            g2d.drawImage(bf, bx, by, bw, bh, null);
        }
        if (prev != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
        }
    }

    /**
     * Red hit-flash tint of a bunny frame (same colour-matrix approach as the zombies'
     * hurt state): boosts red, suppresses the other channels. Cached per-frame so the
     * 150 ms flash doesn't re-filter every paint.
     */
    private final java.util.IdentityHashMap<BufferedImage, BufferedImage> bossHitTintCache =
            new java.util.IdentityHashMap<>();
    private BufferedImage bossHitTint(BufferedImage src) {
        BufferedImage cached = bossHitTintCache.get(src);
        if (cached != null) {
            return cached;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = src.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                if (a == 0) {
                    out.setRGB(x, y, 0);
                    continue;
                }
                int r = (argb >>> 16) & 0xFF;
                int gr = (argb >>> 8) & 0xFF;
                int b = argb & 0xFF;
                // Brighten the red channel and crush green/blue (like the zombie hurt tint).
                int lum = (r + gr + b) / 3;
                int nr = Math.min(255, 170 + lum / 2);
                int ng = lum / 4;
                int nb = lum / 4;
                out.setRGB(x, y, (a << 24) | (nr << 16) | (ng << 8) | nb);
            }
        }
        bossHitTintCache.put(src, out);
        return out;
    }

    /** On-field height (map px) of the finale Harebinger sprite at its dramatic intro size. */
    private static final int HARE_MAP_H = 260;
    /**
     * The hare's settled on-field height (map px) — "survivor scale". The scientist sprite
     * is a 48px cell drawn at {@code RENDER_SCALE} (≈212 map px), so after the spawn the
     * Harebinger shrinks down to roughly the survivor's size rather than towering over them.
     */
    private static final int HARE_TARGET_MAP_H = 212;
    /** One-shot BossTeleport burst length and per-frame timing (map px independent). */
    private static final int HARE_TELEPORT_MS = 780;
    private static final int BOSS_TELEPORT_FRAME_MS = 52;
    /** Fade-in + shrink duration after the teleport burst. */
    private static final int HARE_SPAWN_MS = 900;
    /** Milliseconds since the Harebinger began its spawn sequence (teleport → fade → shrink). */
    private long hareSpawnMillis = 0;
    /**
     * Count-down (ms) before the Harebinger speaks its arrival line, so the BossTeleport burst
     * + fade-in + shrink finish before the camera holds on it to talk. While > 0 the finale is
     * parked on {@link #hareArriveNext}, which runs when it reaches 0. Loop-thread only.
     */
    private long hareArriveHoldMillis = 0;
    private Runnable hareArriveNext = null;

    /**
     * Wave Three boss health bar. Instead of a countdown timer, the Harebinger wave shows a
     * long, top-centred health bar that FADES IN once the "Wave Three" banner has cleared,
     * with "The Harebinger" printed underneath it. {@link #bossBarActive} stays true for the
     * whole wave; {@link #bossBarMillis} is the fade-in clock (the reveal begins after
     * {@link #WAVE_BANNER_MS}) and {@link #bossHealthRatio} is the fill fraction (1.0 while the
     * Harebinger is un-damaged). All loop-thread only; drawn in {@link #paintBossHealthBar}.
     */
    private boolean bossBarActive = false;
    private long bossBarMillis = 0;
    private float bossHealthRatio = 1f;
    /** Fade-in duration of the boss bar (ms) and the delay before it starts (the banner). */
    private static final int BOSS_BAR_FADE_MS = 900;
    /** Horizontal insets + height of the stretched boss bar. */
    private static final int BOSS_BAR_SIDE_MARGIN = 60;
    private static final int BOSS_BAR_TOP = 78;
    private static final int BOSS_BAR_MAX_W = 820;
    private static final int BOSS_BAR_CELL = 3; // title pixel-text cell size

    /**
     * Draws the Wave Three boss health bar: a wide, centred bar near the top of the screen
     * that fades in (and a touch downward) after the wave banner, with "THE HAREBINGER"
     * centred beneath it. Mirrors the player HUD bar's three-layer compositing (track /
     * red fill clipped to {@link #bossHealthRatio} / frame), stretched to length.
     */
    private void paintBossHealthBar(Graphics2D g2d, int panelW) {
        if (!bossBarActive || barUnder == null || barFill == null || barOver == null) {
            return;
        }
        // The reveal waits until the "Wave Three" banner has fully faded out (banner hold
        // + its fade), so the bar never overlaps the wave text. Then eases in over
        // BOSS_BAR_FADE_MS.
        float a = Math.max(0f,
                (bossBarMillis - (WAVE_BANNER_MS + WAVE_FADE_MS)) / (float) BOSS_BAR_FADE_MS);
        a = Math.min(1f, a);
        if (a <= 0.001f) {
            return;
        }
        // Slide down slightly as it fades in for a little polish.
        int slide = Math.round((1f - a) * 14);
        // Stretched length: as wide as the panel allows within the margins, capped.
        int trackW = Math.min(BOSS_BAR_MAX_W, panelW - 2 * BOSS_BAR_SIDE_MARGIN);
        int trackH = Math.round(barUnder.getHeight()
                * ((float) trackW / (float) barUnder.getWidth()) * 0.5f);
        if (trackH < 12) {
            trackH = 12;
        }
        int barX = (panelW - trackW) / 2;
        int barY = BOSS_BAR_TOP + slide;

        final float insetRatioX = (barUnder.getWidth() - barFill.getWidth())
                / (2f * barUnder.getWidth());
        final float insetRatioY = (barUnder.getHeight() - barFill.getHeight())
                / (2f * barUnder.getHeight());
        final int inset = Math.round(trackW * insetRatioX);
        final int insetY = Math.round(trackH * insetRatioY);
        final int fillFullW = trackW - 2 * inset;
        final int fillH = trackH - 2 * insetY;

        Object prevInterp = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        java.awt.Composite oldc = g2d.getComposite();
        g2d.setComposite(java.awt.AlphaComposite.getInstance(
                java.awt.AlphaComposite.SRC_OVER, a));

        // Empty track (solid black).
        java.awt.Color prevBg = g2d.getColor();
        g2d.setColor(java.awt.Color.BLACK);
        g2d.fillRect(barX, barY, trackW, trackH);
        g2d.setColor(prevBg);

        // Red fill clipped to the boss health ratio.
        float ratio = Math.max(0f, Math.min(1f, bossHealthRatio));
        int fillW = Math.round(fillFullW * ratio);
        if (fillW > 0) {
            java.awt.Shape oldClip = g2d.getClip();
            g2d.clip(new java.awt.Rectangle(barX + inset, barY + insetY, fillW, fillH));
            g2d.drawImage(barFill, barX + inset, barY + insetY, fillFullW, fillH, null);
            g2d.setClip(oldClip);
        }

        // Frame on top.
        g2d.drawImage(barOver, barX, barY, trackW, trackH, null);

        // "THE HAREBINGER" centred beneath the bar.
        int cell = BOSS_BAR_CELL;
        int charAdv = 6 * cell;
        String title = "THE HAREBINGER";
        int titleW = title.length() * charAdv - cell;
        java.awt.Color titleCol = new java.awt.Color(220, 60, 60, (int) (255 * a));
        drawPixelText(g2d, title, barX + (trackW - titleW) / 2, barY + trackH + 8,
                cell, titleCol, 0, false, 0, 0);

        g2d.setComposite(oldc);
        if (prevInterp != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prevInterp);
        }
    }
    /** True once the hare is on the field, to face it toward the survivor; set per beat. */
    private boolean hareFacingRight = false;
    /** Frames of the BossTeleport burst (BossTeleportAsset.png, 5x3 grid of 64x64). */
    private final java.util.List<BufferedImage> bossTeleportFrames = new java.util.ArrayList<>();
    private float bossTeleportAspect = 1f;
    private void loadBossTeleportFx() {
        float[] a = new float[1];
        sliceGrid(Main.SPRITE_DIR + "/BossTeleportAsset.png", 5, 3,
                bossTeleportFrames, a, "Boss teleport");
        if (a[0] > 0f) {
            bossTeleportAspect = a[0];
        }
    }

    /**
     * Loads the Wave Three boss attack FX strips:
     * <ul>
     *   <li>AttackIndicatorBoss.png (4x1) — the claw telegraph marker.</li>
     *   <li>BossAttack.png (6x1) — the claw swing arm strip (drawn rotated from the boss).</li>
     *   <li>BossAttackImpact.png (8x1) — the impact burst when the claw connects.</li>
     *   <li>MeteorTarget.png (8x1) — the meteor target marker.</li>
     *   <li>MeteorAttack.png (8x4 = 32 frames) — the falling meteor.</li>
     *   <li>PowerUpIntroAsset.png (8x2 = 16 frames) — the power-up spawn intro burst.</li>
     * </ul>
     */
    private void loadBossAttackFx() {
        float[] a = new float[1];
        sliceGrid(Main.SPRITE_DIR + "/AttackIndicatorBoss.png", 4, 1,
                bossClawIndicatorFrames, a, "Boss claw indicator");
        if (a[0] > 0f) {
            bossClawIndicatorAspect = a[0];
        }
        a = new float[1];
        sliceGrid(Main.SPRITE_DIR + "/BossAttack.png", 6, 1,
                bossClawFrames, a, "Boss claw swing");
        if (a[0] > 0f) {
            bossClawAspect = a[0];
        }
        a = new float[1];
        sliceGrid(Main.SPRITE_DIR + "/BossAttackImpact.png", 8, 1,
                bossClawImpactFrames, a, "Boss claw impact");
        if (a[0] > 0f) {
            bossClawImpactAspect = a[0];
        }
        a = new float[1];
        sliceGrid(Main.SPRITE_DIR + "/MeteorTarget.png", 8, 1,
                bossMeteorTargetFrames, a, "Boss meteor target");
        if (a[0] > 0f) {
            bossMeteorTargetAspect = a[0];
        }
        a = new float[1];
        sliceGrid(Main.SPRITE_DIR + "/MeteorAttack.png", 8, 4,
                bossMeteorFrames, a, "Boss meteor fall");
        if (a[0] > 0f) {
            bossMeteorAspect = a[0];
        }
        a = new float[1];
        sliceGrid(Main.SPRITE_DIR + "/PowerUpIntroAsset.png", 8, 2,
                powerUpIntroFrames, a, "PowerUp intro");
        if (a[0] > 0f) {
            powerUpIntroAspect = a[0];
        }
    }

    /** Boss claw telegraph frames (AttackIndicatorBoss.png, 4x1). */
    private final java.util.List<BufferedImage> bossClawIndicatorFrames = new java.util.ArrayList<>();
    private float bossClawIndicatorAspect = 1f;
    /** Boss claw swing arm frames (BossAttack.png, 6x1), drawn rotated from the boss. */
    private final java.util.List<BufferedImage> bossClawFrames = new java.util.ArrayList<>();
    private float bossClawAspect = 2.125f;
    /** Boss claw impact burst frames (BossAttackImpact.png, 8x1). */
    private final java.util.List<BufferedImage> bossClawImpactFrames = new java.util.ArrayList<>();
    private float bossClawImpactAspect = 0.53f;
    /** Meteor target marker frames (MeteorTarget.png, 8x1). */
    private final java.util.List<BufferedImage> bossMeteorTargetFrames = new java.util.ArrayList<>();
    private float bossMeteorTargetAspect = 0.5f;
    /** Meteor fall frames (MeteorAttack.png, 8x4). */
    private final java.util.List<BufferedImage> bossMeteorFrames = new java.util.ArrayList<>();
    private float bossMeteorAspect = 1f;

    /**
     * Advances the Wave One title-card clock and drives the world screen-shake. The
     * shake is strongest the instant the camera pulls out (start of the banner) and
     * decays over the {@link #WAVE_BANNER_MS} hold using two incommensurate sines so it
     * reads as a violent but deterministic rattle rather than a uniform wobble. Once the
     * banner hands off to the countdown the shake is fully settled (zero).
     */
    private void updateWaveOverlay(long deltaMillis) {
        if (!waveOverlayActive) {
            return;
        }
        // Freeze the countdown the instant the survivor dies (and throughout the
        // death→reanimate flow) or while a scripted cutscene plays (the witch screech,
        // so its title card holds for the line); it resumes once those clear.
        if (player != null && (player.isDead() || deathPhase != DeathPhase.NONE)) {
            return;
        }
        if (scriptedDialogue) {
            return;
        }
        waveOverlayMillis += deltaMillis;
        long total = WAVE_BANNER_MS + waveCountdownMs + WAVE_FADE_MS;
        if (waveOverlayMillis >= total) {
            waveOverlayActive = false;
            shakeX = 0;
            shakeY = 0;
            // Wave One's timer running out: kill every zombie on the field (the overlay has
            // just faded), then the ??? narrator speaks the intermission lines and Wave Two
            // ("The Puppets") fires.
            if (waveNumber == 1 && deathPhase == DeathPhase.NONE) {
                startWaveOneFinale();
            }
            // Wave Two's 1:30 timer running out: wipe every witch and zombie off the field,
            // then the ??? narrator speaks. Guarded by waveTwoFinished so it fires once.
            if (waveNumber == 2 && deathPhase == DeathPhase.NONE) {
                startWaveTwoFinale();
            }
            return;
        }
        // Impact shake: a hard jolt the instant the banner slams in, decaying over
        // WAVE_SHAKE_MS so it reads as "the text hitting the screen" rather than a
        // constant wobble for the whole hold.
        if (waveOverlayMillis < WAVE_SHAKE_MS) {
            float prog = waveOverlayMillis / (float) WAVE_SHAKE_MS;  // 0 -> 1
            double amp = 26.0 * (1.0 - prog);                        // sharp decaying burst
            double t = waveOverlayMillis;
            shakeX = (int) Math.round(Math.sin(t * 0.55) * amp + Math.sin(t * 0.31) * amp * 0.5);
            shakeY = (int) Math.round(Math.sin(t * 0.7 + 1.3) * amp * 0.7);
        } else {
            shakeX = 0;
            shakeY = 0;
        }
    }

    private BufferedImage loadMap(String path) {
        try {
            File file = new File(path);
            if (!file.exists()) {
                System.err.println("Map file not found: " + file.getAbsolutePath());
                return null;
            }
            BufferedImage src = ImageIO.read(file);
            BufferedImage out = blackenBackground(src);
            // Burn out the baked-in text in the top-left of the safehouse art. The
            // requested map-pixel box (x -53..569, y 2..133) is clamped to the image
            // and painted pure black so it matches the panel background.
            blackenRegion(out, 0, 2, 569, 133);
            return out;
        } catch (IOException e) {
            System.err.println("Failed to load map: " + path + " (" + e.getMessage() + ")");
            return null;
        }
    }

    /**
     * Replaces the safehouse image's dark "light black" room background with pure
     * black so the scene blends seamlessly into the panel's black edges. The
     * background is the overwhelmingly dominant flat colour (approx #1b1e27), so
     * any pixel close to it is knocked out to black while furniture/character
     * detail (lighter or more saturated pixels) is preserved.
     */
    private static BufferedImage blackenBackground(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        // Dominant background colour measured from the asset: #1b1e27.
        final int bgR = 0x1b, bgG = 0x1e, bgB = 0x27;
        // Squared-distance tolerance for "is background".
        final int tol = 30 * 30;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = src.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                int dr = r - bgR, dg = g - bgG, db = b - bgB;
                if (dr * dr + dg * dg + db * db <= tol) {
                    out.setRGB(x, y, (a << 24)); // pure black, keep alpha
                } else {
                    out.setRGB(x, y, argb);
                }
            }
        }
        return out;
    }

    /**
     * Paints an opaque pure-black rectangle over the given image between two opposite
     * corners (inclusive), clamped to the image bounds. Used to erase baked-in text
     * from the safehouse art that {@link #blackenBackground} can't remove because the
     * glyphs are a distinct colour rather than the room's background tone.
     */
    private static void blackenRegion(BufferedImage img, int x0, int y0, int x1, int y1) {
        int w = img.getWidth();
        int h = img.getHeight();
        int left = Math.max(0, Math.min(x0, x1));
        int right = Math.min(w - 1, Math.max(x0, x1));
        int top = Math.max(0, Math.min(y0, y1));
        int bottom = Math.min(h - 1, Math.max(y0, y1));
        for (int y = top; y <= bottom; y++) {
            for (int x = left; x <= right; x++) {
                img.setRGB(x, y, 0xFF000000); // opaque black
            }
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

            // Title screen and its sub-views run their own clock; the world stays
            // frozen until the fade-to-black handoff finishes and state becomes PLAYING.
            if (state == GameState.TITLE || state == GameState.UPDATE_LOG
                    || state == GameState.CREDITS) {
                titleMillis += deltaMillis;
            } else if (state == GameState.TRANSITION) {
                transitionMillis += deltaMillis;
                if (transitionMillis >= TRANSITION_MS) {
                    startIntroCinematic();
                }
            } else if (state == GameState.VICTORY) {
                victoryMillis += deltaMillis;
            } else if (state == GameState.PLAYING && victoryFadeStarted) {
                // Boss is dead + last words done: fade the world to black, then the
                // victory screen takes over (title-style).
                victoryFadeMillis += deltaMillis;
                if (victoryFadeMillis >= VICTORY_FADE_MS) {
                    state = GameState.VICTORY;
                    victoryMillis = 0;
                }
            }

            if (state == GameState.PLAYING && mapImage != null && player != null) {
                // Hint toasts count down in play time (frozen during overlays).
                if (introHintMillis > 0) {
                    introHintMillis = Math.max(0, introHintMillis - deltaMillis);
                }
                if (targetHintMillis > 0) {
                    targetHintMillis = Math.max(0, targetHintMillis - deltaMillis);
                }
                // The player always ticks (so the idle animation breathes); control is
                // gated inside KeyInput, which reports neutral while the intro locks it.
                player.update(deltaMillis, input, mapImage.getWidth(), mapImage.getHeight());
                // Zombies, coins and combat only run once the player has taken control,
                // and stay frozen for the whole death→reanimate sequence (including the
                // 2s resume window where the survivor flickers but the world is paused).
                if (controlsEnabled && deathPhase == DeathPhase.NONE
                        && powerUpStage == PowerUpStage.NONE
                        && !player.isDead()) {
                    // Update every live zombie. A zombie that has fully vanished drops its
                    // coin, frees its slot, and re-arms that slot's respawn timer. Each clear
                    // counts toward Wave One escalation (more simultaneous zombies over time).
                    for (int i = 0; i < enemySlots.length; i++) {
                        Enemy e = enemySlots[i];
                        if (e == null) {
                            continue;
                        }
                        e.update(deltaMillis, player, mapImage.getWidth(), mapImage.getHeight());
                        if (e.isGone()) {
                            coins.add(new CoinPickup(e.getX(), e.getY()));
                            maybeDropPowerUp(e.getX(), e.getY());
                            enemySlots[i] = null;
                            respawnTimers[i] = -2; // slot is free; the director may refill it
                            waveKills++;
                            // Wave One: every kill immediately drops a fresh zombie back in
                            // at the now-empty point, so the pressure never lets up. This is
                            // gated on waveNumber == 1 AND !waveOneFinished: once the finale
                            // has fired, waveNumber is still 1 during the intermission, and
                            // without the waveOneFinished guard each finale-killed zombie
                            // would instantly respawn (two fresh zombies right before the
                            // witch). The witch's own summons live in extraEnemies, so they
                            // are unaffected by this gate.
                            if (waveNumber == 1 && !waveOneFinished && enemySheet != null) {
                                enemySlots[i] = new Enemy(enemySheet,
                                        enemySpawns[i][0], enemySpawns[i][1]);
                                respawnTimers[i] = -1;
                            }
                        }
                    }
                    // Wave Two escalation: once the last witch on the field has fully
                    // vanished, release a fresh witch at EACH witch spawn point (a flanking
                    // pair), and keep doing so every time both of the previous pair die.
                    respawnWitchesIfNeeded();
                    resolveMelee();
                    resolveBlock();
                    updateWitch(deltaMillis);
                    // Wave Three boss combat: teleport/taunt + attack cadence and its projectiles.
                    updateBossCombat(deltaMillis);
                    // Accepted-weapon firing: E shoots the wielded weapon at the marked target.
                    updateWeaponFiring(deltaMillis);
                    updateWeaponShots(deltaMillis);
                    updateWeaponFx(deltaMillis);
                    updateCoins(deltaMillis);
                    updateWaveSpawns(deltaMillis);
                    updateHealthSparkle(deltaMillis);
                    // Wave Three: a power-up intro bursts in on a 12 s cadence.
                    tickPowerUpIntroSpawner(deltaMillis);
                }
                // The power-up weapon-choice flow runs on its OWN clock: it drives the
                // collect fly-to-player, the centered reveal, and the Accept/Deny prompt,
                // and freezes the rest of the world (the block above is gated off) while
                // powerUpStage != NONE.
                updatePowerUps(deltaMillis);
                tickOverlays(deltaMillis);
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

    /**
     * Advances every live coin through its lifecycle: an 8-bit intro fall with a
     * damped bounce, a looping spin that homes onto the player once they're within
     * {@link #COIN_MAGNET_RANGE}, and finally the sparkle burst played when collected.
     */
    private void updateCoins(long deltaMillis) {
        if (coins.isEmpty()) {
            return;
        }
        float dt = deltaMillis / 1000f;
        float px = player != null ? player.getX() : 0f;
        float py = player != null ? player.getY() : 0f;
        java.util.Iterator<CoinPickup> it = coins.iterator();
        while (it.hasNext()) {
            CoinPickup c = it.next();
            c.animClock += (int) deltaMillis;

            if (c.state == CoinPickup.SPARKLE) {
                if (coinSparkle.isEmpty()) {
                    it.remove();
                    continue;
                }
                while (c.animClock >= COIN_SPARKLE_MS) {
                    c.animClock -= COIN_SPARKLE_MS;
                    c.frame++;
                }
                if (c.frame >= coinSparkle.size()) {
                    it.remove(); // sparkle finished: coin is collected and gone
                }
                continue;
            }

            // Spin loop drives frames 0..6 for both the drop and the magnet states.
            if (!coinSpin.isEmpty()) {
                while (c.animClock >= COIN_SPIN_MS) {
                    c.animClock -= COIN_SPIN_MS;
                    c.frame = (c.frame + 1) % coinSpin.size();
                }
            }

            if (c.state == CoinPickup.DROPPING) {
                c.vy += CoinPickup.GRAVITY * dt;
                c.y += c.vy * dt;
                if (c.y >= c.restY) {
                    c.y = c.restY;
                    if (c.vy > CoinPickup.BOUNCE_MIN) {
                        c.vy = -c.vy * CoinPickup.RESTITUTION;
                    } else {
                        c.vy = 0f;
                        c.landed = true;
                    }
                }
                if (c.landed && dist(c.x, c.y, px, py) <= COIN_MAGNET_RANGE) {
                    c.state = CoinPickup.MAGNET;
                }
            } else { // MAGNET: home directly onto the player (no stored momentum,
                     // so it can never orbit) and collect on arrival.
                float dx = px - c.x;
                float dy = py - c.y;
                float d = dist(c.x, c.y, px, py);
                if (d <= COIN_COLLECT_RANGE) {
                    c.state = CoinPickup.SPARKLE;
                    c.frame = 0;
                    c.animClock = 0;
                    coinsCollected++; // count the pickup for the HUD
                } else if (d > 1e-3f) {
                    // Speed ramps up the closer it gets, but the travel direction is
                    // always re-pointed straight at the player each frame.
                    float speed = COIN_MAGNET_ACCEL
                            * (0.6f + 0.4f * (d / COIN_MAGNET_RANGE));
                    c.x += (dx / d) * speed * dt;
                    c.y += (dy / d) * speed * dt;
                }
            }
        }
    }

    /**
     * Called whenever any enemy (slot zombie or witch-summoned extra) fully vanishes in
     * Wave Two. The first such kill of the wave always drops a power-up; later kills drop
     * one at {@link #POWERUP_DROP_PERMILLE} odds. Skipped while a power-up flow is already
     * running so drops never stack.
     */
    private void maybeDropPowerUp(float x, float y) {
        if (waveNumber != 2 || powerUpIdle.isEmpty() || powerUpStage != PowerUpStage.NONE) {
            return;
        }
        boolean guaranteed = !powerUpFirstDropDone;
        if (guaranteed || waveRandom.nextInt(1000) < POWERUP_DROP_PERMILLE) {
            powerUps.add(new PowerUpPickup(x, y));
            powerUpFirstDropDone = true;
        }
    }

    /**
     * Wave Three spawner: every {@link #POWERUP_INTRO_INTERVAL_MS} a power-up intro burst
     * ({@code PowerUpIntroAsset}) plays at a random in-arena spot kept away from the boss and
     * the survivor; once the burst finishes the landed pickup becomes a normal collectible.
     * Stops spawning while enough power-ups are already on the ground.
     */
    private void tickPowerUpIntroSpawner(long deltaMillis) {
        if (!bossActive || powerUpStage != PowerUpStage.NONE || powerUpIntroFrames.isEmpty()) {
            return;
        }
        powerUpIntroClockMs += deltaMillis;
        if (powerUpIntroClockMs < POWERUP_INTRO_INTERVAL_MS) {
            return;
        }
        powerUpIntroClockMs = 0;
        int live = 0;
        for (PowerUpPickup pu : powerUps) {
            if (pu.state != PowerUpPickup.DONE) {
                live++;
            }
        }
        if (live >= POWERUP_MAX_LIVE) {
            return;
        }
        float px = player != null ? player.getX() : 0f;
        float py = player != null ? player.getY() : 0f;
        float bx = (float) bossX;
        float by = (float) bossY - bossBodyCenterOffset();
        float[] chosen = null;
        for (int attempt = 0; attempt < 12; attempt++) {
            float[] cand = bossRandomInArena(140f);
            chosen = cand; // fall back to the last roll if none are far enough
            if (dist(cand[0], cand[1], bx, by) >= POWERUP_SPAWN_MIN_BOSS_DIST
                    && dist(cand[0], cand[1], px, py) >= 120f) {
                break;
            }
        }
        PowerUpPickup pu = new PowerUpPickup(chosen[0], chosen[1]);
        pu.state = PowerUpPickup.INTRO;
        pu.animClock = 0;
        pu.frame = 0;
        powerUps.add(pu);
    }

    /**
     * Drives the power-up weapon-choice flow on its own clock (independent of the main
     * world update, which is gated off while {@link #powerUpStage} is not {@code NONE}).
     *
     * <p>Stages: an {@code IDLE} power-up spins its frames 1-4 on the ground; when the
     * player wanders within {@link #POWERUP_PICK_RANGE} it enters {@code COLLECTING},
     * playing frames 5-8 while travelling in a straight line into the survivor and
     * freezing the world (input locked). On absorption the centered
     * {@code PowerUpAnimationAsset} plays ({@code REVEALING}), then the Accept/Deny
     * prompt is shown ({@code CHOOSING}) until the player clicks. Accepting grants the
     * (not-yet-implemented) weapon; denying simply resumes. Either way the freeze lifts.
     */
    private void updatePowerUps(long deltaMillis) {
        int dt = (int) deltaMillis;
        // The survivor is dead (or the death→reanimate flow is running): freeze the whole
        // power-up flow here — a collect may not trigger onto a corpse, no reveal or
        // Accept/Deny prompt may play under the death screen, the buff clock (already
        // held while dead) stays held, and the reticle stops gliding. On revive the flow
        // simply resumes (waves two and three clear it outright via clearFieldKeepWitch).
        if (player == null || player.isDead() || deathPhase != DeathPhase.NONE) {
            return;
        }
        float px = player.getX();
        float py = player.getY();

        // The accepted-power-up buff runs independently of the choice flow (it persists while
        // the world is unfrozen), so tick it on every frame here — EXCEPT while the survivor
        // is dead: the death phase freezes the buff timer (and its end-of-buff flicker), so a
        // survivor who dies mid-buff doesn't get stuck flickering through the death sequence.
        // On revive the buff simply resumes with whatever time was left.
        if (buffActive && (player == null || !player.isDead())
                && deathPhase == DeathPhase.NONE) {
            buffClockMs += dt;
            buffRemainingMs -= dt;
            // Last two seconds (the 8s mark of the 10s buff): flicker the survivor (they can
            // still move) to signal the buff is about to end.
            if (buffRemainingMs <= 2000 && player != null) {
                player.setBuffFlicker(true);
            }
            if (buffRemainingMs <= 0) {
                buffRemainingMs = 0;
                buffActive = false;
                // Revert to the survivor's normal upper body + clear the flicker.
                if (player != null) {
                    player.setWeaponTop(0);
                    player.setBuffFlicker(false);
                }
                buffWeaponCol = 0;
                // Stop wielding the weapon (in-flight shots/impacts still resolve and fade).
                currentWeapon = null;
                // The buff is over: fade the target reticle out (applies to all weapons).
                endTargeting();
            }
        }
        // Tick the target reticle every frame (auto-lock, click re-targets, and the fade-out).
        updateTargeting(deltaMillis);

        // Always animate every idle power-up on the ground (and let a fresh one trigger the
        // collect only when no flow is already running).
        if (powerUpStage == PowerUpStage.NONE) {
            for (PowerUpPickup pu : powerUps) {
                if (pu.state == PowerUpPickup.INTRO) {
                    // Play the 16-frame PowerUpIntroAsset, then convert to a normal pickup.
                    pu.animClock += dt;
                    if (powerUpIntroFrames.isEmpty()) {
                        pu.state = PowerUpPickup.IDLE;
                        pu.frame = 0;
                        pu.animClock = 0;
                    } else {
                        pu.frame = (int) ((pu.animClock / POWERUP_INTRO_FRAME_MS)
                                % powerUpIntroFrames.size());
                        if (pu.animClock
                                >= powerUpIntroFrames.size() * (long) POWERUP_INTRO_FRAME_MS) {
                            pu.state = PowerUpPickup.IDLE;
                            pu.frame = 0;
                            pu.animClock = 0;
                        }
                    }
                    continue;
                }
                if (pu.state != PowerUpPickup.IDLE) {
                    continue;
                }
                if (!powerUpIdle.isEmpty()) {
                    pu.animClock += dt;
                    while (pu.animClock >= POWERUP_IDLE_MS) {
                        pu.animClock -= POWERUP_IDLE_MS;
                        pu.frame = (pu.frame + 1) % powerUpIdle.size();
                    }
                }
                if (dist(pu.x, pu.y, px, py) <= POWERUP_PICK_RANGE) {
                    beginPowerUpCollect(pu);
                    break; // only one flow at a time
                }
            }
        }

        if (powerUpStage == PowerUpStage.COLLECTING && activePowerUp != null) {
            PowerUpPickup pu = activePowerUp;
            pu.animClock += dt;
            int frames = Math.max(1, powerUpCollect.size());
            while (pu.animClock >= POWERUP_COLLECT_MS) {
                pu.animClock -= POWERUP_COLLECT_MS;
                pu.frame++;
            }
            pu.travel = Math.min(1f, pu.frame / (float) frames);
            // Straight-line lerp from the spot it was grabbed at into the player.
            pu.x = pu.startX + (px - pu.startX) * pu.travel;
            pu.y = pu.startY + (py - pu.startY) * pu.travel;
            if (pu.frame >= frames) {
                powerUps.remove(pu);
                activePowerUp = null;
                powerUpStage = PowerUpStage.REVEALING;
                powerUpRevealClock = 0;
            }
        } else if (powerUpStage == PowerUpStage.REVEALING) {
            powerUpRevealClock += dt;
            // Play only the FIRST half of the sheet, then hold on that last frame while the
            // prompt is shown. The "rest" of the sheet plays after Accept/Deny (see OUTRO).
            int split = Math.min(POWERUP_REVEAL_SPLIT, powerUpReveal.size());
            int total = Math.max(1, split) * POWERUP_REVEAL_MS;
            if (powerUpRevealClock >= total) {
                powerUpStage = PowerUpStage.CHOOSING;
                powerUpPromptMillis = 0;
                powerUpChoice = waveRandom.nextInt(POWERUP_WEAPONS.length);
            }
        } else if (powerUpStage == PowerUpStage.CHOOSING) {
            powerUpPromptMillis += deltaMillis;
            // The prompt waits for an Accept/Deny click (handled in handlePlayingClick).
        } else if (powerUpStage == PowerUpStage.OUTRO) {
            powerUpRevealClock += dt;
            // Drive the wash + prompt fade-out in the painter (it ramps on this clock).
            powerUpPromptMillis += deltaMillis;
            int split = Math.min(POWERUP_REVEAL_SPLIT, powerUpReveal.size());
            int restFrames = Math.max(1, powerUpReveal.size() - split);
            if (powerUpRevealClock >= restFrames * POWERUP_REVEAL_MS) {
                powerUpStage = PowerUpStage.WAITING;
                powerUpRevealClock = 0;
            }
        } else if (powerUpStage == PowerUpStage.WAITING) {
            powerUpRevealClock += dt;
            if (powerUpRevealClock >= POWERUP_RESUME_HOLD_MS) {
                // Reveal fully finished + held one second: lift the freeze.
                powerUpStage = PowerUpStage.NONE;
                activePowerUp = null;
                powerUpChoice = -1;
                controlsEnabled = true;
                input.setLocked(false);
                // If the player ACCEPTED the power-up, start its 10s buff now that control is
                // back (so the timer/head-gif begin exactly when the survivor can move again).
                if (buffGranted) {
                    buffGranted = false;
                    buffActive = true;
                    buffRemainingMs = POWERUP_BUFF_MS;
                    buffClockMs = 0;
                    // Swap the survivor's upper body to the chosen weapon's top (movement and
                    // directionality are unchanged). Reverted at expiry in the buff tick above.
                    if (player != null && buffWeaponCol != 0) {
                        player.setWeaponTop(buffWeaponCol);
                    }
                    // Wield the matching firing weapon: pressing E now shoots at the marked
                    // target with this weapon's art/rate/damage for the buff's duration.
                    currentWeapon = weaponForColumn(buffWeaponCol);
                    weaponFireClock = currentWeapon != null ? currentWeapon.fireMs : 0; // allow first shot immediately
                    // Mark an enemy on the field with the TargetAsset reticle. This runs for
                    // every accepted power-up (all weapons) since the buff is granted uniformly.
                    beginTargeting();
                }
            }
        }
    }

    /** Starts a collect: freeze the world (lock input) and lock the active power-up. */
    private void beginPowerUpCollect(PowerUpPickup pu) {
        pu.state = PowerUpPickup.COLLECT;
        pu.animClock = 0;
        pu.frame = 0;
        pu.travel = 0f;
        pu.startX = pu.x;
        pu.startY = pu.y;
        activePowerUp = pu;
        powerUpStage = PowerUpStage.COLLECTING;
        // Stop the survivor from moving; enemies are already frozen by the stage gate.
        controlsEnabled = false;
        input.setLocked(true);
    }

    /**
     * Hard-clears every reticle field. Used on death-revive and quit-to-title so a fresh run
     * never shows a stale mark and the reticle does not linger across state resets.
     */
    private void resetTargeting() {
        targetActive = false;
        targetFading = false;
        targetFadeMs = 0;
        targetPlaced = false;
        targetRef = null;
        targetBossLocked = false;
        targetOnClock = 0;
        targetTravelClock = 0;
        targetClickPending = false;
        // Full targeting teardown also drops the wielding/weapon runtime state.
        clearWeaponState();
    }

    /**
     * Places the TargetAsset reticle on an enemy when a power-up is accepted (all weapons).
     * Called from the game-loop thread the same frame the buff is granted. If the field has any
     * living enemies, one is chosen at random (a fresh mark on the field); otherwise the
     * reticle simply waits idle until the player clicks an enemy (see {@link #updateTargeting}).
     */
    private void beginTargeting() {
        targetActive = true;
        targetFading = false;
        targetFadeMs = 0;
        targetPlaced = false;
        targetRef = null;
        targetBossLocked = false;
        targetOnClock = 0;
        targetTravelClock = 0;
        targetClickPending = false;
        // Spawn the reticle on the survivor so the first (auto) lock visually flies out to them.
        if (player != null) {
            targetCurX = player.getX();
            targetCurY = player.getY();
        }
        targetFromX = targetCurX;
        targetFromY = targetCurY;
    }

    /**
     * Chooses a first enemy to mark when the reticle activates, if the field has one. Called
     * from the world tick ({@link #updateTargeting}) so it runs on the loop thread with a valid
     * camera transform and full enemy snapshot.
     */
    private void pickInitialTarget() {
        java.util.List<Enemy> pool = new java.util.ArrayList<>();
        for (Enemy e : enemySlots) {
            if (e != null && !e.isDead() && !e.isFrozen() && !e.gone()) {
                pool.add(e);
            }
        }
        for (Enemy e : extraEnemies) {
            if (e != null && !e.isDead() && !e.isFrozen() && !e.gone()) {
                pool.add(e);
            }
        }
        if (pool.isEmpty()) {
            // Nothing alive to mark yet; wait for a click. Stay placed but no glide.
            targetPlaced = true;
            return;
        }
        Enemy chosen = pool.get(waveRandom.nextInt(pool.size()));
        setTargetLock(chosen);
        targetPlaced = true;
    }

    /** Starts (or restarts) the reticle's glide toward {@code enemy}, replaying frames 1-4. */
    private void setTargetLock(Enemy enemy) {
        targetRef = enemy;
        // Anchor the start-of-glide to wherever the reticle currently is (world space).
        targetFromX = targetCurX;
        targetFromY = targetCurY;
        targetTravelClock = 0;
        // Restart the 1-2-3-4 loop from frame 1 on every (re)lock, and keep it looping after.
        targetAnimClock = 0;
    }

    /** True while the boss (Wave Three finale hare) is on the field and alive. */
    private boolean bossLive() {
        return bossActive && !bossDefeated;
    }

    /**
     * Locks the reticle onto the boss instead of an enemy: the reticle eases toward the
     * boss's body centre and follows it (the boss stands still at the door anyway).
     */
    private void lockBossTarget() {
        targetRef = null;
        targetBossLocked = true;
        // Glide from wherever the reticle currently is to the boss.
        targetFromX = targetCurX;
        targetFromY = targetCurY;
        targetTravelClock = 0;
        targetAnimClock = 0;
        targetPlaced = true;
    }

    /**
     * Every frame, advance the reticle: pick the initial enemy if not yet placed, consume a
     * click re-target, ease toward the live target, tick the frame clock, and handle the
     * buff-end fade-out. All work happens on the loop thread so {@link #targetRef} stays
     * consistent with the enemy world.
     */
    private void updateTargeting(long deltaMillis) {
        int dt = (int) deltaMillis;
        // If the buff has already ended (targetActive flipped false), run the fade-out only.
        if (!targetActive) {
            if (targetFading) {
                targetFadeMs -= dt;
                if (targetFadeMs <= 0) {
                    targetFadeMs = 0;
                    targetFading = false;
                    targetRef = null;
                    targetBossLocked = false;
                }
            }
            targetClickPending = false; // stale click while no buff
            return;
        }
        targetOnClock += dt;
        // Once activated, pick the first enemy if we haven't placed the reticle yet.
        if (!targetPlaced) {
            if (bossLive()) {
                // Wave Three: the Harebinger IS the target — auto-mark it on activation.
                lockBossTarget();
                targetPlaced = true;
            } else {
                pickInitialTarget();
            }
        }
        // Consume a pending click re-target: hit-test against every live enemy and, on a hit,
        // glide the reticle there (replaying frames 1-4 via the travel clock reset).
        if (targetClickPending) {
            targetClickPending = false;
            // The click handler already converted the screen point to map-space on the EDT.
            Enemy hit = enemyAtMapPoint(targetClickX, targetClickY);
            if (hit != null) {
                setTargetLock(hit);
            } else if (bossLive()
                    && dist(targetClickX, targetClickY, (float) bossX,
                            (float) bossY - bossBodyCenterOffset()) <= 130f) {
                // Clicked the Harebinger instead: lock the reticle onto the boss body.
                lockBossTarget();
            }
            // If neither an enemy nor the boss was clicked, the reticle simply stays on its
            // current target (or its last known position if the previous target died), which
            // matches "click a target" semantics — a miss is a no-op.
        }
        // Advance the (re)lock glide clock; the reticle draws at an eased position between
        // (targetFromX, targetFromY) and the live target position during that window.
        if (targetTravelClock < TARGET_TRAVEL_MS) {
            targetTravelClock += dt;
            if (targetTravelClock > TARGET_TRAVEL_MS) {
                targetTravelClock = TARGET_TRAVEL_MS;
            }
        }
        // Follow the live target's current world position so the reticle rides the enemy as it
        // walks. During the (re)lock glide the centre eases from the old spot to the live one.
        if (targetRef != null && !targetRef.isDead() && !targetRef.gone()) {
            if (targetTravelClock >= TARGET_TRAVEL_MS) {
                targetCurX = targetRef.getX();
                targetCurY = targetRef.getY();
            } else {
                float t = easeOut(clamp01(targetTravelClock / (float) TARGET_TRAVEL_MS));
                targetCurX = targetFromX + (targetRef.getX() - targetFromX) * t;
                targetCurY = targetFromY + (targetRef.getY() - targetFromY) * t;
            }
        } else if (targetBossLocked && bossLive()) {
            // Riding the boss: it stands still, so the reticle settles on its body centre.
            float bx = (float) bossX;
            float by = (float) bossY - bossBodyCenterOffset();
            if (targetTravelClock >= TARGET_TRAVEL_MS) {
                targetCurX = bx;
                targetCurY = by;
            } else {
                float t = easeOut(clamp01(targetTravelClock / (float) TARGET_TRAVEL_MS));
                targetCurX = targetFromX + (bx - targetFromX) * t;
                targetCurY = targetFromY + (by - targetFromY) * t;
            }
        } else {
            // Target vanished: keep the reticle where it last was; the player must re-click.
            targetRef = null;
            targetBossLocked = false;
        }
        // Advance the looping 1-2-3-4 reticle clock (this keeps running so the mark never
        // freezes; each (re)lock restarts it from frame 1 via setTargetLock).
        targetAnimClock += dt;
    }

    /** Hit-tests a map-space point against every live enemy on the field. */
    private Enemy enemyAtMapPoint(float mx, float my) {
        Enemy best = null;
        float bestDist = Float.MAX_VALUE;
        for (Enemy e : enemySlots) {
            if (e == null || e.isDead() || e.gone()) {
                continue;
            }
            float r = e.getBodyRadius() + TARGET_CLICK_PAD;
            float d = dist(mx, my, e.getX(), e.getY());
            if (d <= r && d < bestDist) {
                best = e;
                bestDist = d;
            }
        }
        for (Enemy e : extraEnemies) {
            if (e == null || e.isDead() || e.gone()) {
                continue;
            }
            float r = e.getBodyRadius() + TARGET_CLICK_PAD;
            float d = dist(mx, my, e.getX(), e.getY());
            if (d <= r && d < bestDist) {
                best = e;
                bestDist = d;
            }
        }
        return best;
    }

    /** Called by the buff-expiry branch to kick off the reticle fade-out. */
    private void endTargeting() {
        if (!targetActive) {
            return;
        }
        targetActive = false;
        targetFading = true;
        targetFadeMs = TARGET_FADE_MS;
    }

    /**
     * Draws the TargetAsset reticle in screen space. Frames 1-4 loop during the initial
     * lock / each re-target travel; once the travel clock settles the reticle holds on the
     * last frame while it sits on a target. Fades in over the buff's first {@code FADE_MS}
     * and out over {@link #TARGET_FADE_MS} at end-of-buff.
     */
    private void paintTargetReticle(Graphics2D g2d) {
        if (!targetActive && !targetFading) {
            return;
        }
        // Don't strand a reticle on the spawn point before any enemy has actually been marked
        // (e.g. the field was empty at accept and the player has not clicked one yet).
        if (targetRef == null && !targetBossLocked && !targetFading) {
            return;
        }
        if (targetFrames.isEmpty()) {
            return;
        }
        int n = targetFrames.size();
        // Continuously loop TargetAsset frames 1-2-3-4 while the reticle is on a target (the
        // clock runs forever; each (re)lock rewinds it to frame 1 so the sequence replays).
        int frame = (int) ((targetAnimClock / (long) TARGET_FRAME_MS) % n);
        BufferedImage img = targetFrames.get(frame);
        // Size relative to the currently locked target's sprite. For a boss lock the reticle
        // is already anchored at the body centre, so size it against the hare and skip the
        // head lift (targetCurY tracks the body centre, not the feet).
        float enemyPx = targetRef != null ? targetRef.getSpriteDrawSize() : 64f;
        float baseMapPx = targetRef != null
                ? enemyPx * TARGET_DRAW_FRAC
                : HARE_TARGET_MAP_H * 0.45f;
        int drawH = Math.max(1, (int) Math.round(baseMapPx * scale));
        int drawW = Math.max(1, (int) Math.round(drawH * (targetAspect > 0f ? targetAspect : 1f)));
        // Anchor the mark over the enemy's head/face: lift it above the sprite centre by a
        // fraction of the enemy's own size (in map px) so it reads as sitting on the face.
        float headLiftMapPx = targetRef != null ? enemyPx * TARGET_HEAD_LIFT_FRAC : 0f;
        int cx = offsetX + (int) Math.round(targetCurX * scale);
        int cy = offsetY + (int) Math.round((targetCurY - headLiftMapPx) * scale);
        int sx = cx - drawW / 2;
        int sy = cy - drawH / 2;
        // Fade-in over the first buff frames, hold at 1, then fade-out after the buff ends.
        float alpha = 1f;
        if (targetFading) {
            alpha = clamp01(targetFadeMs / (float) TARGET_FADE_MS);
        } else {
            float fadeIn = clamp01(targetOnClock / (float) POWERUP_BUFF_FADE_MS);
            if (fadeIn < 0.999f) {
                alpha = fadeIn;
            }
        }
        Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        if (alpha >= 0.999f) {
            g2d.drawImage(img, sx, sy, drawW, drawH, null);
        } else {
            java.awt.image.RescaleOp op = new java.awt.image.RescaleOp(
                    new float[] { 1f, 1f, 1f, alpha }, new float[] { 0f, 0f, 0f, 0f }, null);
            g2d.drawImage(op.filter(img, null), sx, sy, drawW, drawH, null);
        }
        if (prev != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
        }
    }

    /**
     * Resolves the weapon-choice prompt. {@code accept} is currently recorded but unused
     * (the weapon itself is a follow-up); either way the freeze lifts and play resumes.
     */
    private void resolvePowerUpChoice(boolean accept) {
        // TODO: grant the chosen weapon (POWERUP_WEAPONS[powerUpChoice]) when accept.
        // Either way, dismiss the prompt: the wash/text/buttons fade out and the REST of the
        // reveal animation plays (OUTRO), then a short freeze before control returns (WAITING).
        if (powerUpStage != PowerUpStage.CHOOSING) {
            return;
        }
        // Remember the decision: an Accept grants the timed buff once control returns.
        buffGranted = accept;
        if (accept && !targetHintShown) {
            // Toast: the new weapon locks on by clicking an enemy. Shown only on the
            // first accepted power-up of the run.
            targetHintMillis = 8000;
            targetHintShown = true;
        }
        // Map the chosen weapon to its top-sheet column (powerUpChoice is cleared a moment
        // later, before the buff actually starts, so capture it now):
        //   0 = Missile Launcher -> 13,  1 = Sniper -> 12,  2 = Submachine Gun -> 9.
        buffWeaponCol = (powerUpChoice == 0) ? 13
                : (powerUpChoice == 1) ? 12
                : (powerUpChoice == 2) ? 9 : 0;
        // Restart the reveal clock for the outro so it begins at the split frame.
        powerUpRevealClock = 0;
        powerUpPromptMillis = 0; // drives the prompt fade-out in the painter
        powerUpStage = PowerUpStage.OUTRO;
    }

    /** Plain Euclidean distance in map pixels. */
    private static float dist(float ax, float ay, float bx, float by) {
        float dx = ax - bx;
        float dy = ay - by;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    /**
     * Draws every live coin (or its sparkle burst) with nearest-neighbour scaling so
     * the 16x16 8-bit tiles stay crisp regardless of the current map scale.
     */
    private void drawCoins(Graphics2D g2d) {
        if (coins.isEmpty()) {
            return;
        }
        Object prevInterp = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        int size = Math.max(1, (int) Math.round(COIN_DRAW_SIZE * scale));
        for (CoinPickup c : coins) {
            BufferedImage img;
            if (c.state == CoinPickup.SPARKLE) {
                if (coinSparkle.isEmpty()) {
                    continue;
                }
                img = coinSparkle.get(Math.min(c.frame, coinSparkle.size() - 1));
            } else {
                if (coinSpin.isEmpty()) {
                    continue;
                }
                img = coinSpin.get(c.frame % coinSpin.size());
            }
            int sx = offsetX + (int) Math.round(c.x * scale);
            int sy = offsetY + (int) Math.round(c.y * scale);
            g2d.drawImage(img, sx - size / 2, sy - size / 2, size, size, null);
        }
        if (prevInterp != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prevInterp);
        }
    }

    /**
     * Draws every live power-up with nearest-neighbour scaling: idle ones loop frames
     * 1-4 on the ground, the active one plays the 5-8 collect burst as it flies into the
     * survivor. No-op when there is nothing on the field.
     */
    private void drawPowerUps(Graphics2D g2d) {
        if (powerUps.isEmpty()
                || (powerUpIdle.isEmpty() && powerUpCollect.isEmpty()
                        && powerUpIntroFrames.isEmpty())) {
            return;
        }
        Object prevInterp = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        int size = Math.max(1, (int) Math.round(POWERUP_DRAW_SIZE * scale));
        for (PowerUpPickup pu : powerUps) {
            if (pu.state == PowerUpPickup.INTRO) {
                if (powerUpIntroFrames.isEmpty()) {
                    continue;
                }
                BufferedImage intro = powerUpIntroFrames.get(
                        Math.min(pu.frame, powerUpIntroFrames.size() - 1));
                int ih = Math.max(1, (int) Math.round(POWERUP_INTRO_DRAW * scale));
                float introAspect = powerUpIntroAspect > 0f ? powerUpIntroAspect : 1f;
                int iw = Math.max(1, (int) Math.round(ih * introAspect));
                int isx = offsetX + (int) Math.round(pu.x * scale);
                int isy = offsetY + (int) Math.round(pu.y * scale);
                g2d.drawImage(intro, isx - iw / 2, isy - ih / 2, iw, ih, null);
                continue;
            }
            java.util.List<BufferedImage> frames =
                    pu.state == PowerUpPickup.COLLECT ? powerUpCollect : powerUpIdle;
            if (frames.isEmpty()) {
                continue;
            }
            BufferedImage img = frames.get(Math.min(pu.frame, frames.size() - 1) % frames.size());
            int sx = offsetX + (int) Math.round(pu.x * scale);
            int sy = offsetY + (int) Math.round(pu.y * scale);
            g2d.drawImage(img, sx - size / 2, sy - size / 2, size, size, null);
        }
        if (prevInterp != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prevInterp);
        }
    }

    /**
     * Center-to-center distance (map px) within which the player's melee swing can
     * connect. Kept close to the zombie's own striking distance so combat feels
     * reciprocal.
     */
    private static final float MELEE_RANGE = 120f;

    /** Health the human loses from a single unblocked zombie hit. */
    private static final int ZOMBIE_DAMAGE = 10;

    /**
     * Runs the player's melee hit-check for the frame the swing starts. If the
     * enemy is dead it is skipped. Otherwise, any enemy within {@link #MELEE_RANGE}
     * AND in front of the player's facing is put into its hit state (red flash +
     * blood). Only distance + facing are used for now; there is no health or death.
     */
    private void resolveMelee() {
        if (player == null || !player.consumeAttackStart()) {
            return;
        }
        // A swing can connect with EVERY zombie in front of the player and within
        // range, not just one, so a crowd of respawning zombies all take the hit.
        // Summoned zombies (extraEnemies) are hit-tested too.
        for (Enemy enemy : enemySlots) {
            applyMeleeTo(enemy);
        }
        for (Enemy enemy : extraEnemies) {
            applyMeleeTo(enemy);
        }
        // Wave Three: the swing also connects with the Harebinger when it stands in the
        // facing cone (the boss is bigger, so it gets a slightly longer reach than zombies).
        if (bossLive()) {
            // Feet-to-feet (exactly like the zombies): measuring against the body centre
            // inverts the facing cone whenever the survivor stands close, so the swing
            // could never actually connect with the Harebinger.
            float dx = (float) bossX - player.getX();
            float dy = (float) bossY - player.getY();
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d <= MELEE_RANGE + 100f && isInFront(dx, dy, player.getFacing())) {
                damageBoss(BOSS_MELEE_DAMAGE, player.getX(), player.getY());
                if (currentWeapon != null) {
                    weaponImpacts.add(new WeaponFx(currentWeapon,
                            (float) bossX, (float) bossY - bossBodyCenterOffset()));
                }
            }
        }
    }

    /** Hit-tests one enemy against the player's just-started swing (range + facing cone). */
    private void applyMeleeTo(Enemy enemy) {
        if (enemy == null || enemy.isDead()) {
            return;
        }
        float dx = enemy.getX() - player.getX();
        float dy = enemy.getY() - player.getY();
        float dist = (float) Math.sqrt(dx * dx + dy * dy);
        if (dist > MELEE_RANGE) {
            return;
        }
        // Require the zombie to be in front of the player's facing so a swing only
        // hits what the player is actually pointing at.
        if (!isInFront(dx, dy, player.getFacing())) {
            return;
        }
        enemy.takeHit(player.getX(), player.getY());
    }

    /**
     * Resolves the outcome of a zombie swing on the frame its blow actually LANDS
     * (the push-forward strike frame), not when the arm starts pulling back. So the
     * player is only hit during the forward lunge; during the wind-up they are safe.
     * <p>
     * Three outcomes when the strike connects in range:
     * <ul>
     *   <li><b>Parry</b> – guard raised within the tight {@code PARRY_WINDOW} ms:
     *       big gold pixel-star burst, no damage, and the zombie is staggered into its
     *       hit state (a free punish window for the player).</li>
     *   <li><b>Block</b> – guard already held: reflective silver burst, no damage,
     *       zombie recoils backward.</li>
     *   <li><b>Hit</b> – no guard: the zombie bites for {@code ZOMBIE_DAMAGE}.</li>
     * </ul>
     * The strike latch is consumed exactly once per swing.
     */
    private void resolveBlock() {
        if (player == null) {
            return;
        }
        // Resolve every zombie whose swing lands this frame (slot zombies + summons).
        for (Enemy enemy : enemySlots) {
            applyBlockStrike(enemy);
        }
        for (Enemy enemy : extraEnemies) {
            applyBlockStrike(enemy);
        }
    }

    /**
     * Resolves one enemy's landed melee strike against the player: parry / block / hit.
     * The strike latch is consumed every call so exactly one outcome fires per swing.
     */
    private void applyBlockStrike(Enemy enemy) {
        if (enemy == null) {
            return;
        }
        // Consume the strike latch every frame; only act on the landing frame.
        if (!enemy.consumeStrike()) {
            return;
        }
        if (player.isDead() || enemy.isDead()) {
            return;
        }
        float dx = enemy.getX() - player.getX();
        float dy = enemy.getY() - player.getY();
        float dist = (float) Math.sqrt(dx * dx + dy * dy);
        if (dist > MELEE_RANGE) {
            return; // too far; the swing just whiffs
        }
        // Impact roughly midway, biased toward the player's guard.
        float impactX = player.getX() + dx * 0.6f;
        float impactY = player.getY() + dy * 0.6f;
        if (player.isBlocking() && player.isInParryWindow()) {
            // Perfectly-timed parry: flashy star + stagger the zombie (no damage),
            // shoving it backward away from the player. Once the star finishes, a
            // health sparkle rides the survivor and heals them a small amount.
            player.triggerParryFx(impactX, impactY);
            enemy.parryStagger(player.getX(), player.getY());
            healthSparklePendingMillis = PARRY_FX_DURATION;
        } else if (player.isBlocking()) {
            // Normal block: deflect with a silver ring, push the zombie back.
            player.triggerBlockFx(impactX, impactY);
            enemy.blockedBackoff();
        } else {
            // Unblocked hit in range: the zombie bites for ZOMBIE_DAMAGE.
            player.takeDamage(ZOMBIE_DAMAGE);
        }
    }

    // ===================== Witch ranged kit (GamePanel side) =====================

    /**
     * Per-frame driver for everything witch-related, called from {@link #run} while
     * controls are enabled. It (1) consumes the witch's summon/projectile latches and
     * spawns the corresponding effect, (2) advances the summoned zombies' AI and prunes
     * the finished ones, (3) flies and resolves the straight projectiles, and (4) ticks
     * the cosmetic burst animations.
     */
    private void updateWitch(long deltaMillis) {
        // 1. Pick up any attack events the witch fired this frame.
        for (int i = 0; i < enemySlots.length; i++) {
            Enemy e = enemySlots[i];
            if (e == null || !e.witchMode) {
                continue;
            }
            if (e.consumeWitchSummon()) {
                summonZombies(e);
            }
            if (e.consumeWitchProjectile()) {
                fireWitchProjectile(e);
            }
        }
        // Keep {@link #witchRef} pointed at a living witch. Now that Wave Two can field a
        // PAIR at once, the parry-reflect homing and screech camera must follow whichever
        // witch is still standing (witchRef may have been the one that just died).
        if (witchRef == null || !witchRef.witchMode || witchRef.isDead()) {
            witchRef = null;
            for (Enemy e : enemySlots) {
                if (e != null && e.witchMode && !e.isDead()) {
                    witchRef = e;
                    break;
                }
            }
        }
        updateWitchProjectiles(deltaMillis);
        updateExtraEnemies(deltaMillis);
        updateWitchFx(deltaMillis);
    }

    // ===================== Wave Three boss-combat tick + attacks =====================

    /**
     * Drives the live Harebinger during Wave Three. Between blinks the boss kites the player
     * on foot (hold a stand-off band, occasionally backing off); a 20 s teleport cycle then
     * blinks it to a random in-arena point (with a taunt) and it performs the next attack in
     * its missiles → summon-witch → beam rotation on arrival. A 15 s cycle drops an extra
     * witch onto the field. In-flight missiles and beams are advanced here too.
     *
     * <p>The world keeps ticking during scripted dialogue (the taunt), so the boss stays live and
     * dangerous while it talks. New taunts are suppressed while a dialogue is already on screen.
     */
    private void updateBossCombat(long deltaMillis) {
        if (!bossActive) {
            return;
        }
        // Defeat: the boss fades out while its death sequence plays (wipe the field,
        // zoom in, last words, black fade to the victory screen).
        if (bossDefeated) {
            bossDeathClockMs += deltaMillis;
            // First frame of the death: every other mob on the field dies.
            if (bossDeathClockMs <= deltaMillis) {
                wipeFieldOnBossDeath();
            }
            if (bossDeathClockMs >= BOSS_DEATH_FADE_MS) {
                bossActive = false;
                bossBarActive = false;
                bossMissiles.clear();
                bossBeams.clear();
                bossClawPhase = BossClawPhase.IDLE;
                bossMeteorPhase = BossMeteorPhase.IDLE;
                bossClawImpactMs = -1;
                bossMeteorShakeMs = 0;
                shakeX = 0;
                shakeY = 0;
                if (targetBossLocked) {
                    targetBossLocked = false;
                    targetRef = null;
                }
            }
            return;
        }
        bossWaveElapsedMs += deltaMillis;
        // Teleport cycle: while a hop is in flight, glide from origin to destination;
        // on arrival fire the next attack in the rotation. Otherwise, run the 20 s
        // teleport clock (which starts a hop + taunt) and kite the player on foot.
        if (bossTeleportMillis >= 0) {
            bossTeleportMillis += deltaMillis;
            float t = Math.min(1f, (float) bossTeleportMillis / (float) BOSS_TELEPORT_DURATION_MS);
            bossX = bossTeleportFromX + (bossTeleportToX - bossTeleportFromX) * t;
            bossY = bossTeleportFromY + (bossTeleportToY - bossTeleportFromY) * t;
            bossMovingNow = true; // gliding counts as movement for the anim
            if (bossTeleportMillis >= BOSS_TELEPORT_DURATION_MS) {
                bossTeleportMillis = -1;
                bossMovingNow = false;
                bossPerformAttack();
            }
        } else {
            bossTeleportClockMs += deltaMillis;
            if (bossTeleportClockMs >= BOSS_TELEPORT_INTERVAL_MS) {
                bossTeleportClockMs = 0;
                bossBeginTeleport();
            }
            // Kite the player (hold a stand-off band) and always face them.
            updateBossMove(deltaMillis);
        }
        // 15 s claw (melee) cadence: telegraph → swing.
        updateBossClaw(deltaMillis);
        // 20 s meteor cadence: target marker → falling meteor + screen shake.
        updateBossMeteor(deltaMillis);
        // Witch-summon cadence, gated behind BOSS_WITCH_GATE_MS (30 s) into the wave.
        bossWitchClockMs += deltaMillis;
        if (bossWitchClockMs >= BOSS_WITCH_INTERVAL_MS) {
            bossWitchClockMs = 0;
            if (bossWaveElapsedMs >= BOSS_WITCH_GATE_MS) {
                bossSummonWitch();
            }
        }
        // Hit-flash countdown.
        if (bossHitFlashMs > 0) {
            bossHitFlashMs -= (int) deltaMillis;
            if (bossHitFlashMs < 0) {
                bossHitFlashMs = 0;
            }
        }
        updateBossMissiles(deltaMillis);
        updateBossBeams(deltaMillis);
    }

    /**
     * The boss's 15 s melee attack: IDLE (15 s) → INDICATOR (AttackIndicatorBoss in
     * front of the boss, so the player knows to move) → TRAVEL (the BossAttack strip
     * flies in a locked straight line from the boss's body toward where the player was;
     * if it catches the survivor they take a-quarter-health and the BossAttackImpact
     * burst plays at the hit point; otherwise it dissipates after {@link #BOSS_CLAW_MAX_DIST}).
     */
    /**
     * Boss locomotion: backs away while the player closes inside {@link #BOSS_MIN_DIST},
     * re-engages when the gap exceeds {@link #BOSS_LEASH}, and faces the player at all
     * times (the row-3 walk art faces right, so it is mirrored when the survivor is on
     * the boss's left). Position is clamped to the arena.
     */
    private void updateBossMove(long deltaMillis) {
        if (player == null || player.isDead()) {
            bossMovingNow = false;
            return;
        }
        hareFacingRight = player.getX() > bossX;
        float dx = (float) bossX - player.getX();
        float dy = (float) bossY - player.getY();
        float dist = (float) Math.sqrt(dx * dx + dy * dy);
        if (dist < 1e-3f) {
            bossMovingNow = false;
            return;
        }
        // "Move back SOMETIMES": alternate random hold/retreat beats. The boss only
        // actually backs off during a retreat beat AND when the player is close, so
        // the survivor can still close to melee range and hit it.
        if (bossBeatRemainingMs > 0) {
            bossBeatRemainingMs -= deltaMillis;
            if (bossBeatRemainingMs <= 0) {
                bossBeatHolding = !bossBeatHolding;
                bossBeatRemainingMs = randomBeatMs();
            }
        }
        boolean moved = false;
        boolean retreating = !bossBeatHolding && dist < BOSS_MIN_DIST;
        if (retreating) {
            float step = BOSS_MOVE_SPEED * (deltaMillis / 1000f);
            bossX += (dx / dist) * step;
            bossY += (dy / dist) * step;
            moved = true;
        } else if (dist > BOSS_LEASH) {
            // Push back in toward the player (always, to stay reachable).
            float step = BOSS_MOVE_SPEED * (deltaMillis / 1000f);
            bossX -= (dx / dist) * step;
            bossY -= (dy / dist) * step;
            moved = true;
        }
        bossMovingNow = moved; // drives the walk vs. idle animation
        float[] c = { (float) bossX, (float) bossY };
        Arena.clamp(c, 140f);
        bossX = c[0];
        bossY = c[1];
    }

    /** A random locomotion-beat length between BOSS_BEAT_MIN_MS and BOSS_BEAT_MAX_MS. */
    private long randomBeatMs() {
        long span = BOSS_BEAT_MAX_MS - BOSS_BEAT_MIN_MS;
        return BOSS_BEAT_MIN_MS + (long) (bossRandom.nextFloat() * span);
    }

    private void updateBossClaw(long deltaMillis) {
        switch (bossClawPhase) {
            case IDLE:
                bossMeleeClockMs += deltaMillis;
                if (bossMeleeClockMs >= BOSS_CLAW_INTERVAL_MS) {
                    bossMeleeClockMs = 0;
                    // Lock the strike point a fixed distance in front of the boss, along
                    // the boss→player axis: the telegraph sits close to the boss so the
                    // survivor gets a clear "it's winding up toward me" cue.
                    float cbx = (float) bossX;
                    float cby = (float) bossY - bossBodyCenterOffset();
                    if (player != null && !player.isDead()) {
                        float sdx = player.getX() - cbx;
                        float sdy = player.getY() - cby;
                        float sd = (float) Math.sqrt(sdx * sdx + sdy * sdy);
                        if (sd < 1e-3f) {
                            sd = 1e-3f;
                        }
                        bossClawStrikeX = cbx + (sdx / sd) * BOSS_CLAW_STRIKE_DIST;
                        bossClawStrikeY = cby + (sdy / sd) * BOSS_CLAW_STRIKE_DIST;
                    } else {
                        bossClawStrikeX = cbx;
                        bossClawStrikeY = cby + BOSS_CLAW_STRIKE_DIST;
                    }
                    bossClawPhase = BossClawPhase.INDICATOR;
                    bossClawPhaseMs = 0;
                }
                break;
            case INDICATOR:
                bossClawPhaseMs += deltaMillis;
                if (bossClawPhaseMs >= BOSS_CLAW_INDICATOR_MS) {
                    // Launch: lock the origin (boss body centre) and the straight-line
                    // direction so the claw flies toward where the player WAS.
                    bossClawOrigX = (float) bossX;
                    bossClawOrigY = (float) bossY - bossBodyCenterOffset();
                    bossClawAng = Math.atan2(bossClawStrikeY - bossClawOrigY,
                            bossClawStrikeX - bossClawOrigX);
                    bossClawProjDist = 0f;
                    bossClawPhase = BossClawPhase.TRAVEL;
                    bossClawPhaseMs = 0;
                }
                break;
            case TRAVEL:
                bossClawPhaseMs += deltaMillis;
                bossClawProjDist += BOSS_CLAW_PROJ_SPEED * (deltaMillis / 1000f);
                float hx = bossClawOrigX + (float) Math.cos(bossClawAng) * bossClawProjDist;
                float hy = bossClawOrigY + (float) Math.sin(bossClawAng) * bossClawProjDist;
                // The claw connects the moment its head reaches the survivor.
                if (player != null && !player.isDead()
                        && dist(player.getX(), player.getY(), hx, hy) <= BOSS_CLAW_HEAD_RADIUS) {
                    player.takeDamage(BOSS_MELEE_DAMAGE_TO_PLAYER);
                    bossClawImpactMs = 0;
                    bossClawImpactX = hx;
                    bossClawImpactY = hy;
                    bossClawPhase = BossClawPhase.IDLE;
                    bossClawPhaseMs = 0;
                } else if (bossClawProjDist >= BOSS_CLAW_MAX_DIST) {
                    // Ran out of road: the claw dissipates without a hit.
                    bossClawPhase = BossClawPhase.IDLE;
                    bossClawPhaseMs = 0;
                }
                break;
        }
        // One-shot impact burst clock.
        if (bossClawImpactMs >= 0) {
            bossClawImpactMs += deltaMillis;
            if (bossClawImpactMs >= bossClawImpactFrames.size() * (long) BOSS_CLAW_IMPACT_FRAME_MS) {
                bossClawImpactMs = -1;
            }
        }
    }

    /**
     * The boss's 20 s meteor attack: IDLE (20 s) → TARGET (MeteorTarget marker loops at a
     * point near where the player stood) → FALL (MeteorAttack 32-frame fall); on impact the
     * survivor takes a-quarter-health if inside the blast radius and the screen shakes.
     */
    private void updateBossMeteor(long deltaMillis) {
        switch (bossMeteorPhase) {
            case IDLE:
                bossMeteorClockMs += deltaMillis;
                if (bossMeteorClockMs >= BOSS_METEOR_INTERVAL_MS) {
                    bossMeteorClockMs = 0;
                    // Aim at a point near the player's current position.
                    float px = player != null ? player.getX() : (float) bossX;
                    float py = player != null ? player.getY() : (float) bossY;
                    double ang = bossRandom.nextDouble() * Math.PI * 2;
                    double rad = 120 + bossRandom.nextDouble() * 160;
                    float tx = (float) (px + Math.cos(ang) * rad);
                    float ty = (float) (py + Math.sin(ang) * rad);
                    float[] clamped = { tx, ty };
                    Arena.clamp(clamped, 100f);
                    bossMeteorX = clamped[0];
                    bossMeteorY = clamped[1];
                    bossMeteorPhase = BossMeteorPhase.TARGET;
                    bossMeteorPhaseMs = 0;
                }
                break;
            case TARGET:
                bossMeteorPhaseMs += deltaMillis;
                if (bossMeteorPhaseMs >= BOSS_METEOR_TARGET_MS) {
                    bossMeteorPhase = BossMeteorPhase.FALL;
                    bossMeteorPhaseMs = 0;
                }
                break;
            case FALL:
                bossMeteorPhaseMs += deltaMillis;
                if (bossMeteorPhaseMs >= BOSS_METEOR_FALL_MS) {
                    // Impact.
                    if (player != null && !player.isDead()
                            && dist(player.getX(), player.getY(),
                                    bossMeteorX, bossMeteorY) <= BOSS_METEOR_RADIUS) {
                        player.takeDamage(BOSS_METEOR_DAMAGE);
                    }
                    bossMeteorPhase = BossMeteorPhase.IDLE;
                    bossMeteorPhaseMs = 0;
                    bossMeteorShakeMs = BOSS_METEOR_SHAKE_MS;
                }
                break;
        }
        // Screen shake after the meteor lands: decaying incommensurate-sine rattle that
        // writes the shared shakeX/shakeY (the wave-3 banner has cleared long before 20 s).
        if (bossMeteorShakeMs > 0) {
            bossMeteorShakeMs -= deltaMillis;
            if (bossMeteorShakeMs < 0) {
                bossMeteorShakeMs = 0;
            }
            bossShakeClockMs += deltaMillis;
            float amp = 18f * (bossMeteorShakeMs / (float) BOSS_METEOR_SHAKE_MS);
            double c = bossShakeClockMs * 0.001;
            shakeX = (int) Math.round(Math.sin(c * 6.0) * amp + Math.sin(c * 3.7) * amp * 0.5);
            shakeY = (int) Math.round(Math.sin(c * 9.0 + 1.1) * amp * 0.6);
            if (bossMeteorShakeMs == 0) {
                shakeX = 0;
                shakeY = 0;
            }
        }
    }

    /**
     * Draws the boss claw FX in world space: the telegraph marker in front of the boss
     * (INDICATOR), the BossAttack strip flying along its locked straight line (TRAVEL),
     * and the one-shot BossAttackImpact burst at the point where it connected.
     */
    private void drawBossClawFx(Graphics2D g2d) {
        Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        if (bossClawPhase == BossClawPhase.INDICATOR && !bossClawIndicatorFrames.isEmpty()) {
            blitFx(g2d, bossClawIndicatorFrames, bossClawIndicatorAspect, BOSS_CLAW_DRAW,
                    BOSS_CLAW_INDICATOR_FRAME_MS, bossClawStrikeX, bossClawStrikeY,
                    (int) bossClawPhaseMs);
        } else if (bossClawPhase == BossClawPhase.TRAVEL && !bossClawFrames.isEmpty()) {
            // The claw heads travel along the locked straight line; anchor the strip's
            // leading (right) edge on the head so it points in its flight direction.
            int fi = (int) ((bossClawPhaseMs / BOSS_CLAW_TRAVEL_FRAME_MS) % bossClawFrames.size());
            BufferedImage img = bossClawFrames.get(fi);
            float hx = bossClawOrigX + (float) Math.cos(bossClawAng) * bossClawProjDist;
            float hy = bossClawOrigY + (float) Math.sin(bossClawAng) * bossClawProjDist;
            int stripLen = Math.max(1, (int) Math.round(220 * scale));
            int stripH = Math.max(1, (int) Math.round(stripLen * img.getHeight()
                    / (float) img.getWidth()));
            int sx0 = offsetX + (int) Math.round(hx * scale);
            int sy0 = offsetY + (int) Math.round(hy * scale);
            java.awt.geom.AffineTransform old = g2d.getTransform();
            g2d.translate(sx0, sy0);
            g2d.rotate(bossClawAng);
            g2d.drawImage(img, -stripLen, -stripH / 2, stripLen, stripH, null);
            g2d.setTransform(old);
        }
        // Impact burst (plays at the locked strike point for its full length).
        if (bossClawImpactMs >= 0 && !bossClawImpactFrames.isEmpty()) {
            blitFx(g2d, bossClawImpactFrames, bossClawImpactAspect, 130,
                    BOSS_CLAW_IMPACT_FRAME_MS, bossClawImpactX, bossClawImpactY,
                    (int) bossClawImpactMs);
        }
        if (prev != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
        }
    }

    /**
     * Draws the boss meteor FX in world space: the looping target marker (TARGET) and the
     * 32-frame falling meteor that grows toward the ground (FALL).
     */
    private void drawBossMeteorFx(Graphics2D g2d) {
        Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        if (bossMeteorPhase == BossMeteorPhase.TARGET && !bossMeteorTargetFrames.isEmpty()) {
            blitFx(g2d, bossMeteorTargetFrames, bossMeteorTargetAspect, BOSS_METEOR_TARGET_DRAW,
                    BOSS_METEOR_TARGET_FRAME_MS, bossMeteorX, bossMeteorY,
                    (int) bossMeteorPhaseMs);
        } else if (bossMeteorPhase == BossMeteorPhase.FALL && !bossMeteorFrames.isEmpty()) {
            float t = clamp01((float) (bossMeteorPhaseMs / (float) BOSS_METEOR_FALL_MS));
            int fi = (int) (t * (bossMeteorFrames.size() - 1));
            BufferedImage img = bossMeteorFrames.get(Math.min(fi, bossMeteorFrames.size() - 1));
            int size = Math.max(1, (int) Math.round((110 + 260 * t) * scale));
            int w = Math.max(1, (int) Math.round(size * img.getWidth() / (float) img.getHeight()));
            int cx = offsetX + (int) Math.round(bossMeteorX * scale);
            int cy = offsetY + (int) Math.round(bossMeteorY * scale);
            g2d.drawImage(img, cx - w / 2, cy - size / 2, w, size, null);
        }
        if (prev != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
        }
    }

    /**
     * Starts a teleport burst: capture the origin, choose a fresh in-arena destination away from
     * the player, flip the burst on (which hides the hare sprite and shows the BossTeleport FX),
     * and pop a random taunt line. The matching arrival (see {@link #updateBossCombat}) fires the
     * next attack once the hop finishes.
     */
    private void bossBeginTeleport() {
        float[] dest = bossRandomInArena(150f);
        // Nudge the destination so the boss never hops onto the survivor's toes.
        if (player != null) {
            float pdx = dest[0] - player.getX();
            float pdy = dest[1] - player.getY();
            if (Math.hypot(pdx, pdy) < 240f) {
                float[] alt = bossRandomInArena(150f);
                dest[0] = alt[0];
                dest[1] = alt[1];
            }
        }
        bossTeleportFromX = bossX;
        bossTeleportFromY = bossY;
        bossTeleportToX = dest[0];
        bossTeleportToY = dest[1];
        bossTeleportMillis = 0;
        if (!dialogueActive) {
            String[][] taunt = { BOSS_TAUNTS[bossRandom.nextInt(BOSS_TAUNTS.length)] };
            startScriptedDialogue(taunt, null);
        }
    }

    /** Runs the next attack in the missiles → summon-witch → beam rotation, then advances it. */
    private void bossPerformAttack() {
        switch (bossAttackIndex) {
            case 0:
                bossFireMissiles();
                break;
            case 1:
                bossSummonWitch();
                break;
            case 2:
                bossFireBeam();
                break;
            default:
                break;
        }
        bossAttackIndex = (bossAttackIndex + 1) % 3;
    }

    /** Launches a short fan of {@link #BOSS_MISSILE_COUNT} missiles from the boss toward the player. */
    private void bossFireMissiles() {
        if (player == null || player.isDead()) {
            return;
        }
        float base = (float) Math.atan2(player.getY() - bossY, player.getX() - bossX);
        float spread = 0.22f;
        int n = BOSS_MISSILE_COUNT;
        for (int i = 0; i < n; i++) {
            float a = base + (i - (n - 1) / 2f) * spread;
            float vx = (float) Math.cos(a) * BOSS_MISSILE_SPEED;
            float vy = (float) Math.sin(a) * BOSS_MISSILE_SPEED;
            bossMissiles.add(new BossMissile((float) bossX, (float) bossY, vx, vy,
                    BOSS_MISSILE_DAMAGE));
        }
    }

    /** Fires a single telegraphed beam from the boss along the direction it faces the player. */
    private void bossFireBeam() {
        if (player == null || player.isDead()) {
            return;
        }
        float ang = (float) Math.atan2(player.getY() - bossY, player.getX() - bossX);
        bossBeams.add(new BossBeam((float) bossX, (float) bossY, ang, BOSS_BEAM_LEN));
    }

    /**
     * Drops one witch (a Wave-Two-style autonomous {@link Enemy}) into a free {@link #enemySlots}
     * slot at a random in-arena point near the boss, with the zombie-summon burst as its entrance.
     * Respects {@link #BOSS_MAX_WITCHES}; no-op if the sheet is missing or the field is full.
     */
    private void bossSummonWitch() {
        if (witchSheet == null || enemySlots.length == 0) {
            return;
        }
        int live = 0;
        for (Enemy e : enemySlots) {
            if (e != null && e.witchMode && !e.isDead()) {
                live++;
            }
        }
        if (live >= BOSS_MAX_WITCHES) {
            return;
        }
        int slot = -1;
        for (int i = 0; i < enemySlots.length; i++) {
            if (enemySlots[i] == null || enemySlots[i].isGone()) {
                slot = i;
                break;
            }
        }
        if (slot < 0) {
            return;
        }
        float[] pt = bossRandomInArena(140f);
        Enemy witch = Enemy.createWitch(witchSheet, Math.round(pt[0]), Math.round(pt[1]));
        enemySlots[slot] = witch;
        respawnTimers[slot] = -1;
        // Entrance: the same SummonZombies burst the witch plays for its summons.
        summonFx.add(new SummonFx(witch.getX(), witch.getY()));
    }

    /** Picks a uniformly-random point clamped inside the collision barrier (inset by {@code inset}). */
    private float[] bossRandomInArena(float inset) {
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int i = 0; i < Arena.N; i++) {
            if (Arena.VX[i] < minX) minX = Arena.VX[i];
            if (Arena.VX[i] > maxX) maxX = Arena.VX[i];
            if (Arena.VY[i] < minY) minY = Arena.VY[i];
            if (Arena.VY[i] > maxY) maxY = Arena.VY[i];
        }
        float[] xy = {
            minX + bossRandom.nextFloat() * (maxX - minX),
            minY + bossRandom.nextFloat() * (maxY - minY),
        };
        Arena.clamp(xy, inset);
        return xy;
    }

    /** Flies the boss missiles, damaging the survivor on contact and bursting on a fuse/expiry. */
    private void updateBossMissiles(long deltaMillis) {
        if (bossMissiles.isEmpty()) {
            return;
        }
        float dt = deltaMillis / 1000f;
        java.util.Iterator<BossMissile> it = bossMissiles.iterator();
        while (it.hasNext()) {
            BossMissile m = it.next();
            m.clock += (int) deltaMillis;
            if (!missileDef.projFrames.isEmpty()) {
                m.frame = (m.clock / BOSS_MISSILE_FRAME_MS) % missileDef.projFrames.size();
            }
            m.x += m.vx * dt;
            m.y += m.vy * dt;

            boolean consumed = false;
            if (player != null && !player.isDead()
                    && dist(m.x, m.y, player.getX(), player.getY()) <= 44f) {
                player.takeDamage(m.damage);
                weaponImpacts.add(new WeaponFx(missileDef, m.x, m.y));
                consumed = true;
            } else if (m.clock >= BOSS_MISSILE_FUSE_MS) {
                weaponImpacts.add(new WeaponFx(missileDef, m.x, m.y));
                consumed = true;
            } else if (mapImage != null) {
                int pad = 80;
                if (m.x < -pad || m.y < -pad || m.x > mapImage.getWidth() + pad
                        || m.y > mapImage.getHeight() + pad) {
                    consumed = true;
                }
            }
            if (consumed) {
                it.remove();
            }
        }
    }

    /**
     * Advances the boss beams through windup → hot → fade. While hot, the beam damages the
     * survivor exactly once if they stand within its width along its length.
     */
    private void updateBossBeams(long deltaMillis) {
        if (bossBeams.isEmpty()) {
            return;
        }
        java.util.Iterator<BossBeam> it = bossBeams.iterator();
        while (it.hasNext()) {
            BossBeam b = it.next();
            b.clock += (int) deltaMillis;
            boolean hot = b.clock >= BOSS_BEAM_WINDUP_MS
                    && b.clock < BOSS_BEAM_WINDUP_MS + BOSS_BEAM_HOT_MS;
            if (hot && !b.hit && player != null && !player.isDead()) {
                float ex = b.x + (float) Math.cos(b.ang) * b.len;
                float ey = b.y + (float) Math.sin(b.ang) * b.len;
                float d = pointSegDist(player.getX(), player.getY(), b.x, b.y, ex, ey);
                if (d <= BOSS_BEAM_WIDTH * 0.5f + 22f) {
                    player.takeDamage(BOSS_BEAM_DAMAGE);
                    b.hit = true;
                }
            }
            int life = BOSS_BEAM_WINDUP_MS + BOSS_BEAM_HOT_MS + 350;
            if (b.clock >= life) {
                it.remove();
            }
        }
    }

    /** Shortest distance from point (px,py) to segment (ax,ay)-(bx,by). */
    private static float pointSegDist(float px, float py, float ax, float ay, float bx, float by) {
        float dx = bx - ax;
        float dy = by - ay;
        float len2 = dx * dx + dy * dy;
        float t = len2 > 1e-6f ? ((px - ax) * dx + (py - ay) * dy) / len2 : 0f;
        if (t < 0f) {
            t = 0f;
        } else if (t > 1f) {
            t = 1f;
        }
        float projx = ax + t * dx;
        float projy = ay + t * dy;
        return (float) Math.hypot(px - projx, py - projy);
    }

    /** Draws the boss missiles, rotated along their velocity, reusing the missile weapon's art. */
    private void drawBossMissiles(Graphics2D g2d) {
        if (bossMissiles.isEmpty() || missileDef.projFrames.isEmpty()) {
            return;
        }
        Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        for (BossMissile m : bossMissiles) {
            BufferedImage img = missileDef.projFrames.get(
                    Math.min(m.frame, missileDef.projFrames.size() - 1));
            double drawH = BOSS_MISSILE_DRAW * scale;
            double drawW = drawH * (missileDef.projAspect > 0f ? missileDef.projAspect : 1f);
            double px = offsetX + m.x * scale;
            double py = offsetY + m.y * scale;
            double ang = Math.atan2(m.vy, m.vx);
            java.awt.geom.AffineTransform old = g2d.getTransform();
            g2d.translate(px, py);
            g2d.rotate(ang);
            g2d.drawImage(img, (int) Math.round(-drawW / 2), (int) Math.round(-drawH / 2),
                    (int) Math.round(drawW), (int) Math.round(drawH), null);
            g2d.setTransform(old);
        }
        if (prev != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
        }
    }

    /**
     * Draws the boss beams as a glowing world-space line. During the windup it renders faint and
     * thin as a telegraph; once hot it widens and brightens (a layered fire-core + arcane-halo);
     * then it fades out.
     */
    private void drawBossBeams(Graphics2D g2d) {
        if (bossBeams.isEmpty()) {
            return;
        }
        Object prevAA = g2d.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON);
        java.awt.Composite oldc = g2d.getComposite();
        for (BossBeam b : bossBeams) {
            float ex = b.x + (float) Math.cos(b.ang) * b.len;
            float ey = b.y + (float) Math.sin(b.ang) * b.len;
            float sx = offsetX + b.x * (float) scale;
            float sy = offsetY + b.y * (float) scale;
            float tx = offsetX + ex * (float) scale;
            float ty = offsetY + ey * (float) scale;
            boolean hot = b.clock >= BOSS_BEAM_WINDUP_MS
                    && b.clock < BOSS_BEAM_WINDUP_MS + BOSS_BEAM_HOT_MS;
            if (b.clock < BOSS_BEAM_WINDUP_MS) {
                float g = b.clock / (float) BOSS_BEAM_WINDUP_MS;
                float w = Math.max(2f, (float) (BOSS_BEAM_WIDTH * 0.35f * g * scale));
                g2d.setComposite(java.awt.AlphaComposite.getInstance(
                        java.awt.AlphaComposite.SRC_OVER, 0.25f + 0.35f * g));
                g2d.setStroke(new java.awt.BasicStroke(w, java.awt.BasicStroke.CAP_ROUND,
                        java.awt.BasicStroke.JOIN_ROUND));
                g2d.setColor(new java.awt.Color(255, 120, 40));
                g2d.drawLine((int) sx, (int) sy, (int) tx, (int) ty);
            } else if (hot) {
                g2d.setComposite(java.awt.AlphaComposite.getInstance(
                        java.awt.AlphaComposite.SRC_OVER, 0.35f));
                g2d.setStroke(new java.awt.BasicStroke(
                        (float) (BOSS_BEAM_WIDTH * 1.5f * scale), java.awt.BasicStroke.CAP_ROUND,
                        java.awt.BasicStroke.JOIN_ROUND));
                g2d.setColor(new java.awt.Color(150, 90, 255));
                g2d.drawLine((int) sx, (int) sy, (int) tx, (int) ty);
                g2d.setComposite(java.awt.AlphaComposite.getInstance(
                        java.awt.AlphaComposite.SRC_OVER, 0.95f));
                g2d.setStroke(new java.awt.BasicStroke(
                        (float) (BOSS_BEAM_WIDTH * scale), java.awt.BasicStroke.CAP_ROUND,
                        java.awt.BasicStroke.JOIN_ROUND));
                g2d.setColor(new java.awt.Color(255, 90, 30));
                g2d.drawLine((int) sx, (int) sy, (int) tx, (int) ty);
                g2d.setStroke(new java.awt.BasicStroke(
                        (float) (BOSS_BEAM_WIDTH * 0.4f * scale), java.awt.BasicStroke.CAP_ROUND,
                        java.awt.BasicStroke.JOIN_ROUND));
                g2d.setColor(new java.awt.Color(255, 245, 210));
                g2d.drawLine((int) sx, (int) sy, (int) tx, (int) ty);
            } else {
                float g = 1f - (b.clock - (BOSS_BEAM_WINDUP_MS + BOSS_BEAM_HOT_MS)) / 350f;
                g = Math.max(0f, Math.min(1f, g));
                g2d.setComposite(java.awt.AlphaComposite.getInstance(
                        java.awt.AlphaComposite.SRC_OVER, 0.6f * g));
                g2d.setStroke(new java.awt.BasicStroke(
                        Math.max(1f, (float) (BOSS_BEAM_WIDTH * 0.6f * g * scale)),
                        java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
                g2d.setColor(new java.awt.Color(255, 150, 80));
                g2d.drawLine((int) sx, (int) sy, (int) tx, (int) ty);
            }
        }
        g2d.setComposite(oldc);
        if (prevAA != null) {
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, prevAA);
        }
    }

    /**
     * Plays the BossTeleport burst on the moving boss during a Wave Three hop. The hare sprite is
     * hidden while {@link #bossTeleportMillis} is active, so this single burst sells the teleport.
     */
    private void drawBossTeleportBurst(Graphics2D g2d) {
        if (bossTeleportMillis < 0 || bossTeleportFrames.isEmpty()) {
            return;
        }
        Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        int frameIdx = (int) ((bossTeleportMillis / BOSS_TELEPORT_FRAME_MS)
                % bossTeleportFrames.size());
        BufferedImage bf = bossTeleportFrames.get(Math.min(frameIdx, bossTeleportFrames.size() - 1));
        int bh = (int) Math.round((HARE_TARGET_MAP_H * 1.25f) * scale);
        int bw = Math.max(1, (int) Math.round(bh * (bossTeleportAspect > 0f ? bossTeleportAspect : 1f)));
        int cx = offsetX + (int) Math.round(bossX * scale);
        int groundY = offsetY + (int) Math.round(bossY * scale);
        g2d.drawImage(bf, cx - bw / 2, groundY - bh, bw, bh, null);
        if (prev != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
        }
    }

    /**
     * Fades in {@link #WITCH_SUMMON_COUNT} zombies around the witch (queued into
     * {@link #extraEnemies} so the horde director's fixed {@code enemySlots} stay clear),
     * and plays the SummonZombiesAsset burst at the witch.
     */
    private void summonZombies(Enemy witch) {
        summonFx.add(new SummonFx(witch.getX(), witch.getY()));
        if (enemySheet == null) {
            return;
        }
        for (int k = 0; k < WITCH_SUMMON_COUNT; k++) {
            // Fan the spawns slightly behind/beside the witch so they don't stack perfectly.
            float ang = (float) Math.PI + (k == 0 ? -0.7f : 0.7f);
            float sxp = witch.getX() + (float) Math.cos(ang) * 60f;
            float syp = witch.getY() + (float) Math.sin(ang) * 60f;
            Enemy z = new Enemy(enemySheet, Math.round(sxp), Math.round(syp));
            extraEnemies.add(z);
        }
    }

    /**
     * Spawns a straight projectile from the witch aimed at the player's current position.
     * The direction is locked at launch (the witch "remembers where the player was"), so
     * the player can step out of the line to dodge it.
     */
    private void fireWitchProjectile(Enemy witch) {
        if (witchProjFrames.isEmpty() || player == null) {
            return;
        }
        float dx = player.getX() - witch.getX();
        float dy = player.getY() - witch.getY();
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-3f) {
            dx = witch.isFacingLeft() ? -1f : 1f;
            dy = 0f;
            len = 1f;
        }
        float vx = (dx / len) * WITCH_PROJ_SPEED;
        float vy = (dy / len) * WITCH_PROJ_SPEED;
        witchProjectiles.add(new WitchProjectile(witch.getX(), witch.getY(), vx, vy, WITCH_PROJ_DAMAGE));
    }

    /**
     * Moves every live projectile in a straight line and resolves the outcomes:
     * <ul>
     *   <li>A reflected bolt homes on the witch and, on contact, deals its reduced
     *       damage and plays the impact burst.</li>
     *   <li>An inbound bolt is parried (only inside the tight parry window — blocking
     *       does <b>not</b> stop it) by reversing it back at the witch, otherwise it
     *       bites the player for a quarter of their health.</li>
     * </ul>
     * Bolts that leave the play area are discarded.
     */
    private void updateWitchProjectiles(long deltaMillis) {
        if (witchProjectiles.isEmpty()) {
            return;
        }
        float dt = deltaMillis / 1000f;
        java.util.Iterator<WitchProjectile> it = witchProjectiles.iterator();
        while (it.hasNext()) {
            WitchProjectile p = it.next();
            p.animClock += (int) deltaMillis;
            if (!witchProjFrames.isEmpty()) {
                p.frame = (p.animClock / WITCH_PROJ_FRAME_MS) % witchProjFrames.size();
            }

            if (p.reflected && witchRef != null && !witchRef.isDead()) {
                // Re-aim the deflected bolt at the witch so the parry usually lands.
                float rdx = witchRef.getX() - p.x;
                float rdy = witchRef.getY() - p.y;
                float rl = (float) Math.sqrt(rdx * rdx + rdy * rdy);
                if (rl > 1e-3f) {
                    p.vx = (rdx / rl) * WITCH_PROJ_SPEED;
                    p.vy = (rdy / rl) * WITCH_PROJ_SPEED;
                }
            }

            p.x += p.vx * dt;
            p.y += p.vy * dt;

            if (p.reflected) {
                if (witchRef != null && !witchRef.isDead()) {
                    if (dist(p.x, p.y, witchRef.getX(), witchRef.getY()) <= WITCH_PROJ_HIT_RADIUS) {
                        witchRef.applyDamage(p.reflectDamage, p.x, p.y);
                        impactFx.add(new ImpactFx(witchRef.getX(), witchRef.getY()));
                        it.remove();
                        continue;
                    }
                } else {
                    it.remove(); // witch gone before the bolt landed
                    continue;
                }
            } else if (player != null && !player.isDead()) {
                if (dist(p.x, p.y, player.getX(), player.getY()) <= WITCH_PROJ_HIT_RADIUS) {
                    if (player.isBlocking() && player.isInParryWindow()) {
                        // Perfect parry: deflect the bolt back at the witch. Blocking alone
                        // (the else branch below) does NOT save the player from this attack.
                        player.triggerParryFx(p.x, p.y);
                        p.reflected = true;
                        healthSparklePendingMillis = PARRY_FX_DURATION;
                        // Reverse the bolt toward the witch on THIS frame so the redirect is
                        // instant (the top-of-loop homing only re-aims from the next tick).
                        if (witchRef != null && !witchRef.isDead()) {
                            float pdx = witchRef.getX() - p.x;
                            float pdy = witchRef.getY() - p.y;
                            float pl = (float) Math.sqrt(pdx * pdx + pdy * pdy);
                            if (pl > 1e-3f) {
                                p.vx = (pdx / pl) * WITCH_PROJ_SPEED;
                                p.vy = (pdy / pl) * WITCH_PROJ_SPEED;
                            }
                        }
                        // Play the impact burst at the deflect point so the parry reads as
                        // a solid bat-back (the burst at the witch still fires on landing).
                        impactFx.add(new ImpactFx(p.x, p.y));
                    } else {
                        player.takeDamage(p.damage);
                        it.remove();
                        continue;
                    }
                }
            }

            // Cull bolts that have flown well outside the map.
            if (mapImage != null) {
                int m = 80;
                if (p.x < -m || p.y < -m || p.x > mapImage.getWidth() + m
                        || p.y > mapImage.getHeight() + m) {
                    it.remove();
                }
            }
        }
    }

    /** Advances the witch's summoned zombies (normal melee AI) and prunes vanished ones. */
    private void updateExtraEnemies(long deltaMillis) {
        java.util.Iterator<Enemy> it = extraEnemies.iterator();
        while (it.hasNext()) {
            Enemy e = it.next();
            e.update(deltaMillis, player,
                    mapImage != null ? mapImage.getWidth() : 0,
                    mapImage != null ? mapImage.getHeight() : 0);
            if (e.isGone()) {
                coins.add(new CoinPickup(e.getX(), e.getY()));
                maybeDropPowerUp(e.getX(), e.getY());
                it.remove();
            }
        }
    }

    /** Advances the cosmetic summon/impact bursts and drops finished ones. */
    private void updateWitchFx(long deltaMillis) {
        java.util.Iterator<SummonFx> si = summonFx.iterator();
        while (si.hasNext()) {
            SummonFx f = si.next();
            f.clock += (int) deltaMillis;
            int dur = Math.max(1, summonFrames.size()) * SUMMON_FRAME_MS;
            if (f.clock >= dur) {
                si.remove();
            }
        }
        java.util.Iterator<ImpactFx> ii = impactFx.iterator();
        while (ii.hasNext()) {
            ImpactFx f = ii.next();
            f.clock += (int) deltaMillis;
            int dur = Math.max(1, impactFrames.size()) * IMPACT_FRAME_MS;
            if (f.clock >= dur) {
                ii.remove();
            }
        }
    }

    /** Draws the live witch projectiles, rotated to their direction of travel. */
    private void drawWitchProjectiles(Graphics2D g2d) {
        if (witchProjectiles.isEmpty() || witchProjFrames.isEmpty()) {
            return;
        }
        Object prevInterp = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        BufferedImage img = null;
        for (WitchProjectile p : witchProjectiles) {
            img = witchProjFrames.get(Math.min(p.frame, witchProjFrames.size() - 1));
            double drawW = WITCH_PROJ_DRAW * witchProjAspect * scale;
            double drawH = WITCH_PROJ_DRAW * scale;
            double px = offsetX + p.x * scale;
            double py = offsetY + p.y * scale;
            double ang = Math.atan2(p.vy, p.vx);
            java.awt.geom.AffineTransform old = g2d.getTransform();
            g2d.translate(px, py);
            g2d.rotate(ang);
            g2d.drawImage(img, (int) Math.round(-drawW / 2), (int) Math.round(-drawH / 2),
                    (int) Math.round(drawW), (int) Math.round(drawH), null);
            g2d.setTransform(old);
        }
        if (prevInterp != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prevInterp);
        }
    }

    /** Draws the summon + impact bursts (world-space, centred on their stored points). */
    private void drawWitchFx(Graphics2D g2d) {
        if (summonFx.isEmpty() && impactFx.isEmpty()) {
            return;
        }
        Object prevInterp = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        for (SummonFx f : summonFx) {
            blitFx(g2d, summonFrames, summonAspect, SUMMON_DRAW, SUMMON_FRAME_MS,
                    f.x, f.y, f.clock);
        }
        for (ImpactFx f : impactFx) {
            blitFx(g2d, impactFrames, impactAspect, IMPACT_DRAW, IMPACT_FRAME_MS,
                    f.x, f.y, f.clock);
        }
        if (prevInterp != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prevInterp);
        }
    }

    /** One-shot blit of a frame-list animation, clamped to its last frame, centred on (x, y). */
    private void blitFx(Graphics2D g2d, java.util.List<BufferedImage> frames, float aspect,
            int drawSizeMapPx, int frameMs, float x, float y, int clockMillis) {
        if (frames.isEmpty()) {
            return;
        }
        int fi = clockMillis / frameMs;
        if (fi >= frames.size()) {
            fi = frames.size() - 1;
        }
        BufferedImage img = frames.get(fi);
        int drawW = Math.max(1, (int) Math.round(drawSizeMapPx * aspect * scale));
        int drawH = Math.max(1, (int) Math.round(drawSizeMapPx * scale));
        int sx = offsetX + (int) Math.round(x * scale) - drawW / 2;
        int sy = offsetY + (int) Math.round(y * scale) - drawH / 2;
        g2d.drawImage(img, sx, sy, drawW, drawH, null);
    }

    /** True when the offset (dx, dy) from player to target lies within a ~180° cone. */
    private static boolean isInFront(float dx, float dy, Direction facing) {
        switch (facing) {
            case DOWN:  return dy > 0f && dy >= Math.abs(dx);
            case UP:    return dy < 0f && -dy >= Math.abs(dx);
            case LEFT:  return dx < 0f && -dx >= Math.abs(dy);
            case RIGHT: return dx > 0f && dx >= Math.abs(dy);
            default:    return true;
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        int panelW = getWidth();
        int panelH = getHeight();

        // Slide transition: the title pushes DOWN and out while the world pushes DOWN
        // into view from above, so it reads as the camera rising up into the map. When
        // the slide completes, the loop hands off to the intro cinematic, which zooms in.
        if (state == GameState.TRANSITION) {
            Graphics2D tg = (Graphics2D) g.create();
            paintTransition(tg, panelW, panelH);
            tg.dispose();
            return;
        }
        // Title and its sub-views render full-frame instead of the world.
        if (state != GameState.PLAYING) {
            Graphics2D tg = (Graphics2D) g.create();
            paintTitleScreen(tg);
            tg.dispose();
            return;
        }
        if (mapImage == null) {
            return;
        }
        Graphics2D g2d = (Graphics2D) g.create();
        paintWorldScene(g2d, panelW, panelH);

        // Screen-space damage feedback: a red edge outline that flashes on each hit and a
        // redder vignette/tone as health drops. Drawn over the scene but under the HUD.
        if (player != null) {
            paintDamageVignette(g2d, panelW, panelH);
        }
        // On-death overlays. During the reanimate flow the death sequence (heart minigame)
        // owns the red wash; otherwise the classic heart-pop death screen shows.
        if (player != null) {
            if (deathPhase != DeathPhase.NONE) {
                paintDeathSequence(g2d, panelW, panelH);
            } else if (deathOverlayMillis > 0) {
                paintDeathScreen(g2d, panelW, panelH);
            }
        }

        // Health bar HUD (top-right, padded). Drawn above the red overlays so it stays
        // legible, but the vignette still tints the scene around it.
        if (player != null) {
            paintHealthBar(g2d, panelW);
            paintHudIndicators(g2d, panelW);
        }
        // Wave Three boss health bar (top-centre), drawn over the scene but under the wave
        // overlay/dialogue so the banner reveal reads first.
        paintBossHealthBar(g2d, panelW);
        // Transient white control hints (post-intro, post-power-up), bottom of screen.
        if (introHintMillis > 0) {
            paintTextHint(g2d, "PRESS 'E' TO ATTACK, 'F' TO BLOCK/PARRY.",
                    panelW, panelH - 110, 3, introHintMillis);
        }
        if (targetHintMillis > 0) {
            paintTextHint(g2d, "CLICK AN ENEMY TO LOCK-ON TARGET.",
                    panelW, panelH - 110, 3, targetHintMillis);
        }

        if (showCoords) {
            paintCoordOverlay(g2d, panelW, panelH);
        }
        // Dialogue/chat box (portrait + wavy 8-bit text) on top of the HUD.
        paintDialogueBox(g2d, panelW, panelH);
        // SKIP control during the intro dialogue cinematic (same theme as title buttons).
        paintSkipButton(g2d, panelW, panelH);
        // Wave One title card + countdown (drawn above everything, centred top).
        paintWaveOverlay(g2d, panelW, panelH);
        // Wave-skip buttons (WAVE 1/2/3) during an active wave, bottom-centre row.
        paintWaveSkipButtons(g2d, panelW, panelH);
        // Power-Up weapon-choice overlay (centred reveal + Accept/Deny), topmost.
        paintPowerUpOverlay(g2d, panelW, panelH);
        // Victory fade: after the boss's last words the world fades to black (the
        // same wash the power-up screen uses) before the victory screen takes over.
        if (victoryFadeStarted) {
            int a = fadeAlpha(victoryFadeMillis, VICTORY_FADE_MS);
            g2d.setColor(new java.awt.Color(0, 0, 0, a));
            g2d.fillRect(0, 0, panelW, panelH);
        }
        g2d.dispose();
    }

    /**
     * Centred white pixel-text toast that fades in/out over its first and last 300 ms.
     * Used for the post-intro control hint and the post-power-up lock-on hint.
     */
    private void paintTextHint(Graphics2D g2d, String s, int panelW, int top, int cell,
                               long remainingMs) {
        if (remainingMs <= 0) {
            return;
        }
        long elapsed = 8000 - remainingMs;
        float a = Math.min(1f, (float) Math.min(elapsed, remainingMs) / 300f);
        int w = s.length() * 6 * cell - cell;
        drawPixelText(g2d, s, (panelW - w) / 2, top, cell,
                new java.awt.Color(255, 255, 255, (int) Math.round(255 * a)), 0, false, 0, 0);
    }

    /**
     * Draws the themed SKIP button in the bottom-right while the intro dialogue cinematic
     * is running (not during the death flow). Clicking it jumps straight to the moment
     * just before the screen shake ({@link #finishIntroDialogue}).
     */
    private void paintSkipButton(Graphics2D g2d, int panelW, int panelH) {
        if (!(dialogueActive && dialogueTriggered && !controlsEnabled
                && deathPhase == DeathPhase.NONE)) {
            skipButtonRect = new java.awt.Rectangle();
            return;
        }
        int w = 150;
        int h = 44;
        int margin = 22;
        skipButtonRect = new java.awt.Rectangle(panelW - margin - w, panelH - margin - h, w, h);
        paintPixelButton(g2d, skipButtonRect, "SKIP", 255, false);
    }

    /**
     * Draws the three wave-skip buttons (WAVE 1 / WAVE 2 / WAVE 3) as a small, centred row
     * at the bottom of the screen. They are shown ONLY while a wave is active (Waves One,
     * Two and Three) and hidden during the intro cinematic, the death→reanimate flow, and
     * the victory fade — so they never overlap the top-centre wave banner / countdown / boss
     * bar. Clicking one jumps the run straight to the beginning of that wave.
     */
    private void paintWaveSkipButtons(Graphics2D g2d, int panelW, int panelH) {
        // Hidden while any dialogue line is on screen (the dialogue box anchors to the
        // bottom-centre, which is exactly where this row sits, so they would overlap).
        boolean show = waveNumber >= 1 && waveNumber <= 3
                && deathPhase == DeathPhase.NONE && !victoryFadeStarted && !dialogueActive;
        if (!show) {
            waveSkip1Rect = new java.awt.Rectangle();
            waveSkip2Rect = new java.awt.Rectangle();
            waveSkip3Rect = new java.awt.Rectangle();
            return;
        }
        int bw = 96, bh = 32, gap = 14;
        int totalW = bw * 3 + gap * 2;
        int startX = (panelW - totalW) / 2;
        int y = panelH - bh - 30;
        waveSkip1Rect = new java.awt.Rectangle(startX, y, bw, bh);
        waveSkip2Rect = new java.awt.Rectangle(startX + bw + gap, y, bw, bh);
        waveSkip3Rect = new java.awt.Rectangle(startX + 2 * (bw + gap), y, bw, bh);
        paintPixelButton(g2d, waveSkip1Rect, "WAVE 1", 255, false, 2);
        paintPixelButton(g2d, waveSkip2Rect, "WAVE 2", 255, false, 2);
        paintPixelButton(g2d, waveSkip3Rect, "WAVE 3", 255, false, 2);
    }

    /**
     * Draws the world (map, survivor, zombies, blood, FX, coins) with the cinematic
     * camera transform applied. Shared by the {@link GameState#PLAYING} frame and the
     * {@link #paintTransition} slide, so the exact same scene comes into view.
     */
    private void paintWorldScene(Graphics2D g2d, int panelW, int panelH) {
        // While the cinematic camera is zoomed in, scale with NEAREST_NEIGHBOR so the
        // pixel-art map and sprites stay crisp and blocky instead of blurring; when at
        // (or near) the fit-to-panel view, keep smooth BILINEAR downscaling.
        Object interpHint = camZoom > 1.02
                ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
                : RenderingHints.VALUE_INTERPOLATION_BILINEAR;
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interpHint);
        g2d.setRenderingHint(RenderingHints.KEY_RENDERING,
                RenderingHints.VALUE_RENDER_QUALITY);

        int imgW = mapImage.getWidth();
        int imgH = mapImage.getHeight();

        // Base transform: scale to fit while preserving aspect ratio. The cinematic
        // camera multiplies that by camZoom and re-centres the view on (camX, camY),
        // clamping the focus so a zoomed-in view never scrolls past the map edges.
        double fitScale = Math.min((double) panelW / imgW, (double) panelH / imgH);
        scale = fitScale * camZoom;
        int drawW = (int) Math.round(imgW * scale);
        int drawH = (int) Math.round(imgH * scale);
        double viewW = panelW / scale;
        double viewH = panelH / scale;
        double cx = viewW < imgW
                ? Math.max(viewW / 2, Math.min(imgW - viewW / 2, camX))
                : imgW / 2.0;
        double cy = viewH < imgH
                ? Math.max(viewH / 2, Math.min(imgH - viewH / 2, camY))
                : imgH / 2.0;
        // The Wave One shake nudges only the world transform (not the HUD/overlays), so
        // the scene rattles while the title card holds.
        offsetX = (int) Math.round(panelW / 2.0 - cx * scale) + shakeX;
        offsetY = (int) Math.round(panelH / 2.0 - cy * scale) + shakeY;

        g2d.drawImage(mapImage, offsetX, offsetY, drawW, drawH, null);
        // Draw zombies that are NOT mid-swing first (behind the player), then the
        // player, then any swinging zombies on top so their attack reads clearly
        // instead of being hidden behind the survivor's sprite. With multiple live
        // zombies, each is layered by its own attacking state.
        for (Enemy enemy : enemySlots) {
            if (enemy != null && !enemy.isAttacking()) {
                enemy.draw(g2d, scale, offsetX, offsetY);
            }
        }
        for (Enemy enemy : extraEnemies) {
            if (enemy != null && !enemy.isAttacking()) {
                enemy.draw(g2d, scale, offsetX, offsetY);
            }
        }
        // Summon burst fades in behind the survivor so the zombies emerge from it.
        drawWitchFx(g2d);
        if (player != null) {
            player.draw(g2d, scale, offsetX, offsetY);
        }
        for (Enemy enemy : enemySlots) {
            if (enemy != null && enemy.isAttacking()) {
                enemy.draw(g2d, scale, offsetX, offsetY);
            }
        }
        for (Enemy enemy : extraEnemies) {
            if (enemy != null && enemy.isAttacking()) {
                enemy.draw(g2d, scale, offsetX, offsetY);
            }
        }
        // Wave One finale: the Harebinger dropped on the field (the ??? made flesh), drawn
        // in world space over the (now-empty) horde so it tracks the camera zoom/pan.
        // Depth-sorted against the survivor by world Y so neither sprite hides the
        // other — the one lower on the map (closer to the camera) draws on top. The
        // hare draws AFTER the survivor's pass, so when the survivor is the closer
        // sprite she is redrawn on top of the hare.
        if (hareSpawned) {
            paintFinaleHare(g2d);
            if (player != null && player.getY() > bossY) {
                // Survivor is in front of the hare — draw her over it.
                player.draw(g2d, scale, offsetX, offsetY);
            }
        }
        // Wave Three boss FX: the teleport burst during a hop, the arcane beams, the missiles,
        // and the claw / meteor attack sequences.
        if (bossActive) {
            drawBossTeleportBurst(g2d);
            drawBossBeams(g2d);
            drawBossMissiles(g2d);
            drawBossClawFx(g2d);
            drawBossMeteorFx(g2d);
        }
        // Blood spray sits on top of everything so it reads as foreground gore.
        for (Enemy enemy : enemySlots) {
            if (enemy != null) {
                enemy.drawBlood(g2d, scale, offsetX, offsetY);
            }
        }
        for (Enemy enemy : extraEnemies) {
            if (enemy != null) {
                enemy.drawBlood(g2d, scale, offsetX, offsetY);
            }
        }
        // Witch projectiles fly over the sprites; impact burst sits on top of them.
        drawWitchProjectiles(g2d);
        // Accepted-weapon shots fly over sprites and their impact bursts land on top.
        drawWeaponShots(g2d);
        drawWeaponImpacts(g2d);
        // Reflective block FX draws on top so the deflection flash reads as a highlight.
        if (player != null) {
            player.drawBlockFx(g2d, scale, offsetX, offsetY);
        }
        // Post-parry health sparkle rides the survivor (world-space, so it follows them).
        paintHealthSparkle(g2d);
        // Heavenly halo floats above the survivor's head after the heart minigame is done.
        paintHalo(g2d);
        // Reanimation burst plays over the survivor as they come back to life.
        paintRespawnFx(g2d);
        // Speech bubble floats above the survivor's head while they talk.
        paintCommunicationBubble(g2d);
        // Accepted-power-up buff gif rides beside the survivor's head for the buff duration.
        paintBuffFx(g2d);
        // TargetAsset reticle marks the enemy locked onto for the accepted power-up's duration.
        paintTargetReticle(g2d);
        // Coin pickups lie on the floor: drawn over the scene, under the FX/HUD.
        drawCoins(g2d);
        // Power-ups (idle on the ground + the one flying into the player) sit with coins.
        drawPowerUps(g2d);
    }

    /**
     * Strokes the {@link Arena} boundary as a faint, glowing line in world space so the
     * player can see the edge of the walkable region. Maps each arena vertex through the
     * current camera transform (screen = offset + map * scale) before drawing.
     */
    private void paintArenaBorder(Graphics2D g2d) {
        int n = Arena.N;
        int[] sx = new int[n];
        int[] sy = new int[n];
        for (int i = 0; i < n; i++) {
            sx[i] = offsetX + (int) Math.round(Arena.VX[i] * scale);
            sy[i] = offsetY + (int) Math.round(Arena.VY[i] * scale);
        }
        Object prevAA = g2d.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON);
        // Soft outer glow then a crisp inner line, both cool-blue to read as a force edge.
        g2d.setColor(new java.awt.Color(90, 200, 255, 60));
        g2d.setStroke(new java.awt.BasicStroke(Math.max(3f, 6f * (float) scale)));
        g2d.drawPolygon(sx, sy, n);
        g2d.setColor(new java.awt.Color(150, 230, 255, 150));
        g2d.setStroke(new java.awt.BasicStroke(Math.max(1f, 2f * (float) scale)));
        g2d.drawPolygon(sx, sy, n);
        if (prevAA != null) {
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, prevAA);
        }
    }

    /**
     * Vertical push from title to world: both panels travel DOWNWARD together
     * (title exits off the bottom, world enters from the top) so the viewport reads
     * as moving UP into the map. The world is shown wide (camZoom == 1); the intro
     * cinematic eases the zoom-in once {@code TRANSITION_MS} elapses.
     */
    private void paintTransition(Graphics2D g2d, int panelW, int panelH) {
        g2d.setColor(new java.awt.Color(7, 8, 14));
        g2d.fillRect(0, 0, panelW, panelH);

        float p = Math.min(1f, transitionMillis / (float) TRANSITION_MS);
        float e = p * p * (3f - 2f * p);          // smoothstep: ease in and out
        int slide = Math.round(panelH * e);

        // World slides down into view from above.
        Graphics2D wg = (Graphics2D) g2d.create();
        wg.translate(0, slide - panelH);
        paintWorldScene(wg, panelW, panelH);
        wg.dispose();

        // Title slides down and out below it (frozen: titleMillis no longer advances).
        Graphics2D tg = (Graphics2D) g2d.create();
        tg.translate(0, slide);
        paintTitleMain(tg, panelW, panelH);
        tg.dispose();
    }

    /**
     * Draws the Wave One title card: first a big continuous-wave "Wave One: The
     * Apocalypse" banner, then a cross-fade into a smaller, centred 45 s countdown with
     * a looping hourglass immediately to its left. All text uses the same 8-bit pixel
     * font as the dialogue. The banner waves for its whole hold; the countdown waves
     * once on reveal then settles flat.
     */
    private void paintWaveOverlay(Graphics2D g2d, int panelW, int panelH) {
        if (!waveOverlayActive) {
            return;
        }
        long t = waveOverlayMillis;

        // ----- Banner phase (continuous wave, centred top) -----
        if (t < WAVE_BANNER_MS) {
            float a = (int) Math.min(1f, t / (float) WAVE_FADE_MS)
                    * Math.min(1f, (WAVE_BANNER_MS - t) / (float) WAVE_FADE_MS);
            if (a > 0f) {
                int cell = WAVE_COUNT_CELL; // same font size as the countdown timer
                int charAdv = 6 * cell;
                int maxW = Math.min(panelW - 40, 900);
                java.util.List<String> lines = wrapPixelText(waveBannerText, maxW, charAdv);
                int lineH = 8 * cell;
                // Anchor the banner to map pixel (939, 233), centred on it.
                // offsetX/Y already include shakeX/shakeY so the banner rattles with
                // the world during the impact burst.
                int centerX = (int) Math.round(offsetX + 939 * scale);
                int centerY = (int) Math.round(offsetY + 233 * scale);
                int blockTop = centerY - (lines.size() * lineH) / 2;
                float seconds = t / 1000f;
                float amp = cell * 1.15f; // continuous, never settles
                java.awt.Color col = new java.awt.Color(220, 40, 40, (int) (255 * a)); // red
                for (int li = 0; li < lines.size(); li++) {
                    String seg = lines.get(li);
                    int lineW = seg.length() * charAdv - cell;
                    int lineX = centerX - lineW / 2;
                    drawPixelTextWavy(g2d, seg, lineX, blockTop + li * lineH, cell,
                            col, seg.length(), seconds, li, amp);
                }
            }
        }

        // ----- Countdown phase (one-shot wave, hourglass on the left) -----
        // Wave Three has no countdown timer (the boss health bar replaces it), so the timer
        // is only painted for Waves One and Two.
        long cd = t - WAVE_BANNER_MS;
        if (waveNumber < 3 && cd >= 0 && cd <= waveCountdownMs + WAVE_FADE_MS) {
            float a = Math.min(1f, cd / (float) WAVE_FADE_MS)
                    * Math.min(1f, (waveCountdownMs + WAVE_FADE_MS - cd) / (float) WAVE_FADE_MS);
            if (a > 0f) {
                int cell = WAVE_COUNT_CELL;
                int charAdv = 6 * cell;
                int remaining = (int) Math.max(0, Math.ceil((waveCountdownMs - cd) / 1000.0));
                // Long waves (>= 1 min) read as M:SS (e.g. Wave Two's 1:30); shorter ones
                // (Wave One's 45 s) stay as a plain second count.
                String txt;
                if (waveCountdownMs >= 60000) {
                    txt = (remaining / 60) + ":" + String.format("%02d", remaining % 60);
                } else {
                    txt = Integer.toString(remaining);
                }
                int cdW = txt.length() * charAdv - cell;
                int gap = 16;
                int groupW = HOURGLASS_DRAW + gap + cdW;
                // Same map anchor as the banner: (947, 81), top-centre of the map.
                int centerX = (int) Math.round(offsetX + 947 * scale);
                int centerY = (int) Math.round(offsetY + 81 * scale);
                int startX = centerX - groupW / 2;

                // One-shot wave: full at reveal, damps to flat over WAVE_SETTLE_MS.
                float settle = Math.min(1f, cd / (float) WAVE_SETTLE_MS);
                float amp = cell * (1f - settle);
                float seconds = cd / 1000f;
                java.awt.Color col = new java.awt.Color(255, 255, 255, (int) (255 * a)); // white
                int glyphH = 7 * cell;
                int textTop = centerY - glyphH / 2;
                drawPixelTextWavy(g2d, txt, startX + HOURGLASS_DRAW + gap, textTop, cell,
                        col, txt.length(), seconds, 0, amp);

                // Looping hourglass immediately to the left, vertically centred.
                if (!hourglassFrames.isEmpty()) {
                    Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
                    g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                            RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                    int frame = (int) ((cd / HOURGLASS_MS) % hourglassFrames.size());
                    int hgX = startX;
                    int hgY = centerY - HOURGLASS_DRAW / 2;
                    // Apply the same fade to the sprite via a translucent copy.
                    if (a >= 0.999f) {
                        g2d.drawImage(hourglassFrames.get(frame), hgX, hgY,
                                HOURGLASS_DRAW, HOURGLASS_DRAW, null);
                    } else {
                        java.awt.image.RescaleOp op = new java.awt.image.RescaleOp(
                                new float[] { 1f, 1f, 1f, a }, new float[] { 0f, 0f, 0f, 0f }, null);
                        g2d.drawImage(op.filter(hourglassFrames.get(frame), null),
                                hgX, hgY, HOURGLASS_DRAW, HOURGLASS_DRAW, null);
                    }
                    if (prev != null) {
                        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
                    }
                }
            }
        }
    }

    /**
     * Draws the player's health bar in the top-right corner, padded away from the exact
     * edge by {@link #HEALTH_BAR_PAD}. Three plain-asset layers are composited: the empty
     * track (under), the red fill clipped to the current health ratio, and the frame
     * (over). The red fill's width is proportional to {@code player.getHealthRatio()} so
     * it shrinks from full to empty as the survivor takes damage.
     */
    private void paintHealthBar(Graphics2D g2d, int panelW) {
        if (barUnder == null || barFill == null || barOver == null) {
            return;
        }
        // Scale the native 256x40 / 240x24 assets down to a compact widget.
        final float s = HEALTH_BAR_SCALE;
        final int trackW = Math.round(barUnder.getWidth() * s);
        final int trackH = Math.round(barUnder.getHeight() * s);
        // The fill sits inset inside the frame; scale that inset too.
        final int inset = Math.round(((barUnder.getWidth() - barFill.getWidth()) / 2f) * s);
        final int insetY = Math.round(((barUnder.getHeight() - barFill.getHeight()) / 2f) * s);
        final int fillH = Math.round(barFill.getHeight() * s);
        final int fillFullW = Math.round(barFill.getWidth() * s);

        int barX = panelW - HEALTH_BAR_PAD - trackW;
        int barY = HEALTH_BAR_PAD;
        if (barX < HEALTH_BAR_PAD) {
            barX = HEALTH_BAR_PAD; // panel too narrow: pin to the left padding instead
        }

        Object prevInterp = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);

        // Empty track: solid black so the background matches the dark frame edges.
        java.awt.Color prevBg = g2d.getColor();
        g2d.setColor(java.awt.Color.BLACK);
        g2d.fillRect(barX, barY, trackW, trackH);
        g2d.setColor(prevBg);

        // Red fill, clipped on the right to the health ratio (0..1).
        float ratio = Math.max(0f, Math.min(1f, player.getHealthRatio()));
        int fillW = Math.round(fillFullW * ratio);
        if (fillW > 0) {
            java.awt.Shape oldClip = g2d.getClip();
            g2d.clip(new java.awt.Rectangle(barX + inset, barY + insetY, fillW, fillH));
            g2d.drawImage(barFill, barX + inset, barY + insetY, fillFullW, fillH, null);
            g2d.setClip(oldClip);
        }

        // Frame on top.
        g2d.drawImage(barOver, barX, barY, trackW, trackH, null);

        if (prevInterp != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prevInterp);
        }
    }

    /**
     * Enables multi-spawn zombie waves: keeps a LIVE zombie at EVERY spawn point at once.
     * Builds one slot per entry of {@code spawns} (each an int[]{x,y} in map px) and
     * immediately fills all of them, so the whole set of points is occupied from the
     * start. When a zombie dies its slot empties and, after {@link #ENEMY_RESPAWN_DELAY}
     * ms, a fresh zombie drops back in at that SAME point - so every point stays active
     * independently rather than a single zombie cycling between them.
     */
    public void setRespawnEnemy(SpriteSheet sheet, int[][] spawns) {
        this.enemySheet = sheet;
        if (spawns == null || spawns.length == 0) {
            return;
        }
        this.enemySpawns = spawns;
        this.enemySlots = new Enemy[spawns.length];
        this.respawnTimers = new int[spawns.length];
        // Time-based director state, armed when the player takes control.
        this.waveKills = 0;
        this.waveElapsedMillis = 0;
        this.waveSpawnTimerMillis = WAVE_SPAWN_EVERY_MS; // first director spawn is a full beat out
        this.waveSpawnCursor = 0;
        // Deferred by design: the intro cinematic drops a zombie on the ZOMBIE line and the
        // scripted opening pair releases when the player takes control; from there the
        // director ({@link #updateWaveSpawns}) paces new spawns. -2 marks a free slot.
        for (int i = 0; i < spawns.length; i++) {
            respawnTimers[i] = -2;
        }
    }

    /** Number of zombies currently alive. */
    private int liveEnemyCount() {
        int n = 0;
        for (Enemy e : enemySlots) {
            if (e != null) {
                n++;
            }
        }
        return n;
    }

    /**
     * Places one zombie into the next free spawn point (round-robin from
     * {@link #waveSpawnCursor} so they spread out). The director fires this on a fixed
     * interval regardless of how many zombies are already alive, so the horde keeps
     * building until every spawn point is occupied (only then does a beat have no free
     * slot to drop into).
     */
    private void spawnZombie() {
        int n = enemySlots.length;
        for (int k = 0; k < n; k++) {
            int i = (waveSpawnCursor + k) % n;
            if (enemySlots[i] == null) {
                int[] s = enemySpawns[i];
                enemySlots[i] = new Enemy(enemySheet, s[0], s[1]);
                respawnTimers[i] = -1;
                waveSpawnCursor = (i + 1) % n;
                return;
            }
        }
    }

    /**
     * Wave horde director. Stands down until the scripted opening pair (the first two
     * zombies) is dead; from that moment it drops a random batch of
     * {@link #WAVE_SPAWN_MIN}..{@link #WAVE_SPAWN_MAX} (1-3) zombies every
     * {@link #WAVE_SPAWN_EVERY_MS} (4 s) into the spawn locations (each fills a free
     * point, so the two main points stay the active drops).
     */
    private void updateWaveSpawns(long deltaMillis) {
        // Stand down while a scripted cutscene plays so the field stays calm for the beat.
        if (enemySheet == null || scriptedDialogue) {
            return;
        }
        // Wave Two is the witch's stage: the timed horde director is OFF. The only zombies
        // that appear are the pair the witch summons via its attack (handled elsewhere), so
        // the field must not keep auto-refilling with spawned zombies after Wave One ends.
        if (waveNumber >= 2) {
            return;
        }
        // Gate: the timed horde only begins once BOTH opening zombies are cleared.
        if (!waveDirectorArmed) {
            if (waveKills < WAVE_INTRO_PAIR_KILLS) {
                return;
            }
            waveDirectorArmed = true;
            waveSpawnTimerMillis = 0; // first horde beat is a full WAVE_SPAWN_EVERY_MS out
        }
        waveSpawnTimerMillis += (int) deltaMillis;

        while (waveSpawnTimerMillis >= WAVE_SPAWN_EVERY_MS) {
            waveSpawnTimerMillis -= WAVE_SPAWN_EVERY_MS;
            int batch = WAVE_SPAWN_MIN
                    + waveRandom.nextInt(WAVE_SPAWN_MAX - WAVE_SPAWN_MIN + 1);
            for (int c = 0; c < batch; c++) {
                spawnZombie();
            }
        }
    }

    /**
     * Drives the post-parry health reward. After {@link #PARRY_FX_DURATION} ms (so the
     * star burst clears first) a {@link #HEALTH_SPARKLE_MS} sparkle begins riding the
     * survivor; health is added in proportion to the elapsed sparkle time so the bar
     * visibly climbs for the whole duration of the effect. All state is single-writer on
     * the loop thread; the draw happens in {@link #paintHealthSparkle}.
     */
    private void updateHealthSparkle(long deltaMillis) {
        if (player == null || player.isDead()) {
            healthSparkleMillis = 0;
            healthSparklePendingMillis = 0;
            return;
        }
        if (healthSparkleMillis <= 0) {
            if (healthSparklePendingMillis > 0) {
                healthSparklePendingMillis -= (int) deltaMillis;
                if (healthSparklePendingMillis <= 0) {
                    healthSparklePendingMillis = 0;
                    healthSparkleMillis = HEALTH_SPARKLE_MS;
                    healthSparkleHealed = 0;
                }
            }
            return;
        }
        healthSparkleMillis -= (int) deltaMillis;
        int elapsed = HEALTH_SPARKLE_MS - Math.max(0, healthSparkleMillis);
        int target = (int) Math.round(HEALTH_SPARKLE_HEAL * (elapsed / (float) HEALTH_SPARKLE_MS));
        int toAdd = target - healthSparkleHealed;
        if (toAdd > 0) {
            player.addHeal(toAdd);
            healthSparkleHealed = target;
        }
        if (healthSparkleMillis <= 0) {
            healthSparkleMillis = 0;
            // Ensure the full reward lands even if rounding left a point or two out.
            int remainder = HEALTH_SPARKLE_HEAL - healthSparkleHealed;
            if (remainder > 0) {
                player.addHeal(remainder);
                healthSparkleHealed = HEALTH_SPARKLE_HEAL;
            }
        }
    }

    /**
     * Draws the looping HealthAsset sparkle centred on the survivor (world-space, so it
     * moves with them) while the parry heal is in progress. Fades out over the last
     * quarter of the effect.
     */
    private void paintHealthSparkle(Graphics2D g2d) {
        if (healthSparkleMillis <= 0 || player == null || healthSparkleFrames.isEmpty()) {
            return;
        }
        int elapsed = HEALTH_SPARKLE_MS - healthSparkleMillis;
        int frame = (int) ((elapsed / HEALTH_SPARKLE_FRAME_MS) % healthSparkleFrames.size());
        // Size the ring relative to the survivor and keep it undistorted (tiles 46x48):
        // the height drives the width via the aspect.
        int base = Math.max(1, (int) Math.round(player.getSpriteSize() * scale));
        int h = Math.max(1, Math.round(base * HEALTH_SPARKLE_COVER));
        int w = Math.max(1, Math.round(h * healthSparkleAspect));
        // Halo placement: centre the ring horizontally on the survivor and float it so its
        // middle sits just above the crown of the head (top of the sprite), like a halo.
        int pcx = offsetX + (int) Math.round(player.getX() * scale);
        int pcy = offsetY + (int) Math.round(player.getY() * scale);
        int headTop = pcy - base / 2;
        int px = pcx - w / 2;
        int py = headTop - h / 2;
        Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        // Fade out over the final 25% of the sparkle.
        float fade = Math.min(1f, healthSparkleMillis / (HEALTH_SPARKLE_MS * 0.25f));
        BufferedImage img = healthSparkleFrames.get(frame);
        if (fade >= 0.999f) {
            g2d.drawImage(img, px, py, w, h, null);
        } else {
            java.awt.image.RescaleOp op = new java.awt.image.RescaleOp(
                    new float[] { 1f, 1f, 1f, fade }, new float[] { 0f, 0f, 0f, 0f }, null);
            g2d.drawImage(op.filter(img, null), px, py, w, h, null);
        }
        if (prev != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
        }
    }

    /**
     * Draws the looping heavenly halo (the {@code HealthAsset} ring) floating just above
     * the survivor's crown while {@link #haloActive}. Ignited the instant the heart
     * minigame is completed and held for {@link #HALO_LINGER_MS} after control returns.
     * The ring is scaled to the survivor's sprite and positioned so its centre sits a
     * little above the top of the head (so the halo reads as hovering over, not on, them).
     */
    private void paintHalo(Graphics2D g2d) {
        if (!haloActive || player == null || healthSparkleFrames.isEmpty()) {
            return;
        }
        int frame = (int) ((haloMillis / HEALTH_SPARKLE_FRAME_MS) % healthSparkleFrames.size());
        int base = Math.max(1, (int) Math.round(player.getSpriteSize() * scale));
        int h = Math.max(1, Math.round(base * HALO_COVER));
        int w = Math.max(1, Math.round(h * healthSparkleAspect));
        int pcx = offsetX + (int) Math.round(player.getX() * scale);
        int headTop = offsetY + (int) Math.round(player.getY() * scale) - base / 2;
        int px = pcx - w / 2;
        // Lift the ring so its lower edge clears the crown of the head.
        int py = headTop - (int) Math.round(h * HALO_HEAD_GAP);
        Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        BufferedImage img = healthSparkleFrames.get(frame);
        g2d.drawImage(img, px, py, w, h, null);
        if (prev != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
        }
    }

    /**
     * Floats the looping BuffAsset gif literally side-by-side with the survivor's head
     * (world-space, so it tracks them as they move) for the whole duration of the accepted
     * power-up buff. Anchored to the head's vertical centre and placed just off its right edge
     * with a tiny gap so it never overlaps the head. Fades in over {@link #POWERUP_BUFF_FADE_MS}.
     */
    private void paintBuffFx(Graphics2D g2d) {
        if (!buffActive || player == null || buffFrames.isEmpty()) {
            return;
        }
        int frame = (int) ((buffClockMs / (long) BUFF_FRAME_MS) % buffFrames.size());
        int base = Math.max(1, (int) Math.round(player.getSpriteSize() * scale));
        int h = Math.max(1, (int) Math.round(base * 0.30));
        int w = Math.max(1, Math.round(h * (buffAspect > 0f ? buffAspect : 1f)));
        int gap = Math.max(2, (int) Math.round(base * 0.03));
        int pcx = offsetX + (int) Math.round(player.getX() * scale);
        int pcy = offsetY + (int) Math.round(player.getY() * scale);
        // The head occupies the top of the sprite; align the gif to its vertical centre and
        // place it right at the head's edge so it reads as literally beside the head.
        int headCenterY = pcy - Math.round(base * 0.30f);
        int headHalf = Math.round(base * 0.20f);
        int px = pcx + headHalf + gap;
        int py = headCenterY - h / 2;
        Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        BufferedImage img = buffFrames.get(frame);
        float fade = clamp01(buffClockMs / (float) POWERUP_BUFF_FADE_MS);
        if (fade >= 0.999f) {
            g2d.drawImage(img, px, py, w, h, null);
        } else {
            java.awt.image.RescaleOp op = new java.awt.image.RescaleOp(
                    new float[] { 1f, 1f, 1f, fade }, new float[] { 0f, 0f, 0f, 0f }, null);
            g2d.drawImage(op.filter(img, null), px, py, w, h, null);
        }
        if (prev != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
        }
    }

    /**
     * Advances the speech-bubble and respawn-burst overlay clocks. The communication
     * bubble loops whenever the survivor is the active dialogue speaker; the respawn
     * burst counts down its one-shot playback. Both tick every frame (even during the
     * frozen death→reanimate window) so the welcome-back effects animate.
     */
    private void updateOverlaysFx(long deltaMillis) {
        // Boss health bar: its fade-in reveal clock ticks for the whole wave once armed.
        if (bossBarActive) {
            bossBarMillis += deltaMillis;
        }
        // Speech bubble: active only while the SURVIVOR is the one talking on-screen.
        boolean talking = isSurvivorTalking();
        if (talking) {
            // Restart the loop each time the survivor begins a new line.
            if (!communicationWasActive) {
                communicationClockMillis = 0;
            }
            communicationClockMillis += (int) deltaMillis;
        }
        communicationWasActive = talking;

        // Heavenly halo: ignited the instant the heart minigame completes (see
        // updateDeathSequence) and rides the survivor through the revive. Once control
        // returns (deathPhase -> NONE) it holds for HALO_LINGER_MS, then switches off.
        if (haloActive) {
            haloMillis += (int) deltaMillis;
            if (haloLingerMillis > 0) {
                haloLingerMillis -= (int) deltaMillis;
                if (haloLingerMillis <= 0) {
                    haloLingerMillis = 0;
                    haloActive = false;
                }
            }
        }

        // Respawn burst: once the welcome-back dialogue has faded, hold for a second, then
        // play the (now longer) heavenly reanimation burst.
        if (respawnQueued && !dialogueActive) {
            respawnQueued = false;
            respawnPendingMillis = RESPAWN_DIALOGUE_GAP_MS;
        }
        if (respawnPendingMillis > 0) {
            respawnPendingMillis -= (int) deltaMillis;
            if (respawnPendingMillis <= 0) {
                respawnPendingMillis = 0;
                respawnMillis = RESPAWN_ANIM_MS;
            }
        } else if (respawnMillis > 0) {
            respawnMillis -= (int) deltaMillis;
            if (respawnMillis < 0) {
                respawnMillis = 0;
            }
        }
    }

    /**
     * True when a dialogue is showing and its current line is spoken by the survivor
     * (the {@code "SURVIVOR"} label), so the speech bubble should float overhead.
     */
    private boolean isSurvivorTalking() {
        if (!dialogueActive || player == null || player.isDead()) {
            return false;
        }
        String[][] script = dialogueScript;
        int idx = dialogueIndex;
        return script != null && idx >= 0 && idx < script.length
                && "SURVIVOR".equals(script[idx][0]);
    }

    /**
     * Draws the looping CommunicationAsset speech bubble just above the survivor's head
     * (world-space) while they talk. Uses the same camera transform as the sprites so the
     * bubble tracks the survivor and the screen shake.
     */
    private void paintCommunicationBubble(Graphics2D g2d) {
        if (!isSurvivorTalking() || communicationFrames.isEmpty()) {
            return;
        }
        int frame = (int) ((communicationClockMillis / OVERLAY_FRAME_MS) % communicationFrames.size());
        int h = Math.max(1, (int) Math.round(36 * 1.4 * scale));
        int w = h; // tiles are square 36x36
        int pcx = offsetX + (int) Math.round(player.getX() * scale);
        int pcy = offsetY + (int) Math.round(player.getY() * scale);
        int px = pcx - w / 2;
        int py = pcy - h - (int) Math.round(58 * scale); // float above the head
        Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g2d.drawImage(communicationFrames.get(frame), px, py, w, h, null);
        if (prev != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
        }
    }

    /**
     * Draws the one-shot RespawnAsset reanimation burst centred on the survivor
     * (world-space) during the welcome-back beat, fading over its final third.
     */
    private void paintRespawnFx(Graphics2D g2d) {
        if (respawnMillis <= 0 || player == null || respawnFrames.isEmpty()) {
            return;
        }
        int elapsed = RESPAWN_ANIM_MS - respawnMillis;
        int frame = Math.min(respawnFrames.size() - 1,
                (int) ((elapsed / (float) RESPAWN_ANIM_MS) * respawnFrames.size()));
        int h = Math.max(1, (int) Math.round(88 * scale));
        int w = Math.max(1, Math.round(h * respawnAspect));
        int px = offsetX + (int) Math.round(player.getX() * scale) - w / 2;
        int py = offsetY + (int) Math.round(player.getY() * scale) - h / 2;
        Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        float fade = Math.min(1f, respawnMillis / (RESPAWN_ANIM_MS * 0.34f));
        BufferedImage img = respawnFrames.get(frame);
        if (fade >= 0.999f) {
            g2d.drawImage(img, px, py, w, h, null);
        } else {
            java.awt.image.RescaleOp op = new java.awt.image.RescaleOp(
                    new float[] { 1f, 1f, 1f, fade }, new float[] { 0f, 0f, 0f, 0f }, null);
            g2d.drawImage(op.filter(img, null), px, py, w, h, null);
        }
        if (prev != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
        }
    }

    /**
     * Draws the small HUD indicators immediately to the LEFT of the health bar: a heart
     * icon (first frame of the breaking-heart strip), then a coin icon (first spin frame)
     * followed by an 8-bit pixel count of coins collected. Laid out right-to-left so the
     * bar stays anchored at the top-right while the indicators grow toward the centre.
     */
    private void paintHudIndicators(Graphics2D g2d, int panelW) {
        final int barY = HEALTH_BAR_PAD;
        int barLeftX;
        int barRightX = panelW - HEALTH_BAR_PAD;
        int barBottomY;
        int barCenterY;
        if (barUnder != null) {
            int trackW = Math.round(barUnder.getWidth() * HEALTH_BAR_SCALE);
            int trackH = Math.round(barUnder.getHeight() * HEALTH_BAR_SCALE);
            barLeftX = panelW - HEALTH_BAR_PAD - trackW;
            barCenterY = barY + trackH / 2;
            barBottomY = barY + trackH;
        } else {
            barLeftX = panelW - HEALTH_BAR_PAD;
            barCenterY = barY + HUD_ICON_SIZE / 2;
            barBottomY = barY + HUD_ICON_SIZE;
        }

        final String count = Integer.toString(coinsCollected);
        final int digitW = 3 * HUD_DIGIT_CELL;
        final int digitGap = HUD_DIGIT_CELL;
        final int numberW = count.length() * digitW + Math.max(0, count.length() - 1) * digitGap;

        Object prevInterp = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);

        // Heart sits to the LEFT of the bar, vertically centred on it, enlarged to the
        // same size as the coin icon.
        int heartX = barLeftX - HUD_ICON_GAP - HUD_ICON_SIZE;
        int heartY = barCenterY - HUD_ICON_SIZE / 2;
        if (!heartFrames.isEmpty()) {
            g2d.drawImage(heartFrames.get(0), heartX, heartY,
                    HUD_ICON_SIZE, HUD_ICON_SIZE, null);
        }

        // Coin UI now lives UNDER the bar, right-aligned (shifted to the right edge).
        int coinRowTop = barBottomY + HUD_ICON_GAP;
        int coinCenterY = coinRowTop + HUD_ICON_SIZE / 2;
        // Right-to-left within the row: coin count (nearest the right edge), then icon.
        int numX = barRightX - numberW;
        int coinX = numX - HUD_ICON_GAP - HUD_ICON_SIZE;
        if (!coinSpin.isEmpty()) {
            g2d.drawImage(coinSpin.get(0), coinX, coinRowTop,
                    HUD_ICON_SIZE, HUD_ICON_SIZE, null);
        }
        drawPixelDigits(g2d, count, numX, coinCenterY - (5 * HUD_DIGIT_CELL) / 2,
                new java.awt.Color(255, 226, 120)); // gold, matches the coin

        // Buff timer row, UNDER the coin UI (top-right): the first TimeAsset tile (an
        // hourglass) as an icon plus the seconds counting down from 10 to 0. Fades in when
        // the accepted power-up buff starts and is shown for the buff's whole duration.
        if (buffActive) {
            float bfade = clamp01(buffClockMs / (float) POWERUP_BUFF_FADE_MS);
            java.awt.Composite prevComp = g2d.getComposite();
            g2d.setComposite(java.awt.AlphaComposite.getInstance(
                    java.awt.AlphaComposite.SRC_OVER, bfade));
            int buffRowTop = coinRowTop + HUD_ICON_SIZE + HUD_ICON_GAP;
            int buffCenterY = buffRowTop + BUFF_ICON_DRAW / 2;
            final int bSecs = (buffRemainingMs + 999) / 1000; // ceil 10..1
            final String bCount = Integer.toString(bSecs);
            final int bNumW = bCount.length() * (3 * HUD_DIGIT_CELL)
                    + Math.max(0, bCount.length() - 1) * HUD_DIGIT_CELL;
            int bNumX = barRightX - bNumW;
            int bIconX = bNumX - HUD_ICON_GAP - BUFF_ICON_DRAW;
            if (!hourglassFrames.isEmpty()) {
                g2d.drawImage(hourglassFrames.get(0), bIconX, buffRowTop,
                        BUFF_ICON_DRAW, BUFF_ICON_DRAW, null);
            }
            drawPixelDigits(g2d, bCount, bNumX, buffCenterY - (5 * HUD_DIGIT_CELL) / 2,
                    new java.awt.Color(120, 220, 255)); // cyan, reads as a buff
            g2d.setComposite(prevComp);
        }

        if (prevInterp != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prevInterp);
        }
    }

    /**
     * 3x5 pixel-art digit bitmaps; each row is the low 3 bits (left-to-right). Used to
     * render the coin counter as crisp 8-bit text at integer {@link #HUD_DIGIT_CELL} scale.
     */
    private static final int[][] PIXEL_DIGITS = {
            {0b111, 0b101, 0b101, 0b101, 0b111}, // 0
            {0b010, 0b110, 0b010, 0b010, 0b111}, // 1
            {0b111, 0b001, 0b111, 0b100, 0b111}, // 2
            {0b111, 0b001, 0b111, 0b001, 0b111}, // 3
            {0b101, 0b101, 0b111, 0b001, 0b001}, // 4
            {0b111, 0b100, 0b111, 0b001, 0b111}, // 5
            {0b111, 0b100, 0b111, 0b101, 0b111}, // 6
            {0b111, 0b001, 0b001, 0b001, 0b001}, // 7
            {0b111, 0b101, 0b111, 0b101, 0b111}, // 8
            {0b111, 0b101, 0b111, 0b001, 0b111}, // 9
    };

    /** Renders a run of digit characters as scaled 8-bit block text at (x, top). */
    private void drawPixelDigits(Graphics2D g2d, String s, int x, int top, java.awt.Color color) {
        java.awt.Color prev = g2d.getColor();
        g2d.setColor(color);
        int cell = HUD_DIGIT_CELL;
        int pen = x;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < '0' || ch > '9') {
                pen += cell * 4; // blank advance for non-digits
                continue;
            }
            int[] rows = PIXEL_DIGITS[ch - '0'];
            for (int r = 0; r < rows.length; r++) {
                int bits = rows[r];
                for (int c = 0; c < 3; c++) {
                    if (((bits >> (2 - c)) & 1) == 1) {
                        g2d.fillRect(pen + c * cell, top + r * cell, cell, cell);
                    }
                }
            }
            pen += cell * 3 + cell; // digit width + one-cell spacing
        }
        g2d.setColor(prev);
    }

    // ------------------------------------------------------------------ //
    // Dialogue / chat box (5x7 8-bit pixel font + contact portrait)       //
    // ------------------------------------------------------------------ //

    /**
     * Loads the dialogue portrait: the survivor's own upper-body sprite (tile 0,0 of
     * scientist_top.png), the same transparent top layer drawn on the on-screen character.
     */
    private void loadDialoguePortrait() {
        try {
            BufferedImage sheet = ImageIO.read(new File(Main.SPRITE_DIR + "/scientist_top.png"));
            if (sheet == null) {
                return;
            }
            int tileW = 48;
            int tileH = 48;
            dialoguePortrait = sheet.getSubimage(0, 0, Math.min(tileW, sheet.getWidth()),
                    Math.min(tileH, sheet.getHeight()));
        } catch (IOException e) {
            System.err.println("Dialogue portrait not loaded: " + e.getMessage());
        }
    }

    /** Click-to-advance: opens the box after the intro delay and steps through lines. */
    public void advanceDialogue() {
        if (dialogueTriggered && !dialogueActive) {
            dialogueActive = true;
            dialogueIndex = 0;
            dialogueLineMillis = 0;
        } else if (dialogueActive) {
            dialogueIndex++;
            dialogueLineMillis = 0;
            if (dialogueIndex >= dialogueScript.length) {
                dialogueActive = false;
            }
        }
    }

    /**
     * Drives the intro cinematic on the loop thread: starts the auto-advancing dialogue
     * after {@link #DIALOGUE_TRIGGER_MS}, spawns a single zombie when the ZOMBIE line has
     * been on screen for {@link #INTRO_ZOMBIE_DELAY_MS}, and unlocks player control (and
     * releases the full respawn wave) the moment the last line finishes, so the game
     * begins immediately after the dialogue. Also steers the cinematic camera: it holds
     * on the survivor while they (or {@code ???}) speak and slides over to the zombie
     * once that one spawns. While the death→reanimate sequence is playing, the intro
     * dialogue is paused and {@link #updateDeathSequence} owns the shared dialogue state.
     */
    private void updateDialogue(long deltaMillis) {
        dialogueWaveMillis += deltaMillis;
        // During the death flow the narrator dialogue is driven by updateDeathSequence.
        if (deathPhase != DeathPhase.NONE) {
            return;
        }
        panelUptimeMillis += deltaMillis;
        if (!dialogueTriggered && panelUptimeMillis >= DIALOGUE_TRIGGER_MS) {
            dialogueTriggered = true;
            dialogueActive = true;
            dialogueScript = DIALOGUE_LINES;
            dialogueIndex = 0;
            dialogueLineMillis = 0;
        }
        if (dialogueActive) {
            dialogueLineMillis += (int) deltaMillis;
            String speaker = dialogueScript[dialogueIndex][0];
            String line = dialogueScript[dialogueIndex][1];

            // Release one zombie a short beat into the ZOMBIE line (needs the sheet).
            if (!introZombieSpawned && speaker.equals("ZOMBIE")
                    && dialogueLineMillis >= INTRO_ZOMBIE_DELAY_MS && enemySheet != null) {
                spawnIntroZombie();
            }

            // Cinematic focus: pan to the zombie for its beat (only once it actually
            // exists), otherwise stay zoomed in on the survivor.
            introFocus = (speaker.equals("ZOMBIE") && introZombieSpawned) ? 2 : 1;

            // Hold each line until fully revealed + a beat; the ZOMBIE line lingers long
            // enough for its delayed spawn and camera pan to play out before advancing.
            int threshold = line.length() * DIALOGUE_CHAR_MS + DIALOGUE_HOLD_MS;
            if (speaker.equals("ZOMBIE")) {
                threshold = Math.max(threshold, INTRO_ZOMBIE_DELAY_MS + 1800);
            }
            if (dialogueLineMillis >= threshold) {
                dialogueIndex++;
                dialogueLineMillis = 0;
                if (dialogueIndex >= dialogueScript.length) {
                    dialogueActive = false;
                    introGraceMillis = INTRO_GRACE_MS; // 0 = start play right now
                }
            }
        } else if (!controlsEnabled && dialogueTriggered && introGraceMillis >= 0) {
            introGraceMillis -= (int) deltaMillis;
            if (introGraceMillis <= 0) {
                finishIntroDialogue();
            }
        }
    }

    /**
     * Ends the intro cinematic and starts play: unlocks control, drops the opening wave,
     * pulls the camera back to the wide view and fires the "Wave One" title card + screen
     * shake. Shared by the natural dialogue completion and the SKIP button.
     */
    private void finishIntroDialogue() {
        dialogueActive = false;
        if (controlsEnabled) {
            return;
        }
        controlsEnabled = true;
        input.setLocked(false);
        releaseEnemyWave();
        introFocus = 0; // zoom back out to the normal wide play view
        // Fire the "Wave One" title card + screen shake as the camera pulls out.
        waveNumber = 1;
        waveBannerText = "Wave One: The Apocalypse";
        waveCountdownMs = WAVE_COUNTDOWN_MS;
        waveOverlayActive = true;
        waveOverlayMillis = 0;
        // First-time control toast: how to attack / block.
        introHintMillis = 8000;
        targetHintShown = false; // the lock-on toast re-arms for the new run
    }

    /**
     * Kicks off the death→reanimate flow once the collapse flicker has settled: locks
     * input, resets the shared dialogue to the narrator's {@link #DEATH_LINES} and enters
     * the {@link DeathPhase#DIALOGUE} phase.
     */
    private void beginDeathSequence() {
        deathPhase = DeathPhase.DIALOGUE;
        deathPhaseMillis = 0;
        // Seed the wash at full so the red hue carries over from the heart-pop death screen
        // without re-fading (which would read as a screen flicker when the bunny starts).
        deathWashMillis = DEATH_FADE_IN_MS;
        heartFill = 0f;
        heartHoldMillis = 0;
        deathLineElapsed = 0f;
        // Clear any reanimation-burst state from a previous death.
        respawnQueued = false;
        respawnPendingMillis = 0;
        respawnMillis = 0;
        // Clear the halo too: it re-ignites only when this death's heart minigame completes.
        haloActive = false;
        haloMillis = 0;
        haloLingerMillis = 0;
        dialogueScript = DEATH_LINES;
        dialogueIndex = 0;
        dialogueLineMillis = 0;
        dialogueActive = true;
        // Wave Three ONLY: the moment the survivor falls, every witch on the field is
        // put down (they would otherwise swarm the corpse), and the in-flight bolts are
        // dropped. Waves one and two keep their horde exactly as it was.
        if (waveNumber == 3) {
            for (Enemy e : enemySlots) {
                if (e != null && e.witchMode) {
                    e.kill();
                }
            }
            witchProjectiles.clear();
            witchRef = null;
            witchScreechActive = false;
            witchPhase = 0;
        }
        input.setLocked(true);
        // Drop the buff's "time's almost up" body flicker: the buff timer is frozen for the
        // whole death phase (see updatePowerUps), and re-arming this flag every frame would
        // leave the survivor flickering in a loop through the death dialogue/minigame.
        if (player != null) {
            player.setBuffFlicker(false);
        }
    }

    /**
     * Advances the death→reanimate state machine on the loop thread. Drives the narrator
     * dialogue ({@link DeathPhase#DIALOGUE}/{@link DeathPhase#RETURN}), the heart-fill
     * minigame with its drain ({@link DeathPhase#MINIGAME}), and the post-reanimate
     * freeze/flicker window ({@link DeathPhase#RESUME}) that hands control back.
     */
    private void updateDeathSequence(long deltaMillis) {
        deathPhaseMillis += (int) deltaMillis;
        // Once the heart is filled (RETURN/RESUME) the red wash is removed immediately.
        if (deathPhase == DeathPhase.DIALOGUE || deathPhase == DeathPhase.MINIGAME) {
            deathWashMillis += (int) deltaMillis;
        } else {
            deathWashMillis = 0;
        }
        dialogueLineMillis += (int) deltaMillis;
        dialogueWaveMillis += deltaMillis;
        switch (deathPhase) {
            case DIALOGUE:
                // The heart is on-screen and clickable during the narrator dialogue, so the
                // meter keeps draining (and responds to clicks) the whole time.
                drainHeart(deltaMillis);
                autoAdvanceDeathLine(DEATH_LINES, () -> {
                    // Dialogue finished: hand off to the dedicated minigame phase but keep
                    // any blood the player already pumped so clicking continues seamlessly.
                    deathPhase = DeathPhase.MINIGAME;
                    deathPhaseMillis = 0;
                });
                break;
            case MINIGAME:
                drainHeart(deltaMillis);
                // Fill the meter to the success level to reanimate. We test against a
                // tolerance (not exactly 1.0) so the between-click drain never blocks it,
                // and succeed instantly (no sustained-hold) so the player doesn't have to
                // keep spam-clicking once the heart looks full.
                if (heartFill >= HEART_SUCCESS_LEVEL) {
                    deathPhase = DeathPhase.RETURN;
                    deathPhaseMillis = 0;
                    dialogueActive = false;
                    // Heart minigame complete: ignite the heavenly halo above the head now.
                    if (!healthSparkleFrames.isEmpty()) {
                        haloActive = true;
                        haloMillis = 0;
                        haloLingerMillis = 0;
                    }
                }
                break;
            case RETURN:
                // Red wash already cleared above. Hold the screen clear for a beat, then
                // bring the survivor back WITH the "welcome back" line starting together.
                if (deathPhaseMillis >= RETURN_GAP_MS) {
                    player.revive(REVIVE_HEALTH, RESUME_FREEZE_MS);
                    // A power-up buff was frozen while the survivor was dead, so its
                    // weapon top never reverted to the melee one: restore it on revive.
                    player.setWeaponTop(0);
                    deathOverlayMillis = 0;
                    heartFill = 0f;
                    // Wave Two: wipe the witch's zombies/summons/bolts (but keep the boss)
                    // so the survivor isn't instantly re-killed on respawn. Wave One: leave
                    // the horde exactly as it was — the zombies STAY on the field after a
                    // revive; the RESUME_FREEZE_MS grace window protects the survivor while
                    // they regain control.
                    if (waveNumber >= 2) {
                        clearFieldKeepWitch();
                    }
                    dialogueScript = RETURN_LINES;
                    dialogueIndex = 0;
                    dialogueLineMillis = 0;
                    dialogueActive = true;
                    // Queue the heavenly reanimation burst; it plays ~1 s AFTER the
                    // welcome-back dialogue has faded (handled in updateOverlaysFx).
                    respawnQueued = true;
                    deathPhase = DeathPhase.RESUME;
                    deathPhaseMillis = 0;
                }
                break;
            case RESUME:
                // The survivor flickers while the welcome-back line types out; resume once
                // both the dialogue and the flicker have finished.
                if (dialogueActive) {
                    autoAdvanceDeathLine(RETURN_LINES, null);
                }
                if (!dialogueActive && player.getDeathFlickerMillis() <= 0) {
                    dialogueActive = false;
                    deathPhase = DeathPhase.NONE;
                    controlsEnabled = true;
                    input.setLocked(false);
                    // Control returned to the survivor: keep the halo for HALO_LINGER_MS more.
                    if (haloActive && haloLingerMillis <= 0) {
                        haloLingerMillis = HALO_LINGER_MS;
                    }
                }
                break;
            default:
                break;
        }
    }

    /** Applies one frame of heart-meter drain (and clamps to [0,1]) on the loop thread. */
    private void drainHeart(long deltaMillis) {
        heartFill -= HEART_DRAIN_PER_SEC * (deltaMillis / 1000f);
        if (heartFill < 0f) {
            heartFill = 0f;
        } else if (heartFill > 1f) {
            heartFill = 1f;
        }
    }

    /**
     * Shared typewriter + hold auto-advance for the death/reanimate narrator lines. When
     * the current {@code script} line finishes revealing and holds, steps to the next; on
     * the last line runs {@code onComplete}. Assumes the loop thread has already advanced
     * {@link #dialogueLineMillis}.
     */
    private void autoAdvanceDeathLine(String[][] script, Runnable onComplete) {
        String line = script[dialogueIndex][1];
        int threshold = line.length() * DIALOGUE_CHAR_MS + DEATH_LINE_HOLD_MS;
        if (dialogueLineMillis >= threshold) {
            dialogueIndex++;
            dialogueLineMillis = 0;
            if (dialogueIndex >= script.length) {
                dialogueActive = false;
                if (onComplete != null) {
                    onComplete.run();
                }
            }
        }
    }

    /** Drops a single zombie at the first spawn point for the intro beat. */
    private void spawnIntroZombie() {
        if (enemySlots.length > 0 && enemySlots[0] == null) {
            enemySlots[0] = new Enemy(enemySheet, enemySpawns[0][0], enemySpawns[0][1]);
            respawnTimers[0] = -1;
        }
        introZombieSpawned = true;
    }

    /**
     * Opens the wave once play begins: fills the scripted opening pair (the first two spawn
     * points) so a zombie is immediately present at each, then arms the time-based director
     * ({@link #updateWaveSpawns}) from this moment to pace all further spawns.
     */
    private void releaseEnemyWave() {
        if (enemySheet == null || waveReleased) {
            return;
        }
        int opening = Math.min(2, enemySlots.length);
        for (int i = 0; i < opening; i++) {
            if (enemySlots[i] == null) {
                enemySlots[i] = new Enemy(enemySheet, enemySpawns[i][0], enemySpawns[i][1]);
                respawnTimers[i] = -1;
            }
        }
        // Director clock starts now: first spawn a full WAVE_SPAWN_EVERY_MS beat out.
        waveElapsedMillis = 0;
        waveSpawnTimerMillis = 0;
        waveSpawnCursor = opening % Math.max(1, enemySlots.length);
        waveReleased = true;
    }

    /**
     * Wave One finale: the countdown just ran out (and the overlay has faded). Every
     * zombie still on the field is put down (they play their death + vanish), then the
     * {@code ???} narrator speaks the {@link #INTERMISSION_LINES} ("more intuitive")
     * beat. When those finish, {@link #intermissionEnd} fires the "Wave Two: The Puppets"
     * card with the witch. Idempotent via {@link #waveOneFinished} so the wave clock can
     * never re-trigger it.
     */
    private void startWaveOneFinale() {
        if (waveOneFinished) {
            return;
        }
        waveOneFinished = true;
        finaleActive = true;
        finaleFocus = 0;
        hareSpawned = false;
        finaleRainbowToken = null;
        hareAnimMillis = 0;
        // Freeze the survivor for the cutscene (they stand and idle while the camera moves).
        input.setLocked(true);
        // The ??? wipes the field: kill every zombie on the field. waveOneFinished already
        // gates the director from refilling Wave One, so nothing respawns; the field stays
        // clear for the whole cinematic. Hold a wide view while the ??? speaks, then hand off
        // to Wave Two (the "intuitive" intermission leads INTO the witch wave).
        for (Enemy e : enemySlots) {
            if (e != null) {
                e.kill();
            }
        }
        extraEnemies.clear();
        witchProjectiles.clear();
        startScriptedDialogue(INTERMISSION_LINES, this::intermissionEnd);
    }

    /**
     * The Wave One→Two intermission dialogue has finished: clear the cinematic flags, hand
     * control back, and launch Wave Two ("The Puppets") with the witch's screech.
     */
    private void intermissionEnd() {
        finaleActive = false;
        finaleFocus = 0;
        finaleRainbowToken = null;
        hareSpawned = false;
        input.setLocked(false);
        beginWaveTwo();
    }

    /** Finale beat 1: the ??? concedes after wiping the field (wide shot). */
    private void finaleBeatConcede() {
        startScriptedDialogue(FINALE_CONCEDE_LINES, this::finaleBeatLetGo);
    }

    /** Finale beat 2: the ??? offers to let the survivor go (still the wide shot). */
    private void finaleBeatLetGo() {
        startScriptedDialogue(FINALE_LETGO_LINES, this::finaleBeatSurvivor);
    }

    /** Finale beat 3: push the camera in on the survivor as they demand a confrontation. */
    private void finaleBeatSurvivor() {
        if (player != null) {
            finaleFocusX = player.getX();
            finaleFocusY = player.getY();
        }
        finaleFocus = 1;
        startScriptedDialogue(FINALE_SURVIVOR_LINES, this::finaleBeatSilence);
    }

    /** Finale beat 4: pull back to the wide view; the ??? answers with silence. */
    private void finaleBeatSilence() {
        finaleFocus = 0;
        startScriptedDialogue(FINALE_SILENCE_LINES, this::finaleBeatAnnounce);
    }

    /**
     * Finale beat 5: the ??? announces the Harebinger. "Harebinger" renders as animated
     * rainbow text (the whole line also waves via the dialogue renderer).
     */
    private void finaleBeatAnnounce() {
        finaleFocus = 0;
        finaleRainbowToken = FINALE_RAINBOW_TOKEN;
        startScriptedDialogue(FINALE_ANNOUNCE_LINES, this::finaleBeatHareArrives);
    }

    /**
     * Finale beat 6: drop the Harebinger on the field just inside the door, freeze it, and
     * push the camera onto it as it speaks. This is the ??? now embodied as the Harebinger,
     * so the portrait reuses the narrator (hare) sprite. Spawning a few pixels in front of
     * the door keeps it in the open arena where the survivor can actually reach and hit it.
     */
    private void finaleBeatHareArrives() {
        finaleRainbowToken = null;
        hareSpawnIndex = 0;
        hareSpawned = true;
        hareAnimMillis = 0;
        hareSpawnMillis = 0; // restart the teleport → fade → shrink arrival sequence
        bossX = BOSS_SPAWN_X;
        bossY = BOSS_SPAWN_Y;
        finaleFocusX = BOSS_SPAWN_X;
        finaleFocusY = BOSS_SPAWN_Y;
        // Face the hare toward the survivor (the row-3 walk art faces right, so we
        // mirror it when the survivor is to the LEFT of the spawn point).
        hareFacingRight = player != null && player.getX() > bossX;
        finaleFocus = 2;
        // Hold the camera on the spawn point while the BossTeleport burst + fade-in + shrink
        // play out, THEN let the Harebinger speak its arrival line.
        hareArriveHoldMillis = HARE_TELEPORT_MS + HARE_SPAWN_MS;
        hareArriveNext = () -> startScriptedDialogue(FINALE_HARE_LINES, this::finaleEnd);
    }

    /**
     * Ends the Harebinger intro (the Wave Two → Three finale): the hare stays on the field as
     * Wave Three's boss, so we clear the cinematic camera/rainbow flags but keep
     * {@link #hareSpawned} true, then hand control back and launch Wave Three.
     */
    private void finaleEnd() {
        finaleActive = false;
        finaleFocus = 0;
        finaleRainbowToken = null;
        // NOTE: deliberately do NOT clear hareSpawned — the Harebinger is the Wave Three boss.
        beginWaveThree();
    }

    /** Index into {@link #enemySpawns} where the finale Harebinger was dropped. */
    private int hareSpawnIndex = 0;

    /**
     * Launches Wave Two: re-arms the spawn director (so zombies keep dropping for the
     * longer 1:30 window), fires the "Wave Two: The Puppets" banner + shake exactly like
     * Wave One, then releases the single witch at the left spawn point with its screech.
     */
    private void beginWaveTwo() {
        waveNumber = 2;
        waveBannerText = "Wave Two: The Puppets";
        waveCountdownMs = WAVE2_COUNTDOWN_MS;
        waveOverlayActive = true;
        waveOverlayMillis = 0;
        // Re-arm the time-based director for the new wave's countdown window.
        waveElapsedMillis = 0;
        waveSpawnTimerMillis = WAVE_SPAWN_EVERY_MS;
        waveSpawnCursor = 0;
        waveReleased = true;
        powerUpFirstDropDone = false; // guarantee a power-up on this wave's first kill
        spawnWitchWithScreech();
    }

    /**
     * Launches Wave Three: the Harebinger finale just ended with the hare dropped on the field
     * (hareSpawned is still true, so the boss stays visible and idle-animating during play).
     * Fires the "Wave Three: The Harebinger" banner + countdown and hands control back to the
     * survivor. The timed horde director stays off for waveNumber >= 2, so the Harebinger is
     * the focal threat of this wave rather than a zombie refill.
     */
    private void beginWaveThree() {
        // Idempotent: the parked hareArriveNext beat (finaleEnd) can fire a second time —
        // e.g. when the debug skip-to-Wave-3 button runs the finale's last beat directly
        // AND the parked beat later runs the Harebinger's arrival line. Re-entering here
        // reset waveOverlayMillis and replayed the "Wave Three" banner. Launch once.
        if (waveNumber >= 3) {
            return;
        }
        waveNumber = 3;
        waveBannerText = "Wave Three: The Harebinger";
        // No countdown timer for this wave — the boss health bar replaces it — so the wave
        // overlay only runs the banner then fades. The bar reveal is driven by bossBarMillis.
        waveCountdownMs = WAVE3_COUNTDOWN_MS;
        waveOverlayActive = true;
        waveOverlayMillis = 0;
        // Reset the wave clock (director is gated off for waveNumber >= 2, so no auto-refill).
        waveElapsedMillis = 0;
        waveSpawnTimerMillis = WAVE_SPAWN_EVERY_MS;
        waveSpawnCursor = 0;
        waveReleased = true;
        powerUpFirstDropDone = false; // guarantee a power-up on this wave's first kill
        // Arm the persistent boss health bar: it fades in after the wave-three banner clears.
        bossBarActive = true;
        bossBarMillis = 0;
        bossHealthRatio = 1f;
        bossHealth = BOSS_MAX_HEALTH;
        bossDefeated = false;
        bossDeathClockMs = 0;
        bossBeatHolding = true;
        bossBeatRemainingMs = randomBeatMs(); // seed the beat machine on wave start
        bossHitFlashMs = 0;
        // Arm the live boss-combat tick: the witch gate opens 30 s in, then a witch every 15 s;
        // the claw telegraph fires every 15 s and the meteor every 20 s (with screen shake).
        bossActive = true;
        bossWaveElapsedMs = 0;
        bossMeleeClockMs = 0;
        bossMeteorClockMs = 0;
        bossClawPhase = BossClawPhase.IDLE;
        bossClawPhaseMs = 0;
        bossClawProjDist = 0f;
        bossClawImpactMs = -1;
        bossMeteorPhase = BossMeteorPhase.IDLE;
        bossMeteorPhaseMs = 0;
        bossMeteorShakeMs = 0;
        bossTeleportClockMs = 0;
        bossWitchClockMs = 0;
        bossAttackIndex = 0;
        bossTeleportMillis = -1;
        bossMissiles.clear();
        bossBeams.clear();
        targetBossLocked = false;
        powerUpIntroClockMs = 0;
        // The Harebinger is already on the field (finaleEnd kept hareSpawned true); restore control.
        input.setLocked(false);
    }

    /**
     * Wave Two finale: the 1:30 countdown just ran out (and the overlay has faded). Every
     * witch AND every zombie on the field is wiped (they play their death + vanish), then the
     * full Harebinger cinematic runs — the {@code ???} concedes, the survivor demands a
     * confrontation, the {@code ???} announces the Harebinger, and the Harebinger drops onto
     * the field to speak. That is exactly the dialogue-first-then-spawn ordering the run needs
     * for Wave Three. Idempotent via {@link #waveTwoFinished} so the wave clock can never
     * re-trigger it.
     */
    private void startWaveTwoFinale() {
        if (waveTwoFinished) {
            return;
        }
        waveTwoFinished = true;
        // Arm the cinematic camera + freeze the survivor for the cutscene.
        finaleActive = true;
        finaleFocus = 0;
        hareSpawned = false;
        finaleRainbowToken = null;
        hareAnimMillis = 0;
        input.setLocked(true);
        // The ??? wipes the whole field: every witch and zombie is put down (death animation
        // + vanish), summons and in-flight bolts are dropped, and the witch-ref is cleared so
        // the camera/parry-homing stop chasing a corpse. waveTwoFinished + the respawn gate
        // keep respawnWitchesIfNeeded from re-seeding witches during the cutscene.
        for (Enemy e : enemySlots) {
            if (e != null) {
                e.kill();
            }
        }
        extraEnemies.clear();
        witchProjectiles.clear();
        summonFx.clear();
        impactFx.clear();
        witchRef = null;
        // Run the Harebinger intro over the clearing field: concede → let-go → survivor →
        // silence → announce → hare arrives (drops + speaks) → beginWaveThree().
        finaleBeatConcede();
    }

    /**
     * Drops the single witch (a normal {@link Enemy} built from the witch sheet) at the
     * left spawn point and plays its one-line {@code WITCH} "*Screeches*" beat. No-op if
     * the sheet failed to load or a witch is already out ({@link #witchSpawned}).
     */
    private void spawnWitchWithScreech() {
        if (witchSpawned || witchSheet == null || enemySlots.length == 0) {
            return;
        }
        int idx = Math.min(WITCH_SPAWN_INDEX, enemySlots.length - 1);
        // Force the witch into its slot unconditionally. Wave One's finale calls kill() on
        // every zombie, but their death/vanish animations may still be playing (or the slot
        // could be holding a dying corpse), so a null-check here would skip the spawn and
        // leave nothing for the screech camera to focus on. Overwriting drops any lingering
        // wave-1 zombie (it is already dying) and guarantees a real witch for the zoom.
        enemySlots[idx] = Enemy.createWitch(witchSheet, enemySpawns[idx][0], enemySpawns[idx][1]);
        respawnTimers[idx] = -1;
        witchSpawned = true;
        startWitchScreech(enemySlots[idx]);
    }

    /**
     * Wave Two escalation. Once the initial solo witch (released by {@link
     * #spawnWitchWithScreech}) has fully vanished, a fresh witch is dropped at EACH witch
     * spawn point ({@link #WITCH_SPAWN_INDEX} and {@link #WITCH_SPAWN_INDEX2}) forming a
     * flanking pair. From then on the pair keeps respawning at both points every time BOTH
     * of the previous witches are gone — i.e. we only re-seed when no witch remains on the
     * field at all (including one still playing its death/vanish animation). The recurring
     * pair does NOT replay the screech cinematic; {@link #updateWitch} transparently
     * re-points {@link #witchRef} at whichever spawned witch is alive.
     */
    private void respawnWitchesIfNeeded() {
        if (waveNumber != 2 || witchSheet == null || enemySlots.length == 0) {
            return;
        }
        // The Wave Two finale has wiped the field and is playing its dialogue: stop
        // re-seeding the witch pair so the field stays clear for the cutscene.
        if (waveTwoFinished) {
            return;
        }
        // Wait until every witch (alive or dying) has cleared the field.
        for (Enemy e : enemySlots) {
            if (e != null && e.witchMode) {
                return;
            }
        }
        int first = Math.min(WITCH_SPAWN_INDEX, enemySlots.length - 1);
        int second = Math.min(WITCH_SPAWN_INDEX2, enemySlots.length - 1);
        enemySlots[first] = Enemy.createWitch(witchSheet,
                enemySpawns[first][0], enemySpawns[first][1]);
        respawnTimers[first] = -1;
        if (second != first) {
            enemySlots[second] = Enemy.createWitch(witchSheet,
                    enemySpawns[second][0], enemySpawns[second][1]);
            respawnTimers[second] = -1;
        }
    }

    /**
     * Begins the witch screech cinematic: freeze the witch so it holds still, drive the
     * camera to push in on it, and play the one-line screech. When the line finishes the
     * camera eases back out; the witch unfreezes only after that pull-out has settled.
     */
    private void startWitchScreech(Enemy witch) {
        witchRef = witch;
        if (witch != null) {
            witch.setFrozen(true);
        }
        witchPhase = 0;                 // zoom in / hold during the screech
        witchScreechActive = true;
        startScriptedDialogue(WITCH_SCREECH_LINES, this::endWitchScreechZoom);
    }

    /**
     * The screech line finished: switch the camera to easing back out to the wide view.
     * The witch stays frozen until {@link #updateCamera} reports the pull-out settled,
     * then unfreezes (this is what makes "after zooming out, the witch moves" happen).
     */
    private void endWitchScreechZoom() {
        witchPhase = 1;                 // zoom back out; witch unfreezes once settled
    }

    /**
     * Clears the hostile field for a revive: kills every ordinary zombie in the respawn
     * slots, drops the witch's summons, and removes any in-flight witch projectiles so the
     * survivor is not instantly re-killed while control returns. In Wave Two the witch
     * itself is kept (it is the stage boss and keeps its stand-off distance); elsewhere
     * there is no witch to worry about. The cleared slots stay free (respawnTimers = -2)
     * so the wave flow can refill them normally.
     */
    private void clearFieldKeepWitch() {
        for (int i = 0; i < enemySlots.length; i++) {
            Enemy e = enemySlots[i];
            if (e == null || e.witchMode) {
                continue;
            }
            e.kill();
            enemySlots[i] = null;
            respawnTimers[i] = -2;
        }
        extraEnemies.clear();
        witchProjectiles.clear();
        summonFx.clear();
        impactFx.clear();
        // Drop any pending power-up pickup and make sure the choice flow is not left
        // freezing the world across the revive.
        powerUps.clear();
        activePowerUp = null;
        powerUpStage = PowerUpStage.NONE;
        powerUpChoice = -1;
        buffActive = false;
        buffGranted = false;
        buffRemainingMs = 0;
        buffClockMs = 0;
        resetTargeting();
    }

    /**
     * Resets the survivor and the whole run state (enemies, witch, coins, FX, wave +
     * cinematic clocks, death/reanimate flow, boss combat, dialogue machinery) to a clean
     * slate, keeping the camera on the wide view and the panel in its current game state.
     * Shared by {@link #quitToTitle} (which then settles to {@link GameState#TITLE}) and
     * {@link #skipToWave} (which then re-enables control and launches a wave). Safe from the
     * EDT (click handler): every field written here is either volatile or only read by the
     * loop thread, and the world update is gated on {@code state == PLAYING}.
     */
    private void resetRunState() {
        if (player != null) {
            player.resetForNewGame(960, 760);
        }
        // Clear the field (incl. any witch) and all transient effects.
        for (int i = 0; i < enemySlots.length; i++) {
            enemySlots[i] = null;
            respawnTimers[i] = -2;
        }
        extraEnemies.clear();
        witchProjectiles.clear();
        summonFx.clear();
        impactFx.clear();
        coins.clear();
        // Drop any pending power-up pickup and clear the choice flow.
        powerUps.clear();
        activePowerUp = null;
        powerUpStage = PowerUpStage.NONE;
        powerUpChoice = -1;
        buffActive = false;
        buffGranted = false;
        buffRemainingMs = 0;
        buffClockMs = 0;
        resetTargeting();
        // Reset the death→reanimate flow.
        deathPhase = DeathPhase.NONE;
        deathPhaseMillis = 0;
        deathWashMillis = 0;
        deathOverlayMillis = 0;
        heartFill = 0f;
        heartHoldMillis = 0;
        heartClickRect = new java.awt.Rectangle();
        deathSkipButtonRect = new java.awt.Rectangle();
        deathQuitButtonRect = new java.awt.Rectangle();
        // Reset wave / director / cinematic state for a fresh run.
        waveNumber = 0;
        waveBannerText = "Wave One: The Apocalypse";
        waveCountdownMs = WAVE_COUNTDOWN_MS;
        waveOverlayActive = false;
        waveOverlayMillis = 0;
        shakeX = 0;
        shakeY = 0;
        waveKills = 0;
        waveElapsedMillis = 0;
        waveSpawnTimerMillis = WAVE_SPAWN_EVERY_MS;
        waveSpawnCursor = 0;
        waveDirectorArmed = false;
        waveReleased = false;
        waveOneFinished = false;
        waveTwoFinished = false;
        witchSpawned = false;
        witchRef = null;
        witchScreechActive = false;
        witchPhase = 0;
        // Reset the Harebinger finale cinematic (now the Wave Two → Three finale).
        finaleActive = false;
        finaleFocus = 0;
        hareSpawned = false;
        hareFacingRight = false;
        hareAnimMillis = 0;
        hareSpawnIndex = 0;
        hareSpawnMillis = 0;
        hareArriveHoldMillis = 0;
        hareArriveNext = null;
        // Disarm the Wave Three boss health bar for the next run.
        bossBarActive = false;
        // Disarm the victory sequence + reset its clock for the next run.
        victoryFadeStarted = false;
        victoryFadeMillis = 0;
        victoryMillis = 0;
        victoryRestartRect = new java.awt.Rectangle();
        victoryQuitRect = new java.awt.Rectangle();
        bossBeatHolding = true;
        bossBeatRemainingMs = randomBeatMs();
        bossMovingNow = false;
        bossWalkAnimMs = 0;
        bossIdleAnimMs = 0;
        introHintMillis = 0;
        targetHintMillis = 0;
        targetHintShown = false;
        coinsCollected = 0;
        bossBarMillis = 0;
        bossHealthRatio = 1f;
        // Tear down the live boss-combat state.
        bossActive = false;
        bossDefeated = false;
        bossDeathClockMs = 0;
        bossHitFlashMs = 0;
        bossWaveElapsedMs = 0;
        bossMeleeClockMs = 0;
        bossMeteorClockMs = 0;
        bossClawPhase = BossClawPhase.IDLE;
        bossClawPhaseMs = 0;
        bossClawProjDist = 0f;
        bossClawImpactMs = -1;
        bossMeteorPhase = BossMeteorPhase.IDLE;
        bossMeteorPhaseMs = 0;
        bossMeteorShakeMs = 0;
        bossTeleportClockMs = 0;
        bossWitchClockMs = 0;
        bossAttackIndex = 0;
        bossTeleportMillis = -1;
        bossMissiles.clear();
        bossBeams.clear();
        targetBossLocked = false;
        powerUpIntroClockMs = 0;
        bossX = 0.0;
        bossY = 0.0;
        finaleRainbowToken = null;
        finaleFocusX = 0.0;
        finaleFocusY = 0.0;
        // Reset the intro / dialogue machinery.
        scriptedDialogue = false;
        scriptedScript = null;
        scriptedDialogueOnComplete = null;
        controlsEnabled = false;
        dialogueTriggered = false;
        dialogueActive = false;
        dialogueIndex = 0;
        dialogueLineMillis = 0;
        dialogueScript = DIALOGUE_LINES;
        panelUptimeMillis = 0;
        introZombieSpawned = false;
        introFocus = 0;
        introGraceMillis = -1;
        if (mapImage != null) {
            camX = mapImage.getWidth() / 2.0;
            camY = mapImage.getHeight() / 2.0;
        }
        camZoom = 1.0;
        transitionMillis = 0;
        input.setLocked(false);
    }

    /**
     * Quits the revive minigame back to the title screen (see {@link #resetRunState}).
     */
    private void quitToTitle() {
        resetRunState();
        // Fully settled title so returning does not replay the bunny walk-in.
        titleMillis = TITLE_SETTLED_MS;
        state = GameState.TITLE;
    }

    /**
     * Skips the run straight to the BEGINNING of the given wave (1, 2, or 3). Resets all
     * run state to a clean slate, re-enables survivor control, and launches the target
     * wave's opening beat: Wave One fires its banner + the scripted opening pair; Wave Two
     * releases the witch with its screech; Wave Three drops the Harebinger on the field as
     * the boss. EDT-only (click handler); every field written here is either volatile or
     * only read by the loop thread, and the world update is gated on {@code state == PLAYING}.
     */
    private void skipToWave(int wave) {
        if (wave < 1 || wave > 3) {
            return;
        }
        resetRunState();
        // We are already in-play: hand control back and keep the intro dialogue from
        // re-triggering (dialogueTriggered stays true, dialogueActive stays false).
        controlsEnabled = true;
        input.setLocked(false);
        dialogueTriggered = true;
        dialogueActive = false;
        introFocus = 0;
        switch (wave) {
            case 1:
                waveNumber = 1;
                waveBannerText = "Wave One: The Apocalypse";
                waveCountdownMs = WAVE_COUNTDOWN_MS;
                waveOverlayActive = true;
                waveOverlayMillis = 0;
                releaseEnemyWave();
                introHintMillis = 8000;
                targetHintShown = false;
                break;
            case 2:
                beginWaveTwo();
                break;
            case 3:
                // Drop the Harebinger on the field first (beginWaveThree expects it there).
                hareSpawned = true;
                hareAnimMillis = 0;
                hareSpawnMillis = 0;
                hareSpawnIndex = 0;
                bossX = BOSS_SPAWN_X;
                bossY = BOSS_SPAWN_Y;
                finaleFocusX = BOSS_SPAWN_X;
                finaleFocusY = BOSS_SPAWN_Y;
                hareFacingRight = player != null && player.getX() > bossX;
                beginWaveThree();
                break;
            default:
                break;
        }
    }

    /**
     * Goes straight to the heart-fill {@link DeathPhase#MINIGAME}, skipping any remaining
     * narrator dialogue. Shared by the SKIP button.
     */
    private void enterDeathMinigame() {
        if (deathPhase == DeathPhase.DIALOGUE) {
            dialogueActive = false;
            deathPhase = DeathPhase.MINIGAME;
            deathPhaseMillis = 0;
        }
    }

    /**
     * Begins a short, auto-advancing dialogue cutscene that borrows the death/reanimate
     * typewriter renderer. While {@link #scriptedDialogue} is set, the intro {@link
     * #updateDialogue} and the spawn director stand down so the field stays calm and the
     * narrator/witch line reads clearly. {@code onComplete} runs after the last line fades.
     */
    private void startScriptedDialogue(String[][] script, Runnable onComplete) {
        scriptedScript = script;
        scriptedDialogueOnComplete = onComplete;
        dialogueScript = script;
        dialogueIndex = 0;
        dialogueLineMillis = 0;
        dialogueActive = true;
        scriptedDialogue = true;
    }

    /**
     * Advances a scripted cutscene line-by-line using the same reveal+hold timing as the
     * death narrator. On the last line it clears the flag and runs {@link
     * #scriptedDialogueOnComplete}. Assumes the loop thread has already advanced {@link
     * #dialogueLineMillis}.
     */
    private void updateScriptedDialogue(long deltaMillis) {
        dialogueLineMillis += (int) deltaMillis;
        String[][] script = scriptedScript;
        if (script == null) {
            scriptedDialogue = false;
            return;
        }
        String line = script[Math.min(dialogueIndex, script.length - 1)][1];
        int threshold = line.length() * DIALOGUE_CHAR_MS + DEATH_LINE_HOLD_MS;
        if (dialogueLineMillis >= threshold) {
            dialogueIndex++;
            dialogueLineMillis = 0;
            if (dialogueIndex >= script.length) {
                dialogueActive = false;
                scriptedDialogue = false;
                Runnable done = scriptedDialogueOnComplete;
                scriptedDialogueOnComplete = null;
                if (done != null) {
                    done.run();
                }
            }
        }
    }

    /**
     * Draws the dialogue anchored to the bottom centre with no background box: the contact
     * portrait (a transparent sprite) up top, the speaker name centred below it, then the
     * line as 8-bit pixel text (typewriter reveal + a one-shot wave that settles and is done).
     */
    private void paintDialogueBox(Graphics2D g2d, int panelW, int panelH) {
        if (!dialogueActive) {
            return;
        }
        String[][] dscript = dialogueScript;
        if (dialogueIndex >= dscript.length) {
            return;
        }
        String speaker = dscript[dialogueIndex][0];
        String line = dscript[dialogueIndex][1];

        // The dialogue box fades in when a conversation begins and fades out when it ends,
        // instead of popping on/off. Fade-in applies to the FIRST line of a script (the
        // intro after its lead-in pause, and each new death→reanimate conversation/return
        // beat after its own pause); fade-out applies to the LAST line. Both reuse this one
        // renderer, so the same easing covers every scripted conversation.
        java.awt.Composite baseComposite = g2d.getComposite();
        int hold = (deathPhase != DeathPhase.NONE) ? DEATH_LINE_HOLD_MS : DIALOGUE_HOLD_MS;
        int totalLineMs = line.length() * DIALOGUE_CHAR_MS + hold;
        float boxAlpha = 1f;
        if (dialogueIndex == 0) {
            boxAlpha *= clamp01(dialogueLineMillis / (float) DIALOGUE_FADE_IN_MS);
        }
        if (dialogueIndex == dscript.length - 1 && totalLineMs > DIALOGUE_FADE_OUT_MS) {
            boxAlpha *= clamp01((totalLineMs - dialogueLineMillis) / (float) DIALOGUE_FADE_OUT_MS);
        }
        if (boxAlpha < 1f) {
            g2d.setComposite(java.awt.AlphaComposite.getInstance(
                    java.awt.AlphaComposite.SRC_OVER, boxAlpha));
        }

        int cell = DIALOGUE_CELL;
        int charAdv = 6 * cell;                 // 5-wide glyph + 1 gap
        int boxMargin = 24;
        int maxTextW = Math.min(panelW - 2 * boxMargin, 760);
        int portraitH = 200;
        int gapNameText = 18;                   // padded space between name and text
        int gapImageName = gapNameText;         // icon→name gap matches name→text gap

        java.util.List<String> wrapped = wrapPixelText(line, maxTextW, charAdv);
        int nameH = 7 * cell;
        int textBlockH = wrapped.size() * (8 * cell) + cell;
        int contentH = portraitH + gapImageName + nameH + gapNameText + textBlockH;

        int centerX = panelW / 2;
        int blockTop = (panelH - boxMargin) - contentH;

        // Speaker portrait, drawn in SCREEN space as the top of the dialogue block so
        // it stays glued to the text regardless of the cinematic camera zoom/pan (the
        // earlier world-space anchor scrolled off-screen once the camera closed in on
        // the player). The survivor shows the scientist sprite; the ??? narrator shows
        // the bunny. ZOMBIE lines have no portrait.
        BufferedImage portrait = null;
        if (speaker.equals("SURVIVOR") && dialoguePortrait != null) {
            portrait = dialoguePortrait;
        } else if ((speaker.equals("???") || speaker.equals("THE HAREBINGER"))
                && !bunnyIdleFrames.isEmpty()) {
            // Animate the narrator's idle loop so the bunny feels alive while it talks. The
            // Harebinger IS the narrator embodied, so it reuses the same bunny portrait.
            int fi = (int) ((dialogueLineMillis / BUNNY_FRAME_MS) % bunnyIdleFrames.size());
            portrait = bunnyIdleFrames.get(Math.min(fi, bunnyIdleFrames.size() - 1));
        }
        if (portrait != null) {
            Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            int pw = Math.round(portraitH * (portrait.getWidth()
                    / (float) portrait.getHeight()));
            int scx = centerX;
            int scy = blockTop + portraitH / 2;
            g2d.drawImage(portrait, scx - pw / 2, scy - portraitH / 2, pw, portraitH, null);
            if (prev != null) {
                g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
            }
        }

        // Speaker name, centred above the text. SURVIVOR (and the ??? / Harebinger) read blue.
        java.awt.Color nameColor =
                (speaker.equals("???") || speaker.equals("THE HAREBINGER")
                        || speaker.equals("SURVIVOR"))
                        ? new java.awt.Color(120, 210, 255)
                        : new java.awt.Color(150, 255, 150);
        int nameTop = blockTop + portraitH + gapImageName;
        int nameW = speaker.length() * charAdv - cell;
        drawPixelText(g2d, speaker, centerX - nameW / 2, nameTop,
                cell, nameColor, 0, false, 0, 0);

        // Dialogue text: the characters wave (slowly) while the line is being typed, then
        // the wave damps out over {@link #DIALOGUE_WAVE_MS} once the reveal is complete.
        int revealed = dialogueLineMillis / DIALOGUE_CHAR_MS;
        int textTop = nameTop + nameH + gapNameText;
        int revealDurMs = line.length() * DIALOGUE_CHAR_MS;
        int waveElapsed = dialogueLineMillis - revealDurMs;
        float amp;
        if (waveElapsed < 0) {
            amp = cell;                       // still typing: full wave
        } else if (waveElapsed <= DIALOGUE_WAVE_MS) {
            amp = cell * (1f - waveElapsed / (float) DIALOGUE_WAVE_MS);
        } else {
            amp = 0f;                          // settled: done
        }
        float seconds = dialogueLineMillis / 1000f;
        int budget = revealed;
        for (int li = 0; li < wrapped.size(); li++) {
            String seg = wrapped.get(li);
            int show = Math.max(0, Math.min(seg.length(), budget));
            int lineTop = textTop + li * (8 * cell);
            int lineW = seg.length() * charAdv - cell;
            int lineX = centerX - lineW / 2;
            drawPixelTextWavy(g2d, seg, lineX, lineTop, cell,
                    new java.awt.Color(236, 240, 248), show, seconds, li, amp);
            // Finale: paint the announced word ("Harebinger") in animated rainbow over the
            // normal (white) wavy glyphs, matching the same per-char wave offset and reveal.
            if (finaleRainbowToken != null) {
                int tokIdx = seg.indexOf(finaleRainbowToken);
                if (tokIdx >= 0) {
                    int tokEnd = tokIdx + finaleRainbowToken.length();
                    for (int i = tokIdx; i < tokEnd && i < show; i++) {
                        char ch = seg.charAt(i);
                        if (ch == ' ') {
                            continue;
                        }
                        float hue = (((i - tokIdx) * 0.12f + dialogueLineMillis / 1000f * 0.6f) % 1f + 1f) % 1f;
                        java.awt.Color rc = java.awt.Color.getHSBColor(hue, 0.95f, 1f);
                        rc = new java.awt.Color(rc.getRed(), rc.getGreen(), rc.getBlue(),
                                (int) (255 * boxAlpha));
                        int dy = (int) Math.round(Math.sin(seconds * 2f + i * 0.5f + li * 1.0f) * amp);
                        drawGlyph(g2d, ch, lineX + i * charAdv, lineTop + dy, cell, rc);
                    }
                }
            }
            budget -= seg.length();
            if (budget < 0) {
                break;
            }
        }
        g2d.setComposite(baseComposite);
    }

    /** Wraps text into lines whose pixel width fits {@code maxWidthPx}. */
    private java.util.List<String> wrapPixelText(String text, int maxWidthPx, int charAdv) {
        java.util.List<String> out = new java.util.ArrayList<>();
        String[] words = text.split(" ");
        StringBuilder cur = new StringBuilder();
        for (String w : words) {
            String attempt = cur.length() == 0 ? w : cur + " " + w;
            if (attempt.length() * charAdv <= maxWidthPx || cur.length() == 0) {
                cur.setLength(0);
                cur.append(attempt);
            } else {
                out.add(cur.toString());
                cur.setLength(0);
                cur.append(w);
            }
        }
        if (cur.length() > 0) {
            out.add(cur.toString());
        }
        return out;
    }

    /**
     * Draws {@code s} as 5x7 pixel-font block text starting at (x, top). Each visible
     * character is offset vertically by a travelling sine whose amplitude {@code amp} (in
     * screen px) is driven externally so the wave runs once and then settles flat; {@code
     * maxChars} limits how many characters are drawn (typewriter reveal).
     */
    private void drawPixelTextWavy(Graphics2D g2d, String s, int x, int top, int cell,
                                   java.awt.Color color, int maxChars, float seconds, int lineIdx,
                                   float amp) {
        int pen = x;
        int n = Math.min(s.length(), maxChars);
        for (int i = 0; i < n; i++) {
            char ch = s.charAt(i);
            if (ch != ' ') {
                int dy = (int) Math.round(Math.sin(seconds * 2f + i * 0.5f + lineIdx * 1.0f) * amp);
                drawGlyph(g2d, ch, pen, top + dy, cell, color);
            }
            pen += 6 * cell;
        }
    }

    /** Straight (non-wavy) pixel text used for the speaker name. */
    private void drawPixelText(Graphics2D g2d, String s, int x, int top, int cell,
                               java.awt.Color color, int unused1, boolean unused2,
                               int unused3, int unused4) {
        int pen = x;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch != ' ') {
                drawGlyph(g2d, ch, pen, top, cell, color);
            }
            pen += 6 * cell;
        }
    }

    /** Stamps a single 5x7 glyph (low 5 bits per row = pixels left-to-right). */
    private void drawGlyph(Graphics2D g2d, char ch, int x, int top, int cell,
                           java.awt.Color color) {
        int[] rows = pixelFontRows(Character.toUpperCase(ch));
        java.awt.Color prev = g2d.getColor();
        g2d.setColor(color);
        for (int r = 0; r < 7; r++) {
            int bits = rows[r];
            for (int c = 0; c < 5; c++) {
                if (((bits >> (4 - c)) & 1) == 1) {
                    g2d.fillRect(x + c * cell, top + r * cell, cell, cell);
                }
            }
        }
        g2d.setColor(prev);
    }

    /** Returns the 7 row-bitmaps (low 5 bits used) for a glyph; blank for unknown chars. */
    private static int[] pixelFontRows(char ch) {
        switch (ch) {
            case 'A': return new int[]{14,17,17,31,17,17,17};
            case 'B': return new int[]{30,17,17,30,17,17,30};
            case 'C': return new int[]{14,17,16,16,16,17,14};
            case 'D': return new int[]{28,18,17,17,17,18,28};
            case 'E': return new int[]{31,16,16,30,16,16,31};
            case 'F': return new int[]{31,16,16,30,16,16,16};
            case 'G': return new int[]{14,17,16,23,17,17,15};
            case 'H': return new int[]{17,17,17,31,17,17,17};
            case 'I': return new int[]{31,4,4,4,4,4,31};
            case 'J': return new int[]{7,2,2,2,2,18,12};
            case 'K': return new int[]{17,18,20,24,20,18,17};
            case 'L': return new int[]{16,16,16,16,16,16,31};
            case 'M': return new int[]{17,27,21,21,17,17,17};
            case 'N': return new int[]{17,25,21,19,17,17,17};
            case 'O': return new int[]{14,17,17,17,17,17,14};
            case 'P': return new int[]{30,17,17,30,16,16,16};
            case 'Q': return new int[]{14,17,17,17,21,18,13};
            case 'R': return new int[]{30,17,17,30,20,18,17};
            case 'S': return new int[]{15,16,16,14,1,1,30};
            case 'T': return new int[]{31,4,4,4,4,4,4};
            case 'U': return new int[]{17,17,17,17,17,17,14};
            case 'V': return new int[]{17,17,17,17,17,10,4};
            case 'W': return new int[]{17,17,17,21,21,27,17};
            case 'X': return new int[]{17,17,10,4,10,17,17};
            case 'Y': return new int[]{17,17,10,4,4,4,4};
            case 'Z': return new int[]{31,1,2,4,8,16,31};
            case '0': return new int[]{14,17,19,21,25,17,14};
            case '1': return new int[]{4,12,4,4,4,4,14};
            case '2': return new int[]{14,17,1,6,8,16,31};
            case '3': return new int[]{31,2,4,2,1,17,14};
            case '4': return new int[]{2,6,10,18,31,2,2};
            case '5': return new int[]{31,16,30,1,1,17,14};
            case '6': return new int[]{6,8,16,30,17,17,14};
            case '7': return new int[]{31,1,2,4,8,8,8};
            case '8': return new int[]{14,17,17,14,17,17,14};
            case '9': return new int[]{14,17,17,15,1,2,12};
            case '.': return new int[]{0,0,0,0,0,4,4};
            case ',': return new int[]{0,0,0,0,4,4,8};
            case '!': return new int[]{4,4,4,4,4,0,4};
            case '?': return new int[]{14,17,1,6,4,0,4};
            case '\'': return new int[]{4,4,0,0,0,0,0};
            case '-': return new int[]{0,0,0,31,0,0,0};
            case ':': return new int[]{0,4,4,0,4,4,0};
            case '/': return new int[]{1,1,2,4,8,16,16};
            default:  return new int[]{0,0,0,0,0,0,0};
        }
    }

    /**
     * Draws the damage vignette: a translucent red radial that is clear in the middle and
     * red at the screen edges. The edge strength scales with missing health (so the screen
     * reads redder as the survivor is hurt), and spikes briefly via {@code hitFlashMillis}
     * each time a hit lands. A faint full-frame red tint also grows with missing health.
     */
    private void paintDamageVignette(Graphics2D g2d, int panelW, int panelH) {
        float missing = 1f - player.getHealthRatio();           // 0 (full) -> 1 (near dead)
        float flash = hitFlashMillis > 0 ? hitFlashMillis / (float) HIT_FLASH_DURATION : 0f;

        // Pixelated vignette: instead of a smooth radial gradient we fill a coarse grid of
        // chunky squares whose red alpha ramps from clear at the centre to strong at the
        // edges. Strength rises with missing health and spikes on a hit (flash), giving a
        // retro blocky "hurt" border rather than a soft glow.
        final int CELL = 16;
        float cx = panelW / 2f;
        float cy = panelH / 2f;
        float maxDist = (float) Math.hypot(cx, cy);
        int baseStrength = (int) Math.min(235f, 70f * missing + 175f * flash + 22f);
        for (int gy = 0; gy < panelH; gy += CELL) {
            for (int gx = 0; gx < panelW; gx += CELL) {
                float dx = (gx + CELL / 2f) - cx;
                float dy = (gy + CELL / 2f) - cy;
                float d = (float) Math.hypot(dx, dy) / maxDist; // 0 centre -> ~1 corner
                // Quantise so the ramp is banded/blocky, and only show the outer region.
                if (d < 0.45f) {
                    continue;
                }
                float band = Math.min(1f, (d - 0.45f) / 0.55f);
                band = (int) (band * 5f) / 5f; // 5 coarse steps
                int a = (int) (baseStrength * band);
                if (a <= 0) {
                    continue;
                }
                g2d.setColor(new java.awt.Color(190, 0, 0, a));
                int w = Math.min(CELL, panelW - gx);
                int h = Math.min(CELL, panelH - gy);
                g2d.fillRect(gx, gy, w, h);
            }
        }

        // Pixel rim while the hit flash is active: a single-cell-thick border of squares
        // along the screen edge, painted in ONE pass over the grid so corner cells are
        // never double-blended (the old two-loop version overlapped at the corners,
        // making the border look too wide and lumpy). Alpha is quantised so the fade
        // steps down in chunky pixel-art bands.
        if (flash > 0f) {
            int a = (int) (200f * flash);
            a = (a / 25) * 25;
            if (a > 0) {
                g2d.setColor(new java.awt.Color(255, 60, 60, a));
                for (int gy = 0; gy < panelH; gy += CELL) {
                    for (int gx = 0; gx < panelW; gx += CELL) {
                        boolean edge = gx < CELL || gx + CELL >= panelW
                                || gy < CELL || gy + CELL >= panelH;
                        if (edge) {
                            int w = Math.min(CELL, panelW - gx);
                            int h = Math.min(CELL, panelH - gy);
                            g2d.fillRect(gx, gy, w, h);
                        }
                    }
                }
            }
        }
    }

    /**
     * Draws the on-death screen: a semi-transparent red wash that fades in, then the
     * heart-pop strip plays big in the centre once the corpse's flicker finishes. Adds a
     * radial glow, an overshoot "pop" scale and an expanding shockwave ring for flair.
     */
    private void paintDeathScreen(Graphics2D g2d, int panelW, int panelH) {
        // Fade the red wash in over DEATH_FADE_IN_MS, then hold.
        float fade = Math.min(1f, deathOverlayMillis / (float) DEATH_FADE_IN_MS);
        g2d.setColor(new java.awt.Color(120, 0, 0, (int) (150f * fade)));
        g2d.fillRect(0, 0, panelW, panelH);

        if (heartFrames.isEmpty()) {
            return;
        }
        int heartElapsed = deathOverlayMillis - HEART_START_DELAY;
        if (heartElapsed < 0) {
            return; // wait for the flicker + small delay before the heart pops
        }

        int frameIdx = Math.min(heartFrames.size() - 1, heartElapsed / HEART_FRAME_MS);
        BufferedImage heart = heartFrames.get(frameIdx);

        float cx = panelW / 2f;
        float cy = panelH / 2f;
        float base = Math.min(panelW, panelH) * 0.34f;

        // Overshoot "pop" scale in the first ~420ms, then a gentle idle pulse.
        float appear = Math.min(1f, heartElapsed / 420f);
        float scale = easeOutBack(appear);
        if (appear >= 1f) {
            scale *= 1f + 0.04f * (float) Math.sin((heartElapsed - 420f) / 260f);
        }
        float size = base * scale;
        if (size < 1f) {
            size = 1f;
        }

        // Soft glow behind the heart.
        float glowR = size * 0.95f;
        java.awt.Color glowClear = new java.awt.Color(255, 120, 120, 0);
        java.awt.Color glow = new java.awt.Color(255, 90, 90, (int) (150f * appear));
        g2d.setPaint(new java.awt.RadialGradientPaint(cx, cy, Math.max(1f, glowR),
                new float[] { 0f, 1f }, new java.awt.Color[] { glow, glowClear }));
        g2d.fill(new java.awt.geom.Ellipse2D.Float(cx - glowR, cy - glowR, glowR * 2, glowR * 2));

        // Expanding pixel-art shockwave ring for the first ~700ms: instead of a smooth
        // anti-aliased oval we stamp chunky squares around the circumference so the
        // effect matches the retro pixel style. The step grows as the ring expands.
        if (heartElapsed < 700) {
            float ringP = heartElapsed / 700f;
            int ringA = (int) (180f * (1f - ringP));
            int cell = Math.max(4, (int) (size * 0.05f));
            // Snap the expanding radius to whole cell steps so the shockwave jumps in
            // discrete pixel increments (pixel animation) rather than sliding smoothly.
            int ringR = (int) Math.round(size * (0.6f + 1.2f * ringP) / cell) * cell;
            g2d.setColor(new java.awt.Color(255, 210, 210, ringA));
            int steps = Math.max(12, (int) Math.round(2f * Math.PI * ringR / Math.max(1, cell)));
            int icx = (int) cx;
            int icy = (int) cy;
            for (int i = 0; i < steps; i++) {
                double ang = (i / (double) steps) * Math.PI * 2.0;
                int px = icx + (int) Math.round(Math.cos(ang) * ringR) - cell / 2;
                int py = icy + (int) Math.round(Math.sin(ang) * ringR) - cell / 2;
                g2d.fillRect(px, py, cell, cell);
            }
        }

        // The heart itself, crisp pixel art (nearest-neighbour) centred.
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g2d.drawImage(heart, (int) (cx - size / 2f), (int) (cy - size / 2f),
                (int) size, (int) size, null);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    }

    /**
     * Renders the heart minigame overlay for the death→reanimate flow. A persistent red
     * wash sits under everything. During {@link DeathPhase#MINIGAME} a clickable heart is
     * drawn "filling with blood" from the bottom according to {@link #heartFill}, with a
     * pulsing glow and a pixel-font prompt; {@link #heartClickRect} records its bounds for
     * click hit-testing. No heart is shown during the dialogue/return/resume phases.
     */
    private void paintDeathSequence(Graphics2D g2d, int panelW, int panelH) {
        if (deathPhase == DeathPhase.NONE) {
            return;
        }
        // Red wash fades in over the death fade window, then holds; fades back out on resume.
        float fade = Math.min(1f, deathWashMillis / (float) DEATH_FADE_IN_MS);
        g2d.setColor(new java.awt.Color(120, 0, 0, (int) (150f * fade)));
        g2d.fillRect(0, 0, panelW, panelH);

        // The heart is on-screen (and clickable) during the narrator dialogue AND the
        // minigame so it's visible the whole time the player is filling it.
        if (deathPhase != DeathPhase.DIALOGUE && deathPhase != DeathPhase.MINIGAME) {
            return; // return / resume: wash already cleared, survivor flickers back
        }

        if (heartFrames.isEmpty()) {
            return;
        }
        BufferedImage heart = heartFrames.get(heartFrames.size() - 1);
        float cx = panelW / 2f;
        float cy = panelH / 2f;
        float base = Math.min(panelW, panelH) * 0.30f;
        // Gentle idle pulse while the player works.
        float scale = 1f + 0.05f * (float) Math.sin(deathPhaseMillis / 240f);
        float size = base * scale;
        if (size < 1f) {
            size = 1f;
        }

        // Soft glow behind the heart.
        float glowR = size * 0.95f;
        java.awt.Color glowClear = new java.awt.Color(255, 120, 120, 0);
        java.awt.Color glow = new java.awt.Color(255, 90, 90, 150);
        g2d.setPaint(new java.awt.RadialGradientPaint(cx, cy, Math.max(1f, glowR),
                new float[] { 0f, 1f }, new java.awt.Color[] { glow, glowClear }));
        g2d.fill(new java.awt.geom.Ellipse2D.Float(cx - glowR, cy - glowR, glowR * 2, glowR * 2));

        // Heart filled with blood from the bottom up to heartFill. Render the heart into
        // an offscreen so SRC_ATOP tints only its opaque pixels, then blit it back crisp.
        int hs = (int) size;
        BufferedImage canvas = new BufferedImage(hs, hs, BufferedImage.TYPE_INT_ARGB);
        Graphics2D cg = canvas.createGraphics();
        cg.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        cg.drawImage(heart, 0, 0, hs, hs, null);
        if (heartFill > 0f) {
            cg.setComposite(java.awt.AlphaComposite.SrcAtop);
            int fillH = Math.round(hs * heartFill);
            cg.setColor(new java.awt.Color(200, 20, 30));
            cg.fillRect(0, hs - fillH, hs, fillH);
        }
        cg.dispose();
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g2d.drawImage(canvas, (int) (cx - size / 2f), (int) (cy - size / 2f), hs, hs, null);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);

        heartClickRect = new java.awt.Rectangle((int) (cx - size / 2f),
                (int) (cy - size / 2f), hs, hs);

        // Death-flow buttons. SKIP only while the narrator is still talking; QUIT is
        // always available so the player can abandon the run from either screen. They
        // sit in the bottom-right corner, mirroring the intro cinematic's SKIP button.
        paintDeathFlowButtons(g2d, panelW, panelH);
    }

    /**
     * Draws the SKIP / QUIT buttons shown over the death→reanimate screens. SKIP jumps
     * past the narrator dialogue straight into the heart-fill minigame and is shown only
     * during {@link DeathPhase#DIALOGUE}; QUIT abandons the run and returns to the title
     * and is shown during both {@link DeathPhase#DIALOGUE} and {@link DeathPhase#MINIGAME}.
     * Stores the hit-rects as volatiles for {@link #handlePlayingClick}.
     */
    private void paintDeathFlowButtons(Graphics2D g2d, int panelW, int panelH) {
        // SKIP sits bottom-LEFT, QUIT bottom-RIGHT so the two never overlap and the
        // heart stays clear in the centre. Both use the same button style (primary=false)
        // so the label font size is identical across the pair. QUIT always shows; SKIP only
        // during the narrator dialogue.
        final int w = 150, h = 44, margin = 22;
        deathQuitButtonRect = new java.awt.Rectangle(
                panelW - margin - w, panelH - margin - h, w, h);
        if (deathPhase == DeathPhase.DIALOGUE) {
            deathSkipButtonRect = new java.awt.Rectangle(
                    margin, panelH - margin - h, w, h);
            paintPixelButton(g2d, deathSkipButtonRect, "SKIP", 255, false);
            paintPixelButton(g2d, deathQuitButtonRect, "QUIT", 255, false);
        } else if (deathPhase == DeathPhase.MINIGAME) {
            deathSkipButtonRect = new java.awt.Rectangle();
            paintPixelButton(g2d, deathQuitButtonRect, "QUIT", 255, false);
        } else {
            deathSkipButtonRect = new java.awt.Rectangle();
            deathQuitButtonRect = new java.awt.Rectangle();
        }
    }

    /** Back-easing for the heart's overshoot "pop" (grows past 1 then settles). */
    private static float easeOutBack(float x) {
        final float c1 = 1.70158f;
        final float c3 = c1 + 1f;
        float p = x - 1f;
        return 1f + c3 * p * p * p + c1 * p * p;
    }

    /**
     * TEMP debug helper: draws a crosshair at the mouse and labels it with the
     * corresponding map-image pixel coordinates (the units used by the Player
     * constructor) plus the raw panel coordinates.
     */
    private void paintCoordOverlay(Graphics2D g2d, int panelW, int panelH) {
        // Always-present legend in the top-left telling the user what they see.
        g2d.setFont(getFont().deriveFont(12f));
        String legend = "Hover = map coords | H toggles";
        java.awt.FontMetrics fm = g2d.getFontMetrics();
        g2d.setColor(new java.awt.Color(0, 0, 0, 160));
        g2d.fillRoundRect(6, 6, fm.stringWidth(legend) + 12, fm.getHeight() + 6, 8, 8);
        g2d.setColor(java.awt.Color.WHITE);
        g2d.drawString(legend, 12, 6 + fm.getAscent() + 3);

        int mx = mousePanelX;
        int my = mousePanelY;
        if (mx < 0 || my < 0) {
            return;
        }

        // Convert panel -> map-image pixel space.
        int mapX = (int) Math.round((mx - offsetX) / scale);
        int mapY = (int) Math.round((my - offsetY) / scale);

        g2d.setColor(new java.awt.Color(255, 64, 64, 200));
        // Crosshair spanning the panel.
        g2d.drawLine(mx, 0, mx, panelH);
        g2d.drawLine(0, my, panelW, my);
        // Small ring at the cursor.
        g2d.drawOval(mx - 4, my - 4, 8, 8);

        String label = "map (" + mapX + ", " + mapY + ")  panel (" + mx + ", " + my + ")";
        java.awt.FontMetrics lfm = g2d.getFontMetrics();
        int pad = 6;
        int boxW = lfm.stringWidth(label) + pad * 2;
        int boxH = lfm.getHeight() + pad;
        // Position the box near the cursor, flipping to stay on-screen.
        int bx = mx + 12;
        int by = my + 12;
        if (bx + boxW > panelW) bx = mx - 12 - boxW;
        if (by + boxH > panelH) by = my - 12 - boxH;

        g2d.setColor(new java.awt.Color(0, 0, 0, 200));
        g2d.fillRoundRect(bx, by, boxW, boxH, 8, 8);
        g2d.setColor(java.awt.Color.YELLOW);
        g2d.drawString(label, bx + pad, by + lfm.getAscent() + pad / 2);
    }

    // ======================================================================
    // Title screen (8-bit wavy logo + blood, fog-shrouded Narrator bunny,
    // fade-in Play / Update Log / Credits buttons, then a fade-to-black
    // handoff that zooms the camera into the intro dialogue).
    // ======================================================================

    /** Title-screen button rectangles, recomputed each paint so click handling matches. */
    private volatile java.awt.Rectangle playButtonRect = new java.awt.Rectangle();
    private volatile java.awt.Rectangle updateButtonRect = new java.awt.Rectangle();
    private volatile java.awt.Rectangle creditsButtonRect = new java.awt.Rectangle();
    private volatile java.awt.Rectangle backButtonRect = new java.awt.Rectangle();

    private static final int BTN_W = 260;
    private static final int BTN_H = 62;
    private static final int BTN_GAP = 18;

    /** Draws the appropriate title-screen view based on the current state. */
    /**
     * Victory screen (title-style): "YOU WON" in continuous wavy rainbow at the logo
     * size, "for now..." as static pixel text beneath it, the coins stat, and
     * RESTART / QUIT buttons with the title button metrics.
     */
    private void paintVictoryScreen(Graphics2D g2d, int panelW, int panelH) {
        float seconds = victoryMillis / 1000f;
        // Same font-size formula as the title logo.
        String s = "YOU WON";
        int charCount = s.length();
        int fitCell = (int) ((panelW * 0.92) / (6.0 * charCount));
        int cell = Math.max(2, Math.min(fitCell, 7));
        int charAdv = 6 * cell;
        int topY = (int) (panelH * 0.34);
        int lineW = charCount * charAdv - cell;
        int x = panelW / 2 - lineW / 2;
        // Continuous wavy rainbow, glyph-by-glyph (the same per-glyph pattern the
        // dialogue uses for its rainbow tokens), with a 1-cell black outline.
        java.awt.Color ink = new java.awt.Color(6, 6, 10);
        int[][] out = { { cell, 0 }, { -cell, 0 }, { 0, cell }, { 0, -cell } };
        for (int pass = 0; pass < 5; pass++) {
            int ox = pass < 4 ? out[pass][0] : 0;
            int oy = pass < 4 ? out[pass][1] : 0;
            for (int i = 0; i < charCount; i++) {
                char ch = s.charAt(i);
                if (ch == ' ') {
                    continue;
                }
                java.awt.Color c = pass < 4
                        ? ink
                        : java.awt.Color.getHSBColor(
                                ((i * 0.12f + seconds * 0.6f) % 1f + 1f) % 1f, 0.95f, 1f);
                int dy = (int) Math.round(Math.sin(seconds * 2f + i * 0.5f) * cell * 0.6f);
                drawGlyph(g2d, ch, x + ox + i * charAdv, topY + oy + dy, cell, c);
            }
        }
        // "for now..." — static, smaller, under the rainbow title.
        int subCell = Math.max(2, cell - 2);
        String sub = "for now...";
        int subW = sub.length() * (6 * subCell) - subCell;
        drawPixelText(g2d, sub, panelW / 2 - subW / 2, topY + 9 * cell, subCell,
                new java.awt.Color(150, 156, 170), 0, false, 0, 0);
        // Stats: a spinning coin image right next to "COINS COLLECTED: N", centred as one unit.
        int statCell = Math.max(2, cell - 1);
        int statY = (int) (panelH * 0.54);
        String stat = "COINS COLLECTED: " + Integer.toString(coinsCollected);
        int statW = stat.length() * (6 * statCell) - statCell;
        int coinSize = statCell * 12; // square, a touch taller than the text line
        int gap = statCell * 4;
        int totalW = coinSize + gap + statW;
        int coinX = panelW / 2 - totalW / 2;
        if (!coinSpin.isEmpty()) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            BufferedImage coin = coinSpin.get(
                    (int) ((victoryMillis / 90) % coinSpin.size()));
            int ch = Math.max(1, Math.round(coinSize * (coin.getHeight() / (float) coin.getWidth())));
            g2d.drawImage(coin, coinX, statY + (statCell * 7 - ch) / 2, coinSize, ch, null);
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        }
        drawPixelText(g2d, stat, coinX + coinSize + gap, statY, statCell,
                new java.awt.Color(236, 240, 248), 0, false, 0, 0);
        // RESTART / QUIT side by side on the SAME row, centred as a pair.
        int alpha = fadeAlpha(victoryMillis - 600, BTN_FADE_MS);
        int bw = BTN_W;
        int bh = BTN_H;
        int by = (int) (panelH * 0.68);
        victoryRestartRect = new java.awt.Rectangle(
                panelW / 2 - BTN_GAP / 2 - bw, by, bw, bh);
        victoryQuitRect = new java.awt.Rectangle(
                panelW / 2 + BTN_GAP / 2, by, bw, bh);
        if (alpha > 0) {
            paintPixelButton(g2d, victoryRestartRect, "RESTART", alpha, true, 4);
            paintPixelButton(g2d, victoryQuitRect, "QUIT", alpha, false, 4);
        }
    }

    private void paintTitleScreen(Graphics2D g2d) {
        int panelW = getWidth();
        int panelH = getHeight();
        // Deep, near-black backdrop so the blood and fog read against it.
        g2d.setColor(new java.awt.Color(7, 8, 14));
        g2d.fillRect(0, 0, panelW, panelH);

        switch (state) {
            case UPDATE_LOG:
                paintUpdateLog(g2d, panelW, panelH);
                return;
            case CREDITS:
                paintCredits(g2d, panelW, panelH);
                return;
            case VICTORY:
                paintVictoryScreen(g2d, panelW, panelH);
                return;
            case TITLE:
            case TRANSITION:
            default:
                paintTitleMain(g2d, panelW, panelH);
                // Fade-to-black wash on the way into gameplay.
                if (state == GameState.TRANSITION) {
                    float a = Math.min(1f, transitionMillis / (float) TRANSITION_MS);
                    g2d.setColor(new java.awt.Color(0, 0, 0, (int) (a * 255)));
                    g2d.fillRect(0, 0, panelW, panelH);
                }
                return;
        }
    }

    /** The main menu: wavy bleeding logo, fogged Narrator bunny, fading buttons. */
    private void paintTitleMain(Graphics2D g2d, int panelW, int panelH) {
        paintTitleLogo(g2d, panelW, panelH);
        paintNarratorBunny(g2d, panelW, panelH);
        paintTitleButtons(g2d, panelW, panelH);
    }

    /**
     * The 8-bit title on ONE line: "NATIONZ: RETRIBUTION PROTOCOL", sized to fit the
     * panel width. It reveals with a quick typewriter pass and then keeps a continuous
     * travelling wave, drawn as crisp red glyphs with a 1-cell black outline (retro, not
     * blurred). Animated blood drips hang from the baseline of the letters.
     */
    private void paintTitleLogo(Graphics2D g2d, int panelW, int panelH) {
        String s = "NATIONZ: RETRIBUTION PROTOCOL";
        int charCount = s.length();
        // Pick a pixel cell size so the whole line fits ~92% of the width, clamped for
        // retro legibility (never a blurry giant, never a hairline).
        int fitCell = (int) ((panelW * 0.92) / (6.0 * charCount));
        int cell = Math.max(2, Math.min(fitCell, 7));
        int charAdv = 6 * cell;
        // Typewriter reveal.
        int revealed = (int) Math.min(charCount,
                (titleMillis / (float) TITLE_REVEAL_MS) * charCount);

        int topY = (int) (panelH * 0.15);
        int lineW = charCount * charAdv - cell;
        int x = panelW / 2 - lineW / 2;
        float seconds = titleMillis / 1000f;
        int show = Math.max(0, Math.min(charCount, revealed));

        // Blood first so it reads as flowing out from behind the letters.
        if (state == GameState.TITLE) {
            paintTitleBlood(g2d, s, x, topY, cell, charAdv, show);
        }
        // ONE clean title: a 1-cell black outline in the 4 cardinal directions then a
        // single solid red glyph fill on top. No stacked highlight passes, so there are no
        // overlapping ghost copies of the name.
        java.awt.Color ink = new java.awt.Color(6, 6, 10);
        drawPixelTextWavy(g2d, s, x + cell, topY, cell, ink, show, seconds, 0, cell * 0.6f);
        drawPixelTextWavy(g2d, s, x - cell, topY, cell, ink, show, seconds, 0, cell * 0.6f);
        drawPixelTextWavy(g2d, s, x, topY + cell, cell, ink, show, seconds, 0, cell * 0.6f);
        drawPixelTextWavy(g2d, s, x, topY - cell, cell, ink, show, seconds, 0, cell * 0.6f);
        drawPixelTextWavy(g2d, s, x, topY, cell, new java.awt.Color(220, 36, 42),
                show, seconds, 0, cell * 0.6f);
    }

    /**
     * Animated blood: a congealed rim of blood along the letter baseline sheds circular
     * pixel-art droplets that fall away and reset. No vertical drip lines: every droplet
     * is a blocky (8-bit) disc. Droplets vary size, tone, horizontal origin and fall
     * speed so the bleed reads as chunky NES gore rather than a soft gradient.
     */
    private void paintTitleBlood(Graphics2D g2d, String s, int x, int top, int cell,
                                 int charAdv, int show) {
        java.awt.Color prev = g2d.getColor();
        Object prevAA = g2d.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_OFF);
        java.awt.Color blood = new java.awt.Color(184, 16, 22);
        java.awt.Color bloodDark = new java.awt.Color(96, 4, 8);
        java.awt.Color bloodHi = new java.awt.Color(224, 56, 60);
        int baseY = top + 7 * cell;                 // just under the glyphs
        // A thin congealed rim of blood along the baseline so droplets start from a source.
        g2d.setColor(bloodDark);
        g2d.fillRect(x, baseY - cell, show * charAdv, cell);

        // Quantise to a coarse pixel grid so the discs read as 8-bit, not vector-perfect.
        int q = Math.max(1, cell / 2);
        for (int i = 0; i < show; i++) {
            if (s.charAt(i) == ' ') {
                continue;
            }
            // Roughly every 2nd glyph bleeds, using a per-letter pseudo-random source col.
            if ((i * 7 + 3) % 5 >= 3) {
                continue;
            }
            int colOffset = ((i * 13) % 4) * cell;   // vary which column drips
            int dx = x + i * charAdv + colOffset + cell / 2;
            // Each droplet has its own cycle length + phase so they never sync up.
            long cyc = 1500L + (i * 211L) % 1400L;
            double phase = ((titleMillis + i * 613L) % cyc) / (double) cyc;
            // Spawn at the rim, then free-fall with a touch of gravity (easing the drop).
            double fall = phase * phase;             // 0..1 accelerating
            int dropDist = (int) Math.round(fall * (14 * cell));
            int dy = baseY + dropDist;
            // A couple pixel sizes per droplet for a lively spray.
            int r = cell + ((i * 3) % 3) * (cell / 2 + 1);
            java.awt.Color tone = (i % 3 == 0) ? bloodDark : blood;
            drawPixelDisc(g2d, (dx / q) * q, (dy / q) * q, Math.max(q, (r / q) * q),
                    tone, q);
            // Tiny bright specular pixel near the top-left of each disc for depth.
            drawPixelDisc(g2d, (dx / q) * q - r / 2, (dy / q) * q - r / 2,
                    Math.max(q, r / 3), bloodHi, q);
        }
        g2d.setColor(prev);
        if (prevAA != null) {
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, prevAA);
        }
    }

    /**
     * Fills a blocky, 8-bit circular disc centred at (cx, cy) with the given radius,
     * drawn on a {@code px}-sized pixel grid (no anti-aliasing) so it reads as a chunky
     * pixel-art droplet rather than a smooth vector circle.
     */
    private void drawPixelDisc(Graphics2D g2d, int cx, int cy, int radius,
                               java.awt.Color color, int px) {
        g2d.setColor(color);
        for (int yy = -radius; yy <= radius; yy += px) {
            for (int xx = -radius; xx <= radius; xx += px) {
                if (xx * xx + yy * yy <= radius * radius) {
                    g2d.fillRect(cx + xx, cy + yy, px, px);
                }
            }
        }
    }

    /**
     * Narrator bunny: stands at the horizontal CENTRE and idles (row 2). It simply fades
     * in in place; a realistic soft fog rolls across the upper third so its face stays
     * obscured. The whole 45x64 tile is drawn at a fixed size, nothing cropped.
     */
    private void paintNarratorBunny(Graphics2D g2d, int panelW, int panelH) {
        if (bunnyIdleFrames.isEmpty()) {
            return;
        }
        Object prev = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);

        // Full 45x64 tile drawn at a fixed size (nothing cropped); aspect kept exact.
        int drawH = 150;
        double aspect = (double) 45 / 64;               // tile is 45x64
        int drawW = (int) Math.round(drawH * aspect);
        int groundY = (int) (panelH * 0.66);             // fixed feet baseline (above buttons)

        // No walk: the bunny holds at the centre and plays its idle loop in place.
        int cx = panelW / 2;
        java.util.List<BufferedImage> frames = bunnyIdleFrames;
        int fi = (int) ((titleMillis / BUNNY_FRAME_MS) % frames.size());
        BufferedImage img = frames.get(Math.min(fi, frames.size() - 1));

        int bx = cx - drawW / 2;
        int by = groundY - drawH;
        // The narrator holds off until the Play button and the two secondary buttons
        // beneath it have fully faded in, then it fades in slowly in its place.
        int alpha = fadeAlpha(titleMillis - (BTN_SIDE_AT_MS + BTN_FADE_MS), BUNNY_FADE_IN_MS);
        if (alpha <= 0) {
            if (prev != null) {
                g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
            }
            return;
        }
        // Composite the bunny at its fade-in opacity via a translucent copy.
        BufferedImage tinted = new BufferedImage(drawW, drawH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D t2 = tinted.createGraphics();
        t2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        t2.setComposite(java.awt.AlphaComposite.getInstance(
                java.awt.AlphaComposite.SRC_OVER, alpha / 255f));
        t2.drawImage(img, 0, 0, drawW, drawH, null);
        t2.dispose();
        g2d.drawImage(tinted, bx, by, null);

        if (prev != null) {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prev);
        }
    }

    /**
     * Play (large, on top) then Update Log + Credits side-by-side beneath it. Each fades
     * in on its own cue: the logo reveals, then Play, then the two secondary buttons.
     */
    private void paintTitleButtons(Graphics2D g2d, int panelW, int panelH) {
        int cx = panelW / 2;
        int clusterTop = (int) (panelH * 0.74);
        int playY = clusterTop;
        int rowY = playY + BTN_H + BTN_GAP;
        int halfW = (BTN_W * 2 + BTN_GAP) / 2;

        playButtonRect = new java.awt.Rectangle(cx - BTN_W / 2, playY, BTN_W, BTN_H);
        updateButtonRect = new java.awt.Rectangle(cx - halfW, rowY, BTN_W, BTN_H);
        creditsButtonRect = new java.awt.Rectangle(cx - halfW + BTN_W + BTN_GAP, rowY, BTN_W, BTN_H);

        int playAlpha = fadeAlpha(titleMillis - BTN_PLAY_AT_MS, BTN_FADE_MS);
        int sideAlpha = fadeAlpha(titleMillis - BTN_SIDE_AT_MS, BTN_FADE_MS);

        paintPixelButton(g2d, playButtonRect, "PLAY", playAlpha, true);
        paintPixelButton(g2d, updateButtonRect, "UPDATE LOG", sideAlpha, false);
        paintPixelButton(g2d, creditsButtonRect, "CREDITS", sideAlpha, false);
    }

    /**
     * Draws one chunky 8-bit button at the given fade alpha (0 = invisible). The look is
     * deliberately retro/quantised to a base pixel unit {@code U}: a solid dark outline
     * with notched (stepped) corners, a bevelled highlight along the top/left and shadow
     * along the bottom/right, a dithered checkerboard face, and crisp pixel-font text. No
     * anti-aliasing or rounded corners, so it reads as hand-placed NES UI.
     */
    private void paintPixelButton(Graphics2D g2d, java.awt.Rectangle r, String label,
                                  int alpha, boolean primary) {
        paintPixelButton(g2d, r, label, alpha, primary, primary ? 4 : 3);
    }

    /**
     * As {@link #paintPixelButton(Graphics2D, java.awt.Rectangle, String, int, boolean)} but
     * with an explicit pixel-font cell so callers can make two buttons use the SAME label
     * size (e.g. the power-up Accept/Deny prompt, where Deny would otherwise render smaller).
     */
    private void paintPixelButton(Graphics2D g2d, java.awt.Rectangle r, String label,
                                  int alpha, boolean primary, int cell) {
        if (alpha <= 0) {
            return;
        }
        Object prevAA = g2d.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_OFF);

        final int U = 4; // base "pixel" of the button chrome
        int x = r.x, y = r.y, w = (r.width / U) * U, h = (r.height / U) * U;

        java.awt.Color outline = new java.awt.Color(6, 6, 10, alpha);
        java.awt.Color hi = primary
                ? new java.awt.Color(232, 96, 100, alpha)
                : new java.awt.Color(150, 168, 200, alpha);
        java.awt.Color face = primary
                ? new java.awt.Color(120, 12, 18, alpha)
                : new java.awt.Color(30, 36, 54, alpha);
        java.awt.Color shadow = primary
                ? new java.awt.Color(70, 4, 8, alpha)
                : new java.awt.Color(14, 17, 28, alpha);
        java.awt.Color dither = primary
                ? new java.awt.Color(150, 24, 30, alpha)
                : new java.awt.Color(44, 52, 74, alpha);
        java.awt.Color text = new java.awt.Color(240, 244, 252, alpha);

        // Full silhouette in the dark outline colour; the interior face is inset 1 unit so
        // a crisp 1-unit black pixel frame remains around every edge.
        g2d.setColor(outline);
        g2d.fillRect(x, y, w, h);

        // Interior face inset by 1 unit (the outline stays dark).
        int ix = x + U, iy = y + U, iw = w - 2 * U, ih = h - 2 * U;
        g2d.setColor(face);
        g2d.fillRect(ix, iy, iw, ih);
        // Checkerboard dither across the face (every other unit cell).
        g2d.setColor(dither);
        for (int cy = 0; cy < ih; cy += U) {
            for (int cx2 = 0; cx2 < iw; cx2 += U) {
                if ((((cy / U) + (cx2 / U)) & 1) == 0) {
                    g2d.fillRect(ix + cx2, iy + cy, U, U);
                }
            }
        }
        // Bevel: highlight on top+left, shadow on bottom+right (1 unit each).
        g2d.setColor(hi);
        g2d.fillRect(ix, iy, iw, U);
        g2d.fillRect(ix, iy, U, ih);
        g2d.setColor(shadow);
        g2d.fillRect(ix, iy + ih - U, iw, U);
        g2d.fillRect(ix + iw - U, iy, U, ih);

        // Pixel-font label, centred (cell size is supplied by the caller overload).
        int charAdv = 6 * cell;
        int tw = label.length() * charAdv - cell;
        int tx = x + (w - tw) / 2;
        int ty = y + (h - 7 * cell) / 2;
        drawPixelText(g2d, label, tx, ty, cell, text, 0, false, 0, 0);

        if (prevAA != null) {
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, prevAA);
        }
    }

    /**
     * Draws the power-up weapon-choice overlay (topmost, over the frozen world). While
     * {@link PowerUpStage#REVEALING} the centered PowerUpAnimationAsset plays (enlarged to
     * about {@link #POWERUP_REVEAL_FRAC} of the panel height, no further). While {@link
     * PowerUpStage#CHOOSING} it shows "POWER-UP:" then ONE of the three weapon names in a
     * rainbow-animated, wavy pixel font, with Accept / Deny pixel buttons beneath. Clears
     * both button rects when nothing is active so stale hits cannot leak into other states.
     */
    private void paintPowerUpOverlay(Graphics2D g2d, int panelW, int panelH) {
        if (powerUpStage == PowerUpStage.NONE) {
            powerUpAcceptRect = new java.awt.Rectangle();
            powerUpDenyRect = new java.awt.Rectangle();
            return;
        }
        // How far each layer is through its fade, by stage. The reveal animation and the
        // gray wash fade IN together; after a click the wash + prompt fade OUT while the
        // rest of the animation keeps playing.
        int split = Math.min(POWERUP_REVEAL_SPLIT, Math.max(1, powerUpReveal.size()));
        int lastFrame = Math.max(0, powerUpReveal.size() - 1);
        int washAlpha;
        int animFrame;
        float animFactor;   // 0..1 fade of the centered animation
        int promptAlpha;    // 0..255 fade of the title + weapon name + buttons
        switch (powerUpStage) {
            case REVEALING: {
                int bg = fadeAlpha(powerUpRevealClock, POWERUP_BG_FADE_MS);
                washAlpha = bg * 150 / 255;
                animFactor = bg / 255f;
                animFrame = Math.min(powerUpRevealClock / POWERUP_REVEAL_MS, split - 1);
                promptAlpha = 0;
                break;
            }
            case CHOOSING: {
                washAlpha = 150;
                animFactor = 1f;
                animFrame = split - 1; // hold the last pre-prompt frame in place
                promptAlpha = fadeAlpha(powerUpPromptMillis, POWERUP_PROMPT_FADE_MS);
                break;
            }
            case OUTRO: {
                int out = fadeAlpha(powerUpPromptMillis, POWERUP_PROMPT_FADE_MS);
                washAlpha = 150 - (150 * out / 255);
                animFactor = 1f;
                animFrame = Math.min(split + powerUpRevealClock / POWERUP_REVEAL_MS, lastFrame);
                promptAlpha = 255 - out;
                break;
            }
            default: { // WAITING: hold on the last frame and FADE it out (no hard cut)
                washAlpha = 0;
                animFrame = lastFrame;
                // powerUpRevealClock runs 0..POWERUP_RESUME_HOLD_MS here; ramp alpha down.
                animFactor = 1f - clamp01(powerUpRevealClock / (float) POWERUP_RESUME_HOLD_MS);
                promptAlpha = 0;
            }
        }
        if (animFrame < 0) {
            animFrame = 0;
        }

        // Gray wash behind everything (fades in with the animation, out on a click).
        if (washAlpha > 0) {
            Graphics2D wash = (Graphics2D) g2d.create();
            wash.setColor(new java.awt.Color(0, 0, 0, washAlpha));
            wash.fillRect(0, 0, panelW, panelH);
            wash.dispose();
        }

        // Centered reveal animation: stays fixed at its position (upper-centre) so the
        // prompt can sit below it. Fades in alongside the wash.
        if (animFactor > 0f && !powerUpReveal.isEmpty()) {
            Object prevInterp = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            BufferedImage img = powerUpReveal.get(Math.min(animFrame, lastFrame));
            int dh = Math.max(1, (int) Math.round(panelH * POWERUP_REVEAL_FRAC));
            int dw = Math.max(1, (int) Math.round(dh * (powerUpRevealAspect > 0f
                    ? powerUpRevealAspect : 1f)));
            int ax = panelW / 2 - dw / 2;
            int ay = (int) (panelH * 0.34) - dh / 2;
            java.awt.Composite prevComp = g2d.getComposite();
            g2d.setComposite(java.awt.AlphaComposite.getInstance(
                    java.awt.AlphaComposite.SRC_OVER, animFactor));
            g2d.drawImage(img, ax, ay, dw, dh, null);
            g2d.setComposite(prevComp);
            if (prevInterp != null) {
                g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prevInterp);
            }
        }

        // Title + ONE rainbow weapon name (one line) + Accept/Deny, below the animation.
        if (promptAlpha > 0) {
            int labelCell = 4;
            String title = "POWER-UP:";
            int ttw = title.length() * (6 * labelCell) - labelCell;
            drawPixelText(g2d, title, panelW / 2 - ttw / 2, (int) (panelH * 0.52),
                    labelCell,
                    new java.awt.Color(236, 240, 248, promptAlpha), 0, false, 0, 0);

            String weapon = (powerUpChoice >= 0 && powerUpChoice < POWERUP_WEAPONS.length)
                    ? POWERUP_WEAPONS[powerUpChoice] : "";
            int wCell = 5;
            int wAdv = 6 * wCell;
            int wtw = weapon.length() * wAdv - wCell;
            int wx = panelW / 2 - wtw / 2;
            int wy = (int) (panelH * 0.59);
            float seconds = powerUpPromptMillis / 1000f;
            // Rainbow: draw glyph-by-glyph with a hue cycling along the string and over time.
            int pen = wx;
            for (int i = 0; i < weapon.length(); i++) {
                char ch = weapon.charAt(i);
                if (ch != ' ') {
                    float hue = ((i * 0.09f + seconds * 0.6f) % 1f + 1f) % 1f;
                    java.awt.Color c = java.awt.Color.getHSBColor(hue, 0.95f, 1f);
                    c = new java.awt.Color(c.getRed(), c.getGreen(), c.getBlue(), promptAlpha);
                    int dy = (int) Math.round(Math.sin(seconds * 6f + i * 0.6f) * wCell * 1.2f);
                    drawGlyph(g2d, ch, pen, wy + dy, wCell, c);
                }
                pen += wAdv;
            }

            int bw = 170;
            int bh = 52;
            int gap = 40;
            int by = (int) (panelH * 0.68);
            powerUpAcceptRect = new java.awt.Rectangle(
                    panelW / 2 - gap / 2 - bw, by, bw, bh);
            powerUpDenyRect = new java.awt.Rectangle(
                    panelW / 2 + gap / 2, by, bw, bh);
            int btnCell = 4; // same label size for both buttons
            paintPixelButton(g2d, powerUpAcceptRect, "ACCEPT", promptAlpha, true, btnCell);
            paintPixelButton(g2d, powerUpDenyRect, "DENY", promptAlpha, false, btnCell);
        } else {
            powerUpAcceptRect = new java.awt.Rectangle();
            powerUpDenyRect = new java.awt.Rectangle();
        }
    }

    /** Update Log sub-view: a scrolling-feel change list with a Back button. */
    private void paintUpdateLog(Graphics2D g2d, int panelW, int panelH) {
        int cell = 4;
        String title = "UPDATE LOG";
        int tw = title.length() * (6 * cell) - cell;
        drawPixelText(g2d, title, panelW / 2 - tw / 2, (int) (panelH * 0.10),
                cell, new java.awt.Color(210, 40, 46), 0, false, 0, 0);

        String[] entries = {
            "- CREATED INITIAL MAP",
            "- DEVELOPED NARRATOR DIALOGUE",
            "- DESIGNED WAVE-BASED SYSTEM",
            "- ADDED ENEMY VARIANTS",
            "- ADDED ENEMY ATTACK MECHANICS",
            "- ADDED COINS & HEALTH",
            "- ADDED BOSS AND POWER-UPS",
            "- ADDED REVIVE SYSTEM",
            "- ADDED TITLE AND END SCREEN",
        };
        int rowCell = 3;
        int y = (int) (panelH * 0.22);
        for (String e : entries) {
            drawPixelText(g2d, e, (int) (panelW * 0.12), y, rowCell,
                    new java.awt.Color(210, 214, 226), 0, false, 0, 0);
            y += 11 * rowCell + 10;
        }
        paintBackButton(g2d, panelW, panelH, 0.80f);
    }

    /** Credits sub-view. */
    private void paintCredits(Graphics2D g2d, int panelW, int panelH) {
        int cell = 5;
        String title = "CREDITS";
        int tw = title.length() * (6 * cell) - cell;
        float seconds = titleMillis / 1000f;
        drawPixelTextWavy(g2d, title, panelW / 2 - tw / 2, (int) (panelH * 0.16),
                cell, new java.awt.Color(210, 40, 46), title.length(), seconds, 0, cell * 0.5f);

        String[] lines = {
            "NATIONZ: RETRIBUTION PROTOCOL",
            "A CS18000 Project (Iteration 5)",
            "PROGRAMMER: Ashrith Ponna, Qwen3, Qwen3-Small",
            "ART:",
            "- Boss (CursedLake)",
            "- Witch/Zombie (Stealthix)",
            "- Map (PTDesigns)",
            "- Effects (Nerijs)",
            "- Coin (SEVENCRANE)",
            "- Time (Zoedoz)",
            "- Survivor (CC0)",
            "- Heart/Health Bar (Khurdbeen)",
            "THANKS FOR PLAYING, HAVE A GOOD DAY!",
        };
        int rowCell = 3;
        int y = (int) (panelH * 0.30);
        int bulletX = (int) (panelW * 0.18);
        for (String e : lines) {
            // Bullet points + the ART: header are left-aligned; everything else centres.
            boolean bullet = e.startsWith("- ") || e.equals("ART:");
            int x = bullet ? bulletX : panelW / 2 - (e.length() * (6 * rowCell) - rowCell) / 2;
            drawPixelText(g2d, e, x, y, rowCell,
                    new java.awt.Color(210, 214, 226), 0, false, 0, 0);
            y += 11 * rowCell;
        }
        paintBackButton(g2d, panelW, panelH, 0.88f);
    }

    /** Shared Back button for the sub-views (always fully visible). */
    private void paintBackButton(Graphics2D g2d, int panelW, int panelH, float yRatio) {
        backButtonRect = new java.awt.Rectangle(panelW / 2 - BTN_W / 2,
                (int) (panelH * yRatio), BTN_W, BTN_H);
        paintPixelButton(g2d, backButtonRect, "BACK", 255, false);
    }

    /**
     * Called by the loop when the Play fade-to-black completes: primes the cinematic
     * camera wide-on-the-map and starts the intro dialogue so the very next frames ease
     * the view in onto the survivor as the dialogue types out.
     */
    private void startIntroCinematic() {
        // Frame the survivor and let the camera ease from wide to the intro close-up.
        if (mapImage != null) {
            camX = mapImage.getWidth() / 2.0;
            camY = mapImage.getHeight() / 2.0;
        }
        camZoom = 1.0;
        introFocus = 0;
        // Hold on the wide, map-filling view (the exact framing the slide landed on, so
        // the hand-off is seamless) for DIALOGUE_TRIGGER_MS before the camera eases in
        // and the dialogue begins, rather than zooming the instant the slide ends.
        panelUptimeMillis = 0;
        transitionMillis = 0;
        state = GameState.PLAYING;
    }

    /**
     * Starts the title→world slide. Primes the camera wide on the whole map so the
     * world scene that slides into view matches the resting intro framing; the loop
     * then calls {@link #startIntroCinematic} when the slide completes to begin zooming.
     */
    private void beginGameTransition() {
        if (mapImage != null) {
            camX = mapImage.getWidth() / 2.0;
            camY = mapImage.getHeight() / 2.0;
        }
        camZoom = 1.0;
        introFocus = 0;
        transitionMillis = 0;
        state = GameState.TRANSITION;
    }

    /**
     * Handles in-game clicks. While the death→reanimate heart minigame is active, a click
     * on the heart adds blood to the meter. Otherwise a click on the intro SKIP button
     * jumps straight to the moment just before the screen shake. EDT-only.
     */
    public void handlePlayingClick(int mx, int my) {
        java.awt.Point p = new java.awt.Point(mx, my);
        // Power-Up weapon-choice prompt outranks everything else (the world is frozen
        // beneath it, so no death/intro clicks are possible while it is up).
        if (powerUpStage == PowerUpStage.CHOOSING) {
            if (powerUpAcceptRect.contains(p)) {
                resolvePowerUpChoice(true);
            } else if (powerUpDenyRect.contains(p)) {
                resolvePowerUpChoice(false);
            }
            return;
        }
        // While an accepted power-up buff is up, clicking an enemy moves the TargetAsset
        // reticle onto it (replaying frames 1-4). Convert the screen click to map space right
        // here on the EDT (paintComponent already wrote the camera transform on this thread),
        // then stash it for the game-loop thread to hit-test against the live enemy world.
        if (buffActive && targetActive && !player.isDead()) {
            double invScale = scale != 0.0 ? 1.0 / scale : 1.0;
            targetClickX = (float) ((mx - offsetX) * invScale);
            targetClickY = (float) ((my - offsetY) * invScale);
            targetClickPending = true;
        }
        // Wave-skip buttons (only live during an active wave, never during death/victory
        // or a dialogue line — matching paintWaveSkipButtons' visibility gate).
        if (waveNumber >= 1 && waveNumber <= 3 && deathPhase == DeathPhase.NONE
                && !victoryFadeStarted && !dialogueActive) {
            if (waveSkip1Rect.contains(p)) {
                skipToWave(1);
                return;
            } else if (waveSkip2Rect.contains(p)) {
                skipToWave(2);
                return;
            } else if (waveSkip3Rect.contains(p)) {
                skipToWave(3);
                return;
            }
        }
        // The heart is on-screen and fillable during both the narrator dialogue and the
        // minigame, so clicks count in either phase (matching what paintDeathSequence draws).
        if (deathPhase == DeathPhase.DIALOGUE || deathPhase == DeathPhase.MINIGAME) {
            // QUIT first: abandoning the run outranks tapping the heart (no overlap).
            if (deathQuitButtonRect.contains(p)) {
                quitToTitle();
                return;
            }
            // SKIP: only while the narrator dialogue is on screen; jumps to the heart-fill
            // minigame without filling the heart.
            if (deathPhase == DeathPhase.DIALOGUE && deathSkipButtonRect.contains(p)) {
                enterDeathMinigame();
                return;
            }
            if (heartClickRect.contains(p)) {
                heartFill += HEART_CLICK_GAIN;
                if (heartFill > 1f) {
                    heartFill = 1f;
                }
            }
        } else if (deathPhase == DeathPhase.NONE) {
            if (dialogueActive && dialogueTriggered && !controlsEnabled
                    && skipButtonRect.contains(p)) {
                finishIntroDialogue();
            }
        }
    }

    /** Maps a point to a title action; returns nothing but mutates state. EDT-only. */
    public void handleTitleClick(int mx, int my) {
        switch (state) {
            case TITLE:
                if (playButtonRect.contains(mx, my)
                        && titleMillis >= BTN_PLAY_AT_MS + BTN_FADE_MS) {
                    beginGameTransition();
                } else if (updateButtonRect.contains(mx, my)
                        && titleMillis >= BTN_SIDE_AT_MS + BTN_FADE_MS) {
                    titleMillis = 0;
                    state = GameState.UPDATE_LOG;
                } else if (creditsButtonRect.contains(mx, my)
                        && titleMillis >= BTN_SIDE_AT_MS + BTN_FADE_MS) {
                    titleMillis = 0;
                    state = GameState.CREDITS;
                }
                break;
            case UPDATE_LOG:
            case CREDITS:
                if (backButtonRect.contains(mx, my)) {
                    // Jump the title clock past the full reveal so returning shows the
                    // settled title (bunny + all buttons) without replaying the intro.
                    titleMillis = TITLE_SETTLED_MS;
                    state = GameState.TITLE;
                }
                break;
            case VICTORY:
                if (victoryRestartRect.contains(mx, my)) {
                    quitToTitle();
                    beginGameTransition();
                } else if (victoryQuitRect.contains(mx, my)) {
                    quitToTitle();
                }
                break;
            default:
                break;
        }
    }

    /** Fade helper: alpha 0..255 across {@code durMs} once {@code elapsedMs} turns positive. */
    private static int fadeAlpha(long elapsedMs, int durMs) {
        if (elapsedMs <= 0) {
            return 0;
        }
        if (elapsedMs >= durMs) {
            return 255;
        }
        return (int) Math.round(255.0 * elapsedMs / durMs);
    }

    /** Ease-out cubic for the bunny walk-in (fast start, settle at the resting spot). */
    private static float easeOut(float t) {
        float inv = 1f - t;
        return 1f - inv * inv * inv;
    }

    /** Clamps {@code v} into the [0,1] range. */
    private static float clamp01(float v) {
        if (v < 0f) {
            return 0f;
        }
        return v > 1f ? 1f : v;
    }

    public BufferedImage getMapImage() {
        return mapImage;
    }
}
