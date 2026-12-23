package com.qalens.ai;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Which models do what and where they run, from configuration; shown read-only on the admin AI page. */
@Component
public class AiModels {

    /** A decision is one letter; a few spare tokens cover a stray space or newline. */
    static final int DECISION_MAX_TOKENS = 8;

    private final String chatModel;
    private final String embeddingModel;
    private final String decisionModel;
    private final boolean decisionOnCpu;
    private final Duration decisionTimeout;

    AiModels(@Value("${spring.ai.ollama.chat.options.model:unknown}") String chatModel,
             @Value("${spring.ai.ollama.embedding.options.model:unknown}") String embeddingModel,
             @Value("${qalens.ai.decision.model:tev1:0.8b}") String decisionModel,
             @Value("${qalens.ai.decision.cpu-only:true}") boolean decisionOnCpu,
             @Value("${qalens.ai.decision.timeout:20s}") Duration decisionTimeout) {
        this.chatModel = chatModel;
        this.embeddingModel = embeddingModel;
        this.decisionModel = decisionModel;
        this.decisionOnCpu = decisionOnCpu;
        this.decisionTimeout = decisionTimeout;
    }

    public String chatModel() {
        return chatModel;
    }

    public String embeddingModel() {
        return embeddingModel;
    }

    public String decisionModel() {
        return decisionModel;
    }

    public boolean decisionOnCpu() {
        return decisionOnCpu;
    }

    public Duration decisionTimeout() {
        return decisionTimeout;
    }
}
