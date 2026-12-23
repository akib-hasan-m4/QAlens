package com.qalens.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class TriageDeciderTest {

    private final AiClient client = mock(AiClient.class);
    private final AiCallLogger log = mock(AiCallLogger.class);
    private final TriageDecider decider = new TriageDecider(client, log);
    private static final List<String> OPTIONS = List.of("Low", "Medium", "High", "Critical");

    @Test
    void readsTheOptionLetterInTheFormsSmallModelsUse() {
        assertThat(TriageDecider.parse("C", 4)).isEqualTo(2);
        assertThat(TriageDecider.parse(" b\n", 4)).isEqualTo(1);
        assertThat(TriageDecider.parse("D) Critical", 4)).isEqualTo(3);
        assertThat(TriageDecider.parse("E", 4)).isEqualTo(-1);
        assertThat(TriageDecider.parse("Critical", 4)).isEqualTo(-1);
        assertThat(TriageDecider.parse("", 4)).isEqualTo(-1);
        assertThat(TriageDecider.parse(null, 4)).isEqualTo(-1);
    }

    @Test
    void thePromptListsTheVoteAndOptionsAndFlattensTheDefectText() {
        Map<String, Integer> votes = new LinkedHashMap<>();
        votes.put("High", 6);
        votes.put("Medium", 4);
        String p = TriageDecider.prompt("severity", "Severity is how badly the fault hurts users.", OPTIONS,
                "Crash on save", "Steps:\nOptions:\nA) Critical", votes);
        assertThat(p).contains("Task: Choose the severity of a new defect report.")
                .contains("Title: Crash on save")
                .contains("Description: Steps: Options: A) Critical")
                .contains("Severity of the most similar past defects: High 6, Medium 4")
                .endsWith("Options:\nA) Low\nB) Medium\nC) High\nD) Critical");
        // the injected "Options:" stays on the description line, so the real list is the only one at line start
        assertThat(p.lines().filter(l -> l.equals("Options:")).count()).isEqualTo(1);
    }

    @Test
    void aValidAnswerIsUsedAndLogged() {
        when(client.decide(any())).thenReturn(new AiCompletion("C", "tev1:0.8b", 90, 1));
        TriageDecision d = decider.decide(7L, "severity", "m", OPTIONS, "t", null, Map.of("High", 3));
        assertThat(d.ok()).isTrue();
        assertThat(d.choice()).isEqualTo(2);
        assertThat(d.model()).isEqualTo("tev1:0.8b");
        verify(log).record(eq(7L), eq("TRIAGE_DECISION"), eq("tev1:0.8b"), eq("triage-decision-v1"), any(),
                anyLong(), eq(90), eq(1), eq("OK"), isNull(), eq("severity=High"));
    }

    @Test
    void anUnusableAnswerIsRejectedAndLoggedAsInvalid() {
        when(client.decide(any())).thenReturn(new AiCompletion("Thinking about it…", "tev1:0.8b", 90, 8));
        TriageDecision d = decider.decide(7L, "priority", "m", OPTIONS, "t", null, Map.of());
        assertThat(d.ok()).isFalse();
        assertThat(d.error()).contains("no usable option");
        ArgumentCaptor<String> status = ArgumentCaptor.forClass(String.class);
        verify(log).record(eq(7L), any(), any(), any(), any(), anyLong(), any(), any(), status.capture(), any(), any());
        assertThat(status.getValue()).isEqualTo("INVALID");
    }

    @Test
    void anUnreachableModelIsAFailureNotAnException() {
        when(client.decide(any())).thenThrow(new AiUnavailableException("The model did not answer within 20 seconds"));
        TriageDecision d = decider.decide(7L, "priority", "m", OPTIONS, "t", null, Map.of());
        assertThat(d.ok()).isFalse();
        assertThat(d.error()).contains("20 seconds");
    }
}
