package com.qalens.service.ai;

import java.time.OffsetDateTime;

/** The admin AI page: the switch, who last changed it, and the configured models (read-only). */
public record AiSettingsView(boolean triageAiEnabled, String updatedBy, OffsetDateTime updatedAt, String chatModel,
                             String embeddingModel, String decisionModel, boolean decisionOnCpu,
                             double duplicateThreshold, long embeddedDefects, long defects) {
}
