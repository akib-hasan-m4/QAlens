package com.qalens.repository;

import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import com.qalens.domain.DefectStatus;
import java.time.OffsetDateTime;

/** One defect list line; shaped by the aliases in {@link DefectRepository}. */
public interface DefectRow {

    Long getId();

    String getTitle();

    DefectSeverity getSeverity();

    DefectPriority getPriority();

    String getComponent();

    DefectStatus getStatus();

    Long getAssigneeId();

    String getAssigneeName();

    String getReporterName();

    OffsetDateTime getCreatedAt();
}
