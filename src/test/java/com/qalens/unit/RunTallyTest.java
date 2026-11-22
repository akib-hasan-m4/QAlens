package com.qalens.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.qalens.common.InvalidTransitionException;
import com.qalens.domain.ExecutionStatus;
import com.qalens.domain.RunStatus;
import com.qalens.domain.TestRun;
import com.qalens.service.run.RunForm;
import com.qalens.service.run.RunTally;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RunTallyTest {

    @Test
    void missingStatusesCountAsZeroAndTalliesAdd() {
        RunTally a = RunTally.of(Map.of(ExecutionStatus.UNTESTED, 3L, ExecutionStatus.PASS, 2L));
        RunTally b = RunTally.of(Map.of(ExecutionStatus.FAIL, 1L, ExecutionStatus.BLOCKED, 1L,
                ExecutionStatus.SKIPPED, 1L));
        RunTally sum = a.plus(b);
        assertThat(sum).isEqualTo(new RunTally(3, 2, 1, 1, 1));
        assertThat(sum.total()).isEqualTo(8);
        assertThat(sum.tested()).isEqualTo(5);
        assertThat(RunTally.EMPTY.plus(a)).isEqualTo(a);
    }

    @Test
    void closingIsOneWay() {
        TestRun run = new TestRun(1L, null, "R", null, 1L);
        assertThat(run.isOpen()).isTrue();
        run.close(OffsetDateTime.now());
        assertThat(run.getStatus()).isEqualTo(RunStatus.CLOSED);
        assertThatThrownBy(() -> run.close(OffsetDateTime.now())).isInstanceOf(InvalidTransitionException.class);
        assertThatThrownBy(run::requireOpen).isInstanceOf(InvalidTransitionException.class);
    }

    @Test
    void theFormTrimsAndDropsBlankValues() {
        RunForm form = new RunForm("  Smoke  ", "   ", null, Arrays.asList(3L, null, 4L));
        assertThat(form.name()).isEqualTo("Smoke");
        assertThat(form.buildRef()).isNull();
        assertThat(form.caseIds()).containsExactly(3L, 4L);
        assertThat(new RunForm("x", null, null, null).caseIds()).isEmpty();
    }
}
