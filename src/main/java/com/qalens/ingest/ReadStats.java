package com.qalens.ingest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What a reader noticed while reading: how many rows it saw, how source labels were mapped (e.g. "Resolved / Fixed
 * -> RESOLVED" x 2860), which rows it rejected and why, warnings about rows it kept, and free-text notes. Goes into
 * the import report.
 */
public final class ReadStats {

    private int rowsRead;
    private final Map<String, Integer> mappings = new TreeMap<>();
    private final Map<String, Integer> rejected = new TreeMap<>();
    private final Map<String, Integer> warnings = new TreeMap<>();
    private final List<String> notes = new ArrayList<>();

    public void read() {
        rowsRead++;
    }

    public void mapped(String from, Object to) {
        mappings.merge(from + " → " + to, 1, Integer::sum);
    }

    public void reject(String reason) {
        rejected.merge(reason, 1, Integer::sum);
    }

    /** Something odd about a row that was still imported, or about a pair that could not be used. */
    public void warn(String reason) {
        warnings.merge(reason, 1, Integer::sum);
    }

    public void note(String note) {
        notes.add(note);
    }

    public int rowsRead() {
        return rowsRead;
    }

    public int rejectedCount() {
        return rejected.values().stream().mapToInt(Integer::intValue).sum();
    }

    public Map<String, Integer> mappings() {
        return mappings;
    }

    public Map<String, Integer> rejected() {
        return rejected;
    }

    public Map<String, Integer> warnings() {
        return warnings;
    }

    public List<String> notes() {
        return notes;
    }
}
