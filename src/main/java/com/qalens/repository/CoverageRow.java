package com.qalens.repository;

import com.qalens.domain.CoverageStatus;
import com.qalens.domain.ExecutionStatus;

/** One requirement of the matrix; {@code latest} is the worst latest result among its cases, null with no cases. */
public record CoverageRow(long id, String extKey, String title, int cases, ExecutionStatus latest,
                          CoverageStatus status) {
}
