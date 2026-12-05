package com.qalens.service.run;

import java.util.Locale;

/** Byte counts and durations as people read them. */
final class Sizes {

    private Sizes() {
    }

    static String human(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024));
    }

    /** {@code null} for no time recorded; under a minute reads "<1 min". */
    static String duration(Long ms) {
        if (ms == null) {
            return null;
        }
        long minutes = ms / 60_000;
        if (minutes == 0) {
            return "<1 min";
        }
        return minutes < 60 ? minutes + " min" : minutes / 60 + " h" + (minutes % 60 == 0 ? "" : " " + minutes % 60 + " min");
    }
}
