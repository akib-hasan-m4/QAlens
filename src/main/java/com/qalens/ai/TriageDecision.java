package com.qalens.ai;

/** What the decision model chose: {@code choice} indexes the options, or is -1 with {@code error} saying why not. */
public record TriageDecision(int choice, String model, long latencyMs, String error) {

    public boolean ok() {
        return choice >= 0;
    }
}
