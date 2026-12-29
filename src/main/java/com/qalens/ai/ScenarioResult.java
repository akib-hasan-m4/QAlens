package com.qalens.ai;

import java.util.List;

/** Outcome of asking for scenarios. {@code message} is safe to show to the user; null when it worked. */
public record ScenarioResult(boolean ok, List<Scenario> scenarios, int dropped, String message) {

    static ScenarioResult failed(String message) {
        return new ScenarioResult(false, List.of(), 0, message);
    }
}
