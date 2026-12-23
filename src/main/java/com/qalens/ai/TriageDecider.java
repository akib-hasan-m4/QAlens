package com.qalens.ai;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Asks the small decision model (tev1 by default, on the CPU) to pick a severity or priority, given the defect and
 * how its nearest neighbours were labelled. The model answers with one option letter; anything else is rejected and
 * the caller falls back to the neighbour vote. The defect text is flattened to one line so it cannot pose as
 * another option or section of the task.
 */
@Service
public class TriageDecider {

    static final String FEATURE = "TRIAGE_DECISION";
    static final String VERSION = "triage-decision-v1";
    static final int MAX_DESCRIPTION = 600;
    static final int MAX_TITLE = 300;

    private final AiClient client;
    private final AiCallLogger callLog;

    TriageDecider(AiClient client, AiCallLogger callLog) {
        this.client = client;
        this.callLog = callLog;
    }

    /**
     * @param field   what is decided, e.g. "severity"
     * @param meaning one line saying what the field means
     * @param options the labels to choose from, in order; at most 26
     * @param votes   how many neighbours carry each label, e.g. {"High": 5, "Medium": 3}
     */
    public TriageDecision decide(Long projectId, String field, String meaning, List<String> options, String title,
                                 String description, Map<String, Integer> votes) {
        String prompt = prompt(field, meaning, options, title, description, votes);
        String hash = CaseGenerator.sha256(VERSION + "\n" + prompt);
        long started = System.nanoTime();
        String model = "unknown";
        try {
            AiCompletion answer = client.decide(new AiPrompt(FEATURE, VERSION, null, prompt));
            model = answer.model();
            long ms = CaseGenerator.elapsedMs(started);
            int choice = parse(answer.text(), options.size());
            if (choice < 0) {
                String error = "The decision model gave no usable option: " + shorten(answer.text());
                callLog.record(projectId, FEATURE, model, VERSION, hash, ms, answer.tokensIn(), answer.tokensOut(),
                        "INVALID", error, field);
                return new TriageDecision(-1, model, ms, error);
            }
            callLog.record(projectId, FEATURE, model, VERSION, hash, ms, answer.tokensIn(), answer.tokensOut(), "OK",
                    null, field + "=" + options.get(choice));
            return new TriageDecision(choice, model, ms, null);
        } catch (AiUnavailableException e) {
            long ms = CaseGenerator.elapsedMs(started);
            callLog.record(projectId, FEATURE, model, VERSION, hash, ms, null, null, "ERROR", e.getMessage(), field);
            return new TriageDecision(-1, model, ms, e.getMessage());
        }
    }

    static String prompt(String field, String meaning, List<String> options, String title, String description,
                         Map<String, Integer> votes) {
        StringBuilder p = new StringBuilder()
                .append("Task: Choose the ").append(field).append(" of a new defect report. ").append(meaning)
                .append("\nState:\nTitle: ").append(oneLine(title, MAX_TITLE));
        String body = oneLine(description, MAX_DESCRIPTION);
        if (!body.isEmpty()) {
            p.append("\nDescription: ").append(body);
        }
        String tally = votes.entrySet().stream().map(e -> e.getKey() + " " + e.getValue())
                .collect(Collectors.joining(", "));
        p.append("\n").append(capitalize(field)).append(" of the most similar past defects: ")
                .append(tally.isEmpty() ? "none known" : tally)
                .append("\nOptions:");
        for (int i = 0; i < options.size(); i++) {
            p.append('\n').append((char) ('A' + i)).append(") ").append(options.get(i));
        }
        return p.toString();
    }

    /** The option index of an answer such as {@code "B"}, {@code " b)"} or {@code "B) High"}; -1 if none. */
    static int parse(String answer, int optionCount) {
        if (answer == null) {
            return -1;
        }
        String a = answer.strip().toUpperCase(Locale.ROOT);
        if (a.isEmpty()) {
            return -1;
        }
        char c = a.charAt(0);
        boolean alone = a.length() == 1 || !Character.isLetterOrDigit(a.charAt(1));
        int index = c - 'A';
        return alone && index >= 0 && index < optionCount ? index : -1;
    }

    static String oneLine(String text, int max) {
        if (text == null) {
            return "";
        }
        String t = text.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
        return t.length() <= max ? t : t.substring(0, max) + "…";
    }

    private static String shorten(String text) {
        String t = oneLine(text, 60);
        return t.isEmpty() ? "(empty)" : "\"" + t + "\"";
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
