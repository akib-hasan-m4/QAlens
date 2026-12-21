package com.qalens.ingest;

import java.util.List;

/**
 * One QAlens project to create (or find again) and fill. {@code sourceRef} identifies it across re-runs, e.g.
 * {@code gitbugs:spark}.
 */
public record DatasetProject(String sourceRef, String name, String description, List<DefectRecord> defects,
                             List<RequirementRecord> requirements, List<DuplicatePair> pairs) {

    public DatasetProject {
        defects = List.copyOf(defects);
        requirements = List.copyOf(requirements);
        pairs = List.copyOf(pairs);
    }
}
