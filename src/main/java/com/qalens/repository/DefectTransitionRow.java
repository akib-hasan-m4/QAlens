package com.qalens.repository;

import com.qalens.domain.DefectStatus;
import java.time.OffsetDateTime;

public interface DefectTransitionRow {

    DefectStatus getFromStatus();

    DefectStatus getToStatus();

    String getComment();

    String getChangedByName();

    OffsetDateTime getChangedAt();
}
