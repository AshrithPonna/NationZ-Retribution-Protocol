import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Power-up tests: buff lifetime and the parry reflect-damage math. */
class PowerUpRulesTest {

    /** The buff flickers in its final two seconds and then expires. */
    @Test
    void buffFlickersInFinalWindowThenExpires() {
        PowerUpRules buff = new PowerUpRules();
        assertTrue(buff.active());
        assertFalse(buff.flickering(), "a fresh buff is not yet in its final window");

        while (buff.active() && buff.remainingMs() > PowerUpRules.FLICKER_THRESHOLD_MS) {
            buff.tick(100L);
        }
        assertTrue(buff.flickering(), "buff should flicker during its final 2 seconds");

        boolean expired = false;
        while (buff.active()) {
            if (buff.tick(100L)) {
                expired = true;
                break;
            }
        }
        assertTrue(expired, "buff should report expiry on its final tick");
        assertFalse(buff.active(), "an expired buff is no longer active");
    }

    /** A parried witch projectile reflects 75% of its damage back, floored at 1. */
    @Test
    void parriedProjectileReflectsSeventyFivePercentDamage() {
        assertEquals(19, PowerUpRules.reflectDamage(25), "round(25 * 0.75) = 19");
        assertEquals(1, PowerUpRules.reflectDamage(1), "reflect damage is floored at 1");
    }
}
