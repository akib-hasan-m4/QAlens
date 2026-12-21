package com.qalens.ingest;

import java.util.List;

/**
 * Everything one reader produced from one source, before anything is written. {@code stats} carries what the reader
 * saw along the way: label mappings, rejected rows and notes for the import report.
 */
public record Dataset(String source, List<DatasetProject> projects, ReadStats stats) {

    public Dataset {
        projects = List.copyOf(projects);
    }
}
