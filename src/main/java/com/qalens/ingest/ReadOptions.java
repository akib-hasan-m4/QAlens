package com.qalens.ingest;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Narrows what a reader takes. {@code only} lists the sub-projects to import (e.g. "spark", "jdt"; empty means all);
 * {@code limit} caps the records per project (0 means no cap), which is meant for quick local trials only.
 */
public record ReadOptions(Set<String> only, int limit) {

    public ReadOptions {
        only = only == null ? Set.of()
                : only.stream().map(s -> s.trim().toLowerCase(Locale.ROOT)).filter(s -> !s.isEmpty())
                        .collect(Collectors.toUnmodifiableSet());
        if (limit < 0) {
            throw new IllegalArgumentException("limit must be 0 or more");
        }
    }

    public static ReadOptions all() {
        return new ReadOptions(Set.of(), 0);
    }

    public boolean includes(String name) {
        return only.isEmpty() || only.contains(name.toLowerCase(Locale.ROOT));
    }

    public boolean full(int count) {
        return limit > 0 && count >= limit;
    }
}
