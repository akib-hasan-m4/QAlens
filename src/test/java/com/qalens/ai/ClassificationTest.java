package com.qalens.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.qalens.ai.eval.Classification;
import org.junit.jupiter.api.Test;

class ClassificationTest {

    @Test
    void aMajorityGuessHasHighAccuracyButLowMacroF1() {
        Classification c = new Classification();
        for (int i = 0; i < 8; i++) {
            c.add("MEDIUM", "MEDIUM");
        }
        c.add("HIGH", "MEDIUM");
        c.add("LOW", "MEDIUM");
        assertThat(c.accuracy()).isEqualTo(0.8);
        // MEDIUM: p 0.8, r 1, f1 0.889; HIGH and LOW: f1 0
        assertThat(c.macroF1()).isCloseTo(0.889 / 3, within(0.001));
        assertThat(c.labels()).containsExactly("HIGH", "LOW", "MEDIUM");
        assertThat(c.confusion()[0]).containsExactly(0, 0, 1);
        assertThat(c.confusion()[2]).containsExactly(0, 0, 8);
    }

    @Test
    void perClassScoresCountSupportFromTheTruth() {
        Classification c = new Classification();
        c.add("A", "A");
        c.add("A", "B");
        c.add("B", "B");
        var per = c.perClass();
        assertThat(per.get("A")).containsExactly(1.0, 0.5, 2.0 / 3, 2.0);
        assertThat(per.get("B")).containsExactly(0.5, 1.0, 2.0 / 3, 1.0);
    }
}
