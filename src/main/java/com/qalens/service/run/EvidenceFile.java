package com.qalens.service.run;

import org.springframework.core.io.Resource;

/** A stored evidence file ready to be sent as a download. */
public record EvidenceFile(String filename, String contentType, long sizeBytes, Resource content) {
}
