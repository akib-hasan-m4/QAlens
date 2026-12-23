package com.qalens.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.qalens.ai.TriageVote.Ballot;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class TriageVoteTest {

    @Test
    void closerNeighboursOutweighMoreDistantOnes() {
        var tally = TriageVote.count(List.of(new Ballot("HIGH", 0.95), new Ballot("HIGH", 0.9),
                new Ballot("LOW", 0.4), new Ballot("LOW", 0.4), new Ballot("LOW", 0.4))).orElseThrow();
        assertThat(tally.winner()).isEqualTo("HIGH");
        assertThat(tally.agreeing()).isEqualTo(2);
        assertThat(tally.voters()).isEqualTo(5);
        assertThat(tally.counts()).containsExactly(java.util.Map.entry("LOW", 3), java.util.Map.entry("HIGH", 2));
    }

    @Test
    void missingLabelsDoNotVoteAndNoLabelsMeansNoSuggestion() {
        assertThat(TriageVote.count(Arrays.asList(new Ballot(null, 0.9), new Ballot(" ", 0.8)))).isEmpty();
        var tally = TriageVote.count(Arrays.asList(new Ballot(null, 0.9), new Ballot("UI", 0.5))).orElseThrow();
        assertThat(tally.winner()).isEqualTo("UI");
        assertThat(tally.voters()).isEqualTo(1);
    }

    @Test
    void negativeSimilarityStillCountsAsAVoteButWeighsNothing() {
        var tally = TriageVote.count(List.of(new Ballot("A", -0.5), new Ballot("A", -0.5), new Ballot("B", 0.1)))
                .orElseThrow();
        assertThat(tally.winner()).isEqualTo("B");
    }

    @Test
    void anExactTieIsDecidedTheSameWayEveryTime() {
        var tally = TriageVote.count(List.of(new Ballot("MEDIUM", 0.5), new Ballot("HIGH", 0.5))).orElseThrow();
        assertThat(tally.winner()).isEqualTo("HIGH");
    }
}
