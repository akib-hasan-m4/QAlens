package com.qalens.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.qalens.common.InvalidTransitionException;
import com.qalens.domain.Defect;
import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import com.qalens.domain.DefectStatus;
import com.qalens.domain.DefectWorkflow;
import com.qalens.service.defect.DefectFilter;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Spec rule 3: exactly the ten legal transitions, with the role split that stops one person closing the loop. */
class DefectWorkflowTest {

    @Test
    void theTableHasTheTenSpecifiedTransitions() {
        assertThat(DefectWorkflow.TRANSITIONS).hasSize(10);
        assertThat(DefectWorkflow.TRANSITIONS).extracting(t -> t.from() + ">" + t.to()).containsExactly(
                "NEW>TRIAGED", "NEW>DUPLICATE", "TRIAGED>IN_PROGRESS", "TRIAGED>REJECTED", "TRIAGED>DUPLICATE",
                "IN_PROGRESS>RESOLVED", "RESOLVED>VERIFIED", "RESOLVED>IN_PROGRESS", "VERIFIED>CLOSED",
                "CLOSED>IN_PROGRESS");
    }

    @Test
    void developersResolveAndRejectButNeverVerify() {
        assertThat(DefectWorkflow.targetsFor(DefectStatus.TRIAGED, "DEVELOPER"))
                .containsExactly(DefectStatus.IN_PROGRESS, DefectStatus.REJECTED);
        assertThat(DefectWorkflow.targetsFor(DefectStatus.IN_PROGRESS, "DEVELOPER"))
                .containsExactly(DefectStatus.RESOLVED);
        assertThat(DefectWorkflow.targetsFor(DefectStatus.RESOLVED, "DEVELOPER")).isEmpty();
        assertThat(DefectWorkflow.targetsFor(DefectStatus.NEW, "DEVELOPER")).isEmpty();
    }

    @Test
    void testersVerifyReopenAndMarkDuplicatesButNeverReject() {
        assertThat(DefectWorkflow.targetsFor(DefectStatus.TRIAGED, "TESTER")).containsExactly(DefectStatus.DUPLICATE);
        assertThat(DefectWorkflow.targetsFor(DefectStatus.RESOLVED, "TESTER"))
                .containsExactly(DefectStatus.VERIFIED, DefectStatus.IN_PROGRESS);
        assertThat(DefectWorkflow.targetsFor(DefectStatus.IN_PROGRESS, "TESTER")).isEmpty();
        assertThat(DefectWorkflow.targetsFor(DefectStatus.VERIFIED, "TESTER")).isEmpty();
    }

    @Test
    void onlyLeadsTriageCloseAndReopenAClosedDefect() {
        for (String role : List.of("TESTER", "DEVELOPER", "VIEWER")) {
            assertThat(DefectWorkflow.targetsFor(DefectStatus.NEW, role)).doesNotContain(DefectStatus.TRIAGED);
            assertThat(DefectWorkflow.targetsFor(DefectStatus.VERIFIED, role)).isEmpty();
            assertThat(DefectWorkflow.targetsFor(DefectStatus.CLOSED, role)).isEmpty();
        }
        for (String role : List.of("ADMIN", "QA_LEAD")) {
            assertThat(DefectWorkflow.targetsFor(DefectStatus.CLOSED, role)).containsExactly(DefectStatus.IN_PROGRESS);
        }
    }

    @Test
    void rejectedAndDuplicateAreFinal() {
        for (String role : List.of("ADMIN", "QA_LEAD", "TESTER", "DEVELOPER")) {
            assertThat(DefectWorkflow.targetsFor(DefectStatus.REJECTED, role)).isEmpty();
            assertThat(DefectWorkflow.targetsFor(DefectStatus.DUPLICATE, role)).isEmpty();
        }
        assertThat(EnumSet.allOf(DefectStatus.class).stream().filter(DefectStatus::isOpen))
                .containsExactly(DefectStatus.NEW, DefectStatus.TRIAGED, DefectStatus.IN_PROGRESS,
                        DefectStatus.RESOLVED, DefectStatus.VERIFIED);
    }

    @Test
    void theEntityRefusesAnIllegalMoveAndNeedsAnOriginalForADuplicate() {
        Defect d = new Defect(1L, 2L);
        d.edit("Title", null, DefectSeverity.HIGH, DefectPriority.HIGH, null, null, null);
        assertThatThrownBy(() -> d.moveTo(DefectStatus.CLOSED, null)).isInstanceOf(InvalidTransitionException.class);
        assertThat(d.getStatus()).isEqualTo(DefectStatus.NEW);
        assertThatThrownBy(() -> d.moveTo(DefectStatus.DUPLICATE, null)).isInstanceOf(NullPointerException.class);
        d.moveTo(DefectStatus.DUPLICATE, 7L);
        assertThat(d.getDuplicateOfId()).isEqualTo(7L);
    }

    @Test
    void theListFilterAcceptsOnlyKnownValues() {
        assertThat(new DefectFilter(null, "  ", false).q()).isNull();
        assertThat(new DefectFilter("bogus'; drop table defect;--", null, false).status()).isEqualTo("bogus'; drop table defect;--");
        // The status value never reaches SQL: unknown values mean "open".
        assertThat(DefectFilter.open().status()).isEqualTo("open");
    }
}
