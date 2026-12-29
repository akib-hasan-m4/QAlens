package com.qalens.ai;

import java.util.List;
import java.util.regex.Pattern;

/** Puts untrusted text into a prompt between tags the text itself cannot close. */
final class PromptData {

    static final int MAX_BODY = 4000;

    /** The start of one of our own tags inside the data. Other uses of {@code <}, such as "< 5 s", keep their meaning. */
    private static final Pattern TAG =
            Pattern.compile("<(?=\\s*/?\\s*(requirement|existing_cases|scenarios))", Pattern.CASE_INSENSITIVE);

    private PromptData() {
    }

    static String requirement(String key, String title, String body) {
        StringBuilder s = new StringBuilder("<requirement>\n");
        if (key != null && !key.isBlank()) {
            s.append(clean(key, 50)).append(": ");
        }
        s.append(clean(title, 500));
        if (body != null && !body.isBlank()) {
            s.append("\n\n").append(clean(body, MAX_BODY));
        }
        return s.append("\n</requirement>").toString();
    }

    /** One line per item, so an item cannot pose as several. */
    static String list(String tag, List<String> items, int maxItems, int maxLength) {
        StringBuilder s = new StringBuilder("<").append(tag).append(">\n");
        items.stream().limit(maxItems)
                .forEach(i -> s.append("- ").append(clean(i.replaceAll("\\s+", " "), maxLength)).append('\n'));
        return s.append("</").append(tag).append('>').toString();
    }

    private static String clean(String text, int max) {
        String t = TAG.matcher(text).replaceAll("(").strip();
        return t.length() <= max ? t : t.substring(0, max).strip();
    }
}
