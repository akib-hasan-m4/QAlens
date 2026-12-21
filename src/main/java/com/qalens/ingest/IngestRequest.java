package com.qalens.ingest;

import java.nio.file.Path;

/**
 * One import: which reader, where its files are, which organisation receives the projects, and the member who is
 * made ADMIN of each new project (and is recorded as having started the run).
 */
public record IngestRequest(String source, Path location, String orgSlug, String ownerEmail, ReadOptions options) {
}
