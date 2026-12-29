package com.qalens.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Turns model output into scenarios. Model output is untrusted: an answer that is not JSON is rejected as a whole;
 * an item without a title, or one that repeats an existing case or an earlier item, is dropped.
 */
final class ScenarioParser {

    /** Share of words two titles have in common from which they count as the same scenario. */
    static final double SAME = 0.75;

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> FILLER = Set.of("a", "an", "the", "is", "are", "be", "to", "of", "for", "with",
            "and", "that", "when", "test", "verify", "check", "ensure");

    record Result(List<Scenario> scenarios, int dropped) {
    }

    private ScenarioParser() {
    }

    /** @throws AiOutputException when the text is not JSON in a recognised shape */
    static Result parse(String text, List<String> existingTitles) {
        if (text == null || text.isBlank()) {
            throw new AiOutputException("The model returned an empty answer");
        }
        JsonNode root;
        try {
            root = JSON.readTree(DraftParser.stripFence(text));
        } catch (Exception e) {
            throw new AiOutputException("The model answer is not valid JSON");
        }
        JsonNode items = root.isArray() ? root : root.path("scenarios");
        if (!items.isArray()) {
            throw new AiOutputException("The model answer has no list of scenarios");
        }
        List<Set<String>> seen = new ArrayList<>(existingTitles.stream().map(ScenarioParser::words).toList());
        List<Scenario> scenarios = new ArrayList<>();
        int dropped = 0;
        for (JsonNode item : items) {
            String title = line(item.isTextual() ? item.asText() : text(item, "title"), Scenario.MAX_TITLE);
            Set<String> words = words(title);
            if (words.isEmpty() || scenarios.size() >= Scenario.MAX_PER_REQUEST
                    || seen.stream().anyMatch(s -> overlap(s, words) >= SAME)) {
                dropped++;
                continue;
            }
            seen.add(words);
            scenarios.add(new Scenario(title, line(text(item, "reason"), Scenario.MAX_REASON)));
        }
        return new Result(List.copyOf(scenarios), dropped);
    }

    static Set<String> words(String title) {
        return Arrays.stream(title.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
                .filter(w -> !w.isEmpty() && !FILLER.contains(w)).collect(Collectors.toSet());
    }

    /** Words in common over words in total, 0 to 1. */
    static double overlap(Set<String> a, Set<String> b) {
        Set<String> all = new HashSet<>(a);
        all.addAll(b);
        Set<String> common = new HashSet<>(a);
        common.retainAll(b);
        return all.isEmpty() ? 0 : (double) common.size() / all.size();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isValueNode() && !value.isNull() ? value.asText() : "";
    }

    private static String line(String value, int max) {
        String t = value.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
        return t.length() <= max ? t : t.substring(0, max).strip();
    }
}
