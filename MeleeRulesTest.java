import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Collision tests for the player's melee swing (Main.java:6045-6061). A swing only
 * connects with an enemy that is BOTH within reach and in front of the facing cone.
 */
class MeleeRulesTest {

    /** An enemy straight ahead within reach is hit. */
    @Test
    void swingHitsEnemyInFrontWithinRange() {
        assertTrue(MobCombatRules.swingHits(0f, 0f, Facing.RIGHT, 80f, 0f),
                "80px ahead, in the RIGHT facing cone, must be hit");
    }

    /** An enemy just beyond melee reach is missed regardless of facing. */
    @Test
    void swingMissesEnemyOutOfRange() {
        assertFalse(MobCombatRules.swingHits(0f, 0f, Facing.RIGHT, 121f, 0f),
                "121px away is past MELEE_RANGE (120)");
    }

    /** An enemy in reach but behind the facing is missed. */
    @Test
    void swingMissesEnemyBehindFacing() {
        assertFalse(MobCombatRules.swingHits(0f, 0f, Facing.RIGHT, -80f, 0f),
                "facing RIGHT, an enemy to the left is behind and must not be hit");
    }
}
