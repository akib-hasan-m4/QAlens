package com.qalens.ai;

/** A test scenario the model thinks is missing: what to test, and in one line why. Not stored. */
public record Scenario(String title, String reason) {

    public static final int MAX_TITLE = 200;
    public static final int MAX_REASON = 300;
    /** More than this in one answer makes the small local model noticeably weaker. */
    public static final int MAX_PER_REQUEST = 5;
}
