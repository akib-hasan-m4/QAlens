package com.qalens.domain;

/** A run is created {@code OPEN} and can be closed once; a closed run accepts no further changes. */
public enum RunStatus {
    OPEN,
    CLOSED
}
