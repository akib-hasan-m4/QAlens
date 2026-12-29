package com.qalens.ai;

import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Asks the model which test scenarios a requirement is missing, validates the answer and logs the call. Never throws
 * for model problems; the caller gets a message and people write cases by hand.
 */
@Service
public class ScenarioGenerator {

    private final AiClient client;
    private final AiCallLogger callLog;

    ScenarioGenerator(AiClient client, AiCallLogger callLog) {
        this.client = client;
        this.callLog = callLog;
    }

    /** {@code existingTitles} are the cases already linked; suggestions that repeat one are dropped. */
    public ScenarioResult suggest(Long projectId, String key, String title, String body,
                                  List<String> existingTitles) {
        AiPrompt prompt = ScenarioPrompt.of(key, title, body, existingTitles);
        String hash = CaseGenerator.sha256(prompt.system() + "\n" + prompt.user());
        long started = System.nanoTime();
        AiCompletion answer;
        try {
            answer = client.complete(prompt);
        } catch (AiUnavailableException e) {
            callLog.record(projectId, prompt.feature(), "unknown", prompt.version(), hash,
                    CaseGenerator.elapsedMs(started), null, null, "ERROR", e.getMessage(), null);
            return ScenarioResult.failed(
                    "The AI model is not available right now. You can still write test cases by hand.");
        }
        long latency = CaseGenerator.elapsedMs(started);
        try {
            ScenarioParser.Result parsed = ScenarioParser.parse(answer.text(), existingTitles);
            String output = "scenarios=" + parsed.scenarios().size() + ",dropped=" + parsed.dropped();
            callLog.record(projectId, prompt.feature(), answer.model(), prompt.version(), hash, latency,
                    answer.tokensIn(), answer.tokensOut(), "OK", null, output);
            return parsed.scenarios().isEmpty()
                    ? ScenarioResult.failed("The AI model found nothing beyond the test cases already linked.")
                    : new ScenarioResult(true, parsed.scenarios(), parsed.dropped(), null);
        } catch (AiOutputException e) {
            callLog.record(projectId, prompt.feature(), answer.model(), prompt.version(), hash, latency,
                    answer.tokensIn(), answer.tokensOut(), "INVALID_OUTPUT", e.getMessage(), null);
            return ScenarioResult.failed(
                    "The AI model gave an answer that could not be used. Try again, or write test cases by hand.");
        }
    }
}
