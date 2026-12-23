package com.qalens.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * k-nearest-neighbour vote over the labels of similar past defects. Each neighbour votes with its cosine similarity,
 * so closer defects count for more; a tie goes to the label more neighbours have, then to the alphabetically first.
 */
public final class TriageVote {

    private TriageVote() {
    }

    /** A label and the similarity of the neighbour that carries it; null labels are ignored. */
    public record Ballot(String label, double similarity) {
    }

    /** The winning label, how many neighbours carry it, and every label's count, most first. */
    public record Tally(String winner, int agreeing, int voters, Map<String, Integer> counts) {
    }

    public static Optional<Tally> count(List<Ballot> ballots) {
        Map<String, Double> weight = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        int voters = 0;
        for (Ballot b : ballots) {
            if (b.label() == null || b.label().isBlank()) {
                continue;
            }
            voters++;
            weight.merge(b.label(), Math.max(b.similarity(), 0) + 1e-9, Double::sum);
            counts.merge(b.label(), 1, Integer::sum);
        }
        if (voters == 0) {
            return Optional.empty();
        }
        String winner = weight.keySet().stream().max(Comparator.<String>comparingDouble(weight::get)
                .thenComparingInt(counts::get).thenComparing(Comparator.<String>reverseOrder())).orElseThrow();
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
        sorted.sort(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));
        Map<String, Integer> ordered = new LinkedHashMap<>();
        sorted.forEach(e -> ordered.put(e.getKey(), e.getValue()));
        return Optional.of(new Tally(winner, counts.get(winner), voters, ordered));
    }
}
