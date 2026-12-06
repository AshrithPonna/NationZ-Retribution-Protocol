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
        Enemy enemy = new Enemy(zombie, 500, 500);
        return new GamePanel(MAP_DIR + "/01_survivor_safehouse_furnished_2x.png", player, enemy);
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

    /**
     * Returns true exactly once per E keypress: reads and clears the latched attack
     * request. Drives the player's attack trigger from the game loop.
     */
    public boolean consumeAttack() {
        boolean a = attackQueued;
        attackQueued = false;
        return a;
    }

    public void clear() {
        pressed.clear();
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

    private float x;
    private float y;

    /** Movement speed in map-image pixels per second. */
    private float speed = 320f;

    private Direction facing = Direction.DOWN;
    private boolean moving = false;

    /** True while the attack animation is playing; movement is locked during it. */
    private boolean attacking = false;

    private final int spriteDrawSize;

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
        }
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
        // Trigger a new attack on a fresh E press (when not already attacking).
        if (!attacking && input.consumeAttack()) {
            attacking = true;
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
     * coordinates via scale/offsetX/offsetY; the player's (x, y) is its centre in
     * map-image space.
     */
    public void draw(Graphics2D g, double scale, int offsetX, int offsetY) {
        BufferedImage frame;
        if (attacking) {
            frame = attackAnimations.get(facing).currentFrame();
        } else {
            frame = (moving ? walkAnimations.get(facing) : idleAnimations.get(facing)).currentFrame();
        }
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

    /** Centre position in map-image pixel space. */
    public float getX() {
        return x;
    }

    public float getY() {
        return y;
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

    /** 0-based inclusive column ranges of each action on zombie.png. */
    private static final int DEATH_FIRST = 0,  DEATH_LAST = 4;
    private static final int HIT_FIRST = 5,    HIT_LAST = 10;
    private static final int IDLE_FIRST = 11,  IDLE_LAST = 15;
    private static final int ATTACK_FIRST = 16, ATTACK_LAST = 29;
    private static final int WALK_FIRST = 30,  WALK_LAST = 39;

    private enum State { IDLE, WALK, ATTACK, HIT, DEATH }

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

    private State state = State.IDLE;
    private boolean facingLeft = false;
    private final int spriteDrawSize;

    /**
     * The player centre this zombie chases, and the world bounds. Passed in via
     * update() each frame so the enemy can steer and clamp itself.
     */
    public Enemy(SpriteSheet sheet, int worldX, int worldY) {
        this.x = worldX;
        this.y = worldY;
        this.spriteDrawSize = (int) Math.round(sheet.getCroppedSprite(0, 0).getWidth() * RENDER_SCALE);

        idleRight   = build(sheet, IDLE_FIRST, IDLE_LAST, false, 160, true);
        walkRight   = build(sheet, WALK_FIRST, WALK_LAST, false, 120, true);
        attackRight = build(sheet, ATTACK_FIRST, ATTACK_LAST, false, 80, false);
        hitRight    = build(sheet, HIT_FIRST, HIT_LAST, false, 90, false);
        deathRight  = build(sheet, DEATH_FIRST, DEATH_LAST, false, 120, false);

        idleLeft   = build(sheet, IDLE_FIRST, IDLE_LAST, true, 160, true);
        walkLeft   = build(sheet, WALK_FIRST, WALK_LAST, true, 120, true);
        attackLeft = build(sheet, ATTACK_FIRST, ATTACK_LAST, true, 80, false);
        hitLeft    = build(sheet, HIT_FIRST, HIT_LAST, true, 90, false);
        deathLeft  = build(sheet, DEATH_FIRST, DEATH_LAST, true, 120, false);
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

    /** Begins the death animation; the zombie stops chasing once dead. */
    public void kill() {
        if (state == State.DEATH) {
            return;
        }
        state = State.DEATH;
        (facingLeft ? deathLeft : deathRight).reset();
    }

    /**
     * Advances the zombie: steers toward the player, picks the matching animation,
     * and plays it. When one-shot states (hit/death) finish, it returns to idle.
     */
    public void update(long deltaMillis, Player player, int worldWidth, int worldHeight) {
        if (state == State.DEATH) {
            Animation d = facingLeft ? deathLeft : deathRight;
            d.update(deltaMillis);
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
        if (state == State.ATTACK) {
            Animation atk = facingLeft ? attackLeft : attackRight;
            atk.update(deltaMillis);
            // One-shot: return to idle once the swing finishes, so the zombie can
            // re-approach and attack again.
            if (atk.isFinished()) {
                state = State.IDLE;
            }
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
                Animation atk = facingLeft ? attackLeft : attackRight;
                atk.reset();
                atk.update(deltaMillis);
                return;
            }

            float dt = deltaMillis / 1000f;
            x += (dx / dist) * speed * dt;
            y += (dy / dist) * speed * dt;

            int half = spriteDrawSize / 2;
            x = Math.max(half, Math.min(worldWidth - half, x));
            y = Math.max(half, Math.min(worldHeight - half, y));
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

    /** Draws the zombie; same coordinate transform convention as Player.draw. */
    public void draw(Graphics2D g, double scale, int offsetX, int offsetY) {
        Animation a = currentAnimation();
        BufferedImage frame = a.currentFrame();
        int drawSize = (int) Math.round(spriteDrawSize * scale);
        int half = drawSize / 2;
        int sx = offsetX + (int) Math.round(x * scale) - half;
        int sy = offsetY + (int) Math.round(y * scale) - half;
        g.drawImage(frame, sx, sy, drawSize, drawSize, null);
    }

    private Animation currentAnimation() {
        switch (state) {
            case DEATH:  return facingLeft ? deathLeft : deathRight;
            case HIT:    return facingLeft ? hitLeft : hitRight;
            case ATTACK: return facingLeft ? attackLeft : attackRight;
            case WALK:   return facingLeft ? walkLeft : walkRight;
            case IDLE:
            default:     return facingLeft ? idleLeft : idleRight;
        }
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
    private final Enemy enemy;
    private final KeyInput input = new KeyInput();

    private volatile boolean running = false;
    private Thread gameThread;

    // Map-to-panel transform, recomputed each paint and reused for the player.
    private double scale = 1.0;
    private int offsetX = 0;
    private int offsetY = 0;

    // TEMP: hover coordinate readout (in map-image pixel space, the same units
    // the Player(worldX, worldY, ...) constructor uses). Toggle with the H key.
    private volatile boolean showCoords = true;
    private volatile int mousePanelX = -1;
    private volatile int mousePanelY = -1;

    public GamePanel(String mapPath, Player player) {
        this(mapPath, new Dimension(1100, 850), player, null);
    }

    public GamePanel(String mapPath, Player player, Enemy enemy) {
        this(mapPath, new Dimension(1100, 850), player, enemy);
    }

    public GamePanel(String mapPath, Dimension displaySize, Player player) {
        this(mapPath, displaySize, player, null);
    }

    public GamePanel(String mapPath, Dimension displaySize, Player player, Enemy enemy) {
        this.mapImage = loadMap(mapPath);
        this.player = player;
        this.enemy = enemy;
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
                if (enemy != null) {
                    enemy.update(deltaMillis, player, mapImage.getWidth(), mapImage.getHeight());
                }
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
        // Normally the player is drawn last (in front). But while the zombie is
        // attacking, draw it on top so its swing is fully visible instead of being
        // hidden behind the player's sprite.
        if (enemy != null && enemy.isAttacking()) {
            if (player != null) {
                player.draw(g2d, scale, offsetX, offsetY);
            }
            enemy.draw(g2d, scale, offsetX, offsetY);
        } else {
            if (enemy != null) {
                enemy.draw(g2d, scale, offsetX, offsetY);
            }
            if (player != null) {
                player.draw(g2d, scale, offsetX, offsetY);
            }
        }

        if (showCoords) {
            paintCoordOverlay(g2d, panelW, panelH);
        }
        g2d.dispose();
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

    public BufferedImage getMapImage() {
        return mapImage;
    }
}
