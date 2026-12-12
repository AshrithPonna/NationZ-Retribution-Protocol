import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Losing test: the run ends when the survivor's health reaches zero. */
class HealthRulesTest {

    @Test
    void survivorDiesWhenHealthReachesZero() {
        HealthRules h = new HealthRules();
        assertFalse(h.isDead());

        int bitesNeeded = HealthRules.MAX_HEALTH / HealthRules.ZOMBIE_DAMAGE; // 10
        for (int i = 0; i < bitesNeeded - 1; i++) {
            h.takeDamage(HealthRules.ZOMBIE_DAMAGE);
        }
        assertFalse(h.isDead(), "survivor must live one bite short of death");

        h.takeDamage(HealthRules.ZOMBIE_DAMAGE);
        assertTrue(h.isDead(), "the final bite must end the run");
        assertEquals(0, h.health(), "dead survivor clamps at 0 health");
    }
}
