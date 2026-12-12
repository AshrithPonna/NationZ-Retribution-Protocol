import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Scoring tests for coin pickup (Main.java:5298-5331). A landed coin that the survivor
 * reaches is collected, which is what increments the run's coin score.
 */
class CoinScoringRulesTest {

    /** A landed coin under the survivor is collected (scored); one far away is not. */
    @Test
    void landedCoinInCollectRangeIsScored() {
        CoinScoringRules near = new CoinScoringRules(100f, 100f, true);
        assertTrue(near.update(100f, 100f, 1f / 60f), "coin at distance 0 is within collect range");
        assertTrue(near.isCollected());

        CoinScoringRules far = new CoinScoringRules(0f, 0f, true);
        assertFalse(far.update(1000f, 1000f, 1f / 60f), "coin out of magnet range is not collected");
        assertFalse(far.isCollected());
    }
}
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Scoring tests for coin pickup (Main.java:5298-5331). A landed coin that the survivor
 * reaches is collected, which is what increments the run's coin score.
 */
class CoinScoringRulesTest {

    /** A landed coin under the survivor is collected (scored); one far away is not. */
    @Test
    void landedCoinInCollectRangeIsScored() {
        CoinScoringRules near = new CoinScoringRules(100f, 100f, true);
        assertTrue(near.update(100f, 100f, 1f / 60f), "coin at distance 0 is within collect range");
        assertTrue(near.isCollected());

        CoinScoringRules far = new CoinScoringRules(0f, 0f, true);
        assertFalse(far.update(1000f, 1000f, 1f / 60f), "coin out of magnet range is not collected");
        assertFalse(far.isCollected());
    }
}
