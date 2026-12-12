# Reflection Document
`The following details the reflection process behind a target prompt during the agentic-AI generation process.`

**Prompt:** Sprite Animations (Entry 2)

**Rationale:** I initially wanted to create a survivor sprite that was animated; however, it was difficult. The CC0 variant that I recieved had two grids. The first grid had the upper portion of the sprite, displayed in different animation-based images. The bottom grid was displaced (the first column was the death animation for the character, whilst the other images corresponded to the bottom portion of the sprite's movement animations).

---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------

**Input #1:** "Hey, I added a sprite in the workspace directory, but it's a little complicated, with a CC0 license, it's kind of broken up into a top portion and bottom portion, where the top portion has the upper part of the character moving directionally (with each row corresponding to different weapons, and each column corresponding to different directions). The bottom is the same as well; however, the first column is the death animation, and the corresponding rows from columns two onwards are walk animations and the columns after one are directions). This is envisioned as a grid, the top animations are contact_scientist_top.png and contact_scientist.png."

**Output/Diff:** The model tried to localize the images in the grid, by focusing on individual squares, but without a method to interate through all images, it approximated this development. As a result, it simply just developed a cropped out image of one frame of the survivor sprite (upper portion) that had a cropped version of another one of the (upper portion) sprite's animation image. The bottom leg animations were flipped (direction-wise) and additionally, the first column of the grid system was implemented, showing a death sprite in the form of legs, with cropped images of two different animations showing as the upper portion of the sprite. 

**Verification:** To verify, I simply ran `java Main.java`, and skipped the title screen to get to wave one. The idle animation was already glitched with the death animation representing the bottom of the survivor sprite, and the movement wasn't better. The legs represented the sprite's death animation, with the top torso showing two cropped movement animations. This was a failure and a diff REJECTION.

**Failing Mechanism:** The main element that failed here was my assumption that Qwen3 could actually analyze a grid of images on its own by assuming that squares hold independent movement images for the sprite. The model simply wasn't able to distinguish different squares (of movement images) on its own, and thus was approximating where individual images started and ended. It didn't have context for the first column of the lower portion of the survivor sprite's animation grid as well. There probably wasn't emphasis on this as the prompt was condensed for context. 

**Recovery Technique:** To recover, it might be best to keep the prompt shortened, with an emphasis on the grid-like image system implemented into the workspace so that the model won't focus too much on trying to understand how to approach image analysis; rather, it will focus more time in regards to how exactly the grid can be converted into squares, where each square can be isolated with pure accuracy. 

---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------

**Input #2:** "Based on the context you already have, the two images I've attacked in the workspace, contact_scientist_top.png and contact_scientist.png, corresponding to the top of sprite's animation and bottom of sprite's animation, respectively, are grid images. Each row/column in the denoted grids have images of the sprite that, when paired together, correspond to movement animations. Use context from the previous prompt to pair this. Again, the first column in the contact_scientist.png file is the death animation of the survivor."

**Output/Diff:** Succesfully, the model created several different classes to serve as helper methods to analyze images in a grid for sprite animation compilations. For elaboration, please view the following: 

**AutoGrid.java**
```bash
package tools;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Finds the most likely uniform sprite-sheet grid (cols x rows) by searching tile
 * sizes whose interior grid lines are mostly transparent (gutters between frames).
 * Prints the best (cols, rows, tileW, tileH) and the per-line transparency score.
 */
public class AutoGrid {
    public static void main(String[] args) throws Exception {
        for (String p : args) {
            BufferedImage img = ImageIO.read(new File(p));
            int W = img.getWidth(), H = img.getHeight();
            System.out.println("=== " + p + " (" + W + "x" + H + ") ===");
            int[] rgb = img.getRGB(0, 0, W, H, null, 0, W);
            double bestScore = -1;
            int bestTw = 0, bestTh = 0;
            // try tile widths and heights that divide evenly-ish
            for (int tw = 16; tw <= W / 2; tw++) {
                int cols = W / tw;
                if (cols < 2 || cols > 16) continue;
                double colScore = lineScoreCols(rgb, W, H, tw, cols);
                for (int th = 16; th <= H / 2; th++) {
                    int rows = H / th;
                    if (rows < 1 || rows > 8) continue;
                    double rowScore = lineScoreRows(rgb, W, H, th, rows);
                    // combined: prefer grids whose interior lines are transparent
                    int lines = (cols - 1) + (rows - 1);
                    if (lines == 0) continue;
                    double score = (colScore * (cols - 1) + rowScore * (rows - 1)) / lines;
                    // favour cleaner divisions (less leftover margin)
                    double leftover = ((W % tw) + (H % th)) / (double) (tw + th);
                    double adj = score - leftover * 0.2;
                    if (adj > bestScore) {
                        bestScore = adj;
                        bestTw = tw;
                        bestTh = th;
                    }
                }
            }
            int cols = W / bestTw, rows = H / bestTh;
            System.out.println("BEST: cols=" + cols + " rows=" + rows
                    + " tileW=" + bestTw + " tileH=" + bestTh
                    + " frames=" + (cols * rows)
                    + " score=" + String.format("%.3f", bestScore));
        }
    }

    static boolean opaque(int[] rgb, int W, int x, int y) {
        return ((rgb[y * W + x] >>> 24) & 0xFF) > 10;
    }

    // fraction (0..1) of interior vertical grid lines that are transparent-heavy
    static double lineScoreCols(int[] rgb, int W, int H, int tw, int cols) {
        double total = 0;
        int n = 0;
        for (int c = 1; c < cols; c++) {
            int x = c * tw;
            int empty = 0;
            for (int y = 0; y < H; y++) if (!opaque(rgb, W, x, y)) empty++;
            total += empty / (double) H;
            n++;
        }
        return n == 0 ? 0 : total / n;
    }

    static double lineScoreRows(int[] rgb, int W, int H, int th, int rows) {
        double total = 0;
        int n = 0;
        for (int r = 1; r < rows; r++) {
            int y = r * th;
            int empty = 0;
            for (int x = 0; x < W; x++) if (!opaque(rgb, W, x, y)) empty++;
            total += empty / (double) W;
            n++;
        }
        return n == 0 ? 0 : total / n;
    }
}
```

**SpriteGridAnalyzer.java**

```bash
package tools;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/** Scans a sprite sheet for fully-transparent gutter rows/cols to infer the frame grid. */
public class SpriteGridAnalyzer {
    public static void main(String[] args) throws Exception {
        for (String p : args) {
            BufferedImage img = ImageIO.read(new File(p));
            int w = img.getWidth(), h = img.getHeight();
            System.out.println("=== " + p + " (" + w + "x" + h + ") ===");
            int alpha = img.getColorModel().hasAlpha() ? 1 : 0;
            // transparent column mask
            boolean[] colEmpty = new boolean[w];
            boolean[] rowEmpty = new boolean[h];
            for (int x = 0; x < w; x++) {
                boolean empty = true;
                for (int y = 0; y < h; y++) {
                    if (isOpaque(img, x, y)) { empty = false; break; }
                }
                colEmpty[x] = empty;
            }
            for (int y = 0; y < h; y++) {
                boolean empty = true;
                for (int x = 0; x < w; x++) {
                    if (isOpaque(img, x, y)) { empty = false; break; }
                }
                rowEmpty[y] = empty;
            }
            System.out.println("Opaque column runs:");
            printRuns(colEmpty, true);
            System.out.println("Opaque row runs:");
            printRuns(rowEmpty, false);
        }
    }

    static boolean isOpaque(BufferedImage img, int x, int y) {
        int argb = img.getRGB(x, y);
        int a = (argb >>> 24) & 0xFF;
        return a > 10;
    }

    static void printRuns(boolean[] empty, boolean horizontal) {
        int start = -1;
        for (int i = 0; i < empty.length; i++) {
            if (!empty[i] && start == -1) start = i;
            if (empty[i] && start != -1) {
                System.out.println((horizontal ? "x " : "y ") + start + ".." + (i - 1) + " (len " + (i - start) + ")");
                start = -1;
            }
        }
        if (start != -1) System.out.println((horizontal ? "x " : "y ") + start + ".." + (empty.length - 1) + " (len " + (empty.length - start) + ")");
    }
}
```

As you can see, with these helper classes and according methods, the agent is able to determine rows and columns within a grid, and further isolate images and combine them based on the outputs set by these methods in particular. However, despite this, the model was still unable to resolve the bottom animations of the sprite as they still showed the death animation from column one in the grid containing the bottom animations for the survivor sprite. 

**Verification:** To verify this, once again, I ran `java Main.java` and cycled past the title screen and first wave to view my character whilst it moved. As seen, the upper sprite animations were fixed as they were direction-centric, and responded to movement-based inputs accordingly. Still, the bottom animation for the sprite was not working as it still showed a death animation for the sprite. Despite resolving one of the two aforementioned issues, this diff was a REJECTION as the bottom animationed were still bugged. 

**Failing Mechanism:** The main component that served as a catalyst behind the irregular bottom sprite animations most probably was context reduction. During the prompting process, there were several instances when the token capacity was reached; as a result, to continue the conversation, the model had to reduce token context, which put less emphasis on the presence of death animations in the first column of the bottom sprite animations grid. 

**Recovery Technique:** Again, similar to the aforementioned recovery technique. To fix this, it's best to reduce input tokens and approach the model on a step-by-step basis. This way, during token reduction, there is no concern about losing emphasis on one constraint versus another as the prompt is representative of one sole constraint instead of many. Thus, this way, next time, the model will only have the context to resolve one issue, which will remain apparent even after token reduction. 

---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------

**Input #3:** "Good start, now, please, look at contact_scientist.png, column 0 are death animations, which should NOT be used during movement at all. Each row corresponds to a full walk cycle animation, where each column, after column 0 is different directionality (from down to down (clockwise)). Thus, with this context, and the context of the previous chat, please resolve this issue."

**Output/Diff:** In this case, the model actually successfully added a bottom sprite animation for the survivor without falt, where, based on inputs of directionality, according animations played. The model, **with emphasis on the singular constraint**, used the previous classes and helper methods to construct a direction-based sprite movement system (with merged .pngs). 

**Verification:** Again, to verify, I simply ran `java Main.java`, where I bypassed the title screen and wave one dialogue to test movement inputs on the survivor sprite. As a result, the sprite's top animations responded to direction perfectly, and additionally, the death animations in the bottom sprite animations was not apparent, and was replaced with direction-based walking animations that responded well to direction. 

**Failing Mechanism:** No failing mechanisms existed here; rather, the system was fixed!

**Recovery Technique:** To recover overall, I'd break the input tokens into different steps/phases so that the model can focus on one constraint at a time instead of there being a risk that during context reduction, different constraints will be lost. This way, the model will be focusing on one objective only, instead of multiple, almost guaranteeing emphasis towards that aforementioned sole objection instead of placing emphasis on one objective over another, when given a prompt with multiple constraints. 

Again, as a resolution, next time, I'd break a larger token-based prompt in different iterations and steps so that the model can focus on one constraint/objective at a time. This way, during token reduction actions, there isn't emphasis lost towards the one constraint the model is trying to implement. Additionally, instead of creating prompts with multiple objectives, as aforementioned, it's best to allow the model to focus on one task (instead of multiple or a larger task that incorporates a multitude of different tasks).


