package com.qalens.ingest.source;

/** Small text clean-ups every reader needs before a value reaches the database. */
final class Text {

    private Text() {
    }

    /** Null for blank; otherwise trimmed, with NUL characters removed (PostgreSQL rejects them in text columns). */
    static String clean(String value) {
        if (value == null) {
            return null;
        }
        String v = value.replace("\u0000", "").strip();
        return v.isEmpty() ? null : v;
    }

    /** Like {@link #clean} and also folds every run of whitespace, including line breaks, into one space. */
    static String oneLine(String value) {
        String v = clean(value);
        return v == null ? null : v.replaceAll("\\s+", " ");
    }

    static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max - 1).stripTrailing() + "…";
    }
}
