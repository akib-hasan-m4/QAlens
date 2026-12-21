package com.qalens.service.defect;

import com.qalens.domain.DefectStatus;

/** A defect linked to a result, as the execution page lists it. */
public record LinkedDefect(Long id, String title, DefectStatus status) {
}
