import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Winning test: the run is won when the boss's 1500 hp pool is drained to zero. */
class BossCombatRulesTest {

    @Test
    void bossIsDefeatedWhenHealthRunsOut() {
        BossCombatRules boss = new BossCombatRules();
        assertFalse(boss.isDefeated());

        int hitsNeeded = BossCombatRules.MAX_HEALTH / BossCombatRules.MELEE_DAMAGE; // 150
        for (int i = 0; i < hitsNeeded - 1; i++) {
            boss.damage(BossCombatRules.MELEE_DAMAGE);
        }
        assertFalse(boss.isDefeated(), "boss must survive one hit short of zero");

        boss.damage(BossCombatRules.MELEE_DAMAGE);
        assertTrue(boss.isDefeated(), "the final hit must defeat the boss and win the run");
        assertEquals(0, boss.health(), "defeated boss clamps at 0 hp");
    }
}
