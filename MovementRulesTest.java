import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Behaviour tests for the survivor's movement rules (Main.java:790-900). */
class MovementRulesTest {

    /** Straight-line movement covers exactly SPEED px over one second. */
    @Test
    void straightMovementCoversSpeedDistanceInOneSecond() {
        float[] after = MovementRules.step(500f, 400f, 1f, 0f, MovementRules.SPEED, 1000L);
        assertEquals(500f + MovementRules.SPEED, after[0], 1e-3f, "moved right by one second of speed");
        assertEquals(400f, after[1], 1e-3f, "no vertical drift on a straight move");
    }

    /** A diagonal move is normalised so it is no faster than a straight move. */
    @Test
    void diagonalMovementIsNormalizedToNotExceedSpeed() {
        float[] after = MovementRules.step(0f, 0f, 1f, 1f, MovementRules.SPEED, 1000L);
        float travelled = MobCombatRules.distance(0f, 0f, after[0], after[1]);
        assertEquals(MovementRules.SPEED, travelled, 1e-2f,
                "diagonal must travel SPEED, not SPEED*sqrt(2)");
    }
}
