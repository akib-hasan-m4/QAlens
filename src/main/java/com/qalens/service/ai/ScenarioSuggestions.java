package com.qalens.service.ai;

import com.qalens.ai.Scenario;
import java.util.List;

/**
 * The suggestion panel for one gap. {@code untested}, {@code failing} and {@code blocked} count the cases already
 * linked: running or fixing those may close the gap without new ones.
 */
public record ScenarioSuggestions(boolean gap, boolean ok, String message, Long requirementId, String extKey,
                                  String title, int untested, int failing, int blocked, List<Scenario> scenarios) {

    public boolean hasOpenCases() {
        return untested + failing + blocked > 0;
    }
}
