package com.qalens.unit;

import static org.assertj.core.api.Assertions.assertThat;

import com.qalens.domain.TestStep;
import com.qalens.service.testcase.StepDiff;
import com.qalens.service.testcase.StepDiff.Kind;
import com.qalens.service.testcase.StepDiff.Row;
import java.util.List;
import org.junit.jupiter.api.Test;

class StepDiffTest {

    private static TestStep s(String action, String expected) {
        return new TestStep(action, expected);
    }

    private static List<Kind> kinds(List<Row> rows) {
        return rows.stream().map(Row::kind).toList();
    }

    @Test
    void identicalListsAreAllSame() {
        var steps = List.of(s("a", "1"), s("b", "2"));
        assertThat(kinds(StepDiff.of(steps, steps))).containsExactly(Kind.SAME, Kind.SAME);
    }

    @Test
    void appendedStepIsAdded() {
        var rows = StepDiff.of(List.of(s("a", "1")), List.of(s("a", "1"), s("b", "2")));
        assertThat(kinds(rows)).containsExactly(Kind.SAME, Kind.ADDED);
        assertThat(rows.get(1).leftNo()).isNull();
        assertThat(rows.get(1).rightNo()).isEqualTo(2);
    }

    @Test
    void droppedStepIsRemoved() {
        var rows = StepDiff.of(List.of(s("a", "1"), s("b", "2"), s("c", "3")), List.of(s("a", "1"), s("c", "3")));
        assertThat(kinds(rows)).containsExactly(Kind.SAME, Kind.REMOVED, Kind.SAME);
        assertThat(rows.get(1).leftNo()).isEqualTo(2);
        assertThat(rows.get(2).leftNo()).isEqualTo(3);
        assertThat(rows.get(2).rightNo()).isEqualTo(2);
    }

    @Test
    void editedStepIsOneChangedRowWithFieldFlags() {
        var rows = StepDiff.of(List.of(s("a", "1"), s("pay", "ok")), List.of(s("a", "1"), s("pay", "receipt")));
        assertThat(kinds(rows)).containsExactly(Kind.SAME, Kind.CHANGED);
        assertThat(rows.get(1).actionChanged()).isFalse();
        assertThat(rows.get(1).expectedChanged()).isTrue();
    }

    @Test
    void extraUnmatchedStepsAfterPairingStayAddedOrRemoved() {
        var rows = StepDiff.of(List.of(s("x", "1")), List.of(s("y", "1"), s("z", "2"), s("w", "3")));
        assertThat(kinds(rows)).containsExactly(Kind.CHANGED, Kind.ADDED, Kind.ADDED);
        assertThat(rows.get(0).actionChanged()).isTrue();
        assertThat(rows.get(0).expectedChanged()).isFalse();
    }

    @Test
    void emptySidesWork() {
        assertThat(StepDiff.of(List.of(), List.of())).isEmpty();
        assertThat(kinds(StepDiff.of(List.of(s("a", "1")), List.of()))).containsExactly(Kind.REMOVED);
        assertThat(kinds(StepDiff.of(List.of(), List.of(s("a", "1"))))).containsExactly(Kind.ADDED);
    }

    @Test
    void reorderedStepsKeepTheLongestCommonRun() {
        var a = s("a", "1");
        var b = s("b", "2");
        var c = s("c", "3");
        var rows = StepDiff.of(List.of(a, b, c), List.of(b, c, a));
        assertThat(rows.stream().filter(r -> r.kind() == Kind.SAME).map(Row::left)).containsExactly(b, c);
        assertThat(kinds(rows)).containsExactly(Kind.REMOVED, Kind.SAME, Kind.SAME, Kind.ADDED);
    }
}
