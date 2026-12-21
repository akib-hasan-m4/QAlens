package com.qalens.ingest;

/** A requirement statement taken from a requirements document. */
public record RequirementRecord(String sourceRef, String extKey, String title, String body) {
}
