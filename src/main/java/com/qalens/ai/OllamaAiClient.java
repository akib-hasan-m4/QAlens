package com.qalens.ai;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.ollama.api.OllamaOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Calls the local Ollama server, bounded by a hard timeout. Chat uses JSON mode with a low temperature. Decisions go
 * to a separate small model through {@code /api/generate} with thinking off and a few output tokens, optionally
 * pinned to the CPU ({@code num_gpu: 0}) so the GPU stays free for the chat and embedding models.
 */
@Component
@ConditionalOnProperty(name = "qalens.ai.provider", havingValue = "ollama", matchIfMissing = true)
class OllamaAiClient implements AiClient {

    private final ChatModel chatModel;
    private final EmbeddingModel embeddingModel;
    private final Duration timeout;
    private final String configuredModel;
    private final String configuredEmbeddingModel;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final RestClient ollama;
    private final AiModels models;

    OllamaAiClient(ChatModel chatModel, EmbeddingModel embeddingModel,
            @Value("${qalens.ai.timeout:90s}") Duration timeout,
            @Value("${spring.ai.ollama.chat.options.model:unknown}") String configuredModel,
            @Value("${spring.ai.ollama.embedding.options.model:unknown}") String configuredEmbeddingModel,
            @Value("${spring.ai.ollama.base-url:http://localhost:11434}") String baseUrl, AiModels models) {
        this.chatModel = chatModel;
        this.embeddingModel = embeddingModel;
        this.timeout = timeout;
        this.configuredModel = configuredModel;
        this.configuredEmbeddingModel = configuredEmbeddingModel;
        this.ollama = RestClient.builder().baseUrl(baseUrl).build();
        this.models = models;
    }

    @Override
    public AiCompletion decide(AiPrompt prompt) {
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("temperature", 0);
        options.put("num_predict", AiModels.DECISION_MAX_TOKENS);
        if (models.decisionOnCpu()) {
            options.put("num_gpu", 0);
        }
        Map<String, Object> body = Map.of("model", models.decisionModel(), "prompt", prompt.user(), "stream", false,
                "think", false, "options", options);
        Map<?, ?> response = withTimeout(() -> ollama.post().uri("/api/generate")
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(Map.class),
                models.decisionTimeout());
        if (response == null || !(response.get("response") instanceof String text)) {
            throw new AiUnavailableException("The decision model returned no answer");
        }
        return new AiCompletion(text, models.decisionModel(), number(response.get("prompt_eval_count")),
                number(response.get("eval_count")));
    }

    private static Integer number(Object value) {
        return value instanceof Number n ? n.intValue() : null;
    }

    @Override
    public AiCompletion complete(AiPrompt prompt) {
        OllamaOptions options = OllamaOptions.builder().format("json").temperature(0.2).build();
        Prompt request = new Prompt(
                List.of(new SystemMessage(prompt.system()), new UserMessage(prompt.user())), options);
        ChatResponse response = withTimeout(() -> chatModel.call(request));
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            throw new AiUnavailableException("The model returned no content");
        }
        var meta = response.getMetadata();
        String model = meta.getModel() == null || meta.getModel().isBlank() ? configuredModel : meta.getModel();
        var usage = meta.getUsage();
        return new AiCompletion(response.getResult().getOutput().getText(), model,
                usage == null ? null : usage.getPromptTokens(), usage == null ? null : usage.getCompletionTokens());
    }

    @Override
    public AiEmbeddings embed(List<String> texts) {
        EmbeddingResponse response = withTimeout(() -> embeddingModel.embedForResponse(texts));
        if (response == null || response.getResults().size() != texts.size()) {
            throw new AiUnavailableException("The embedding model returned the wrong number of vectors");
        }
        List<float[]> vectors = response.getResults().stream().map(Embedding::getOutput).toList();
        if (vectors.stream().anyMatch(v -> v == null || v.length != DIMENSIONS)) {
            throw new AiUnavailableException("The embedding model must produce " + DIMENSIONS + " dimensions");
        }
        var meta = response.getMetadata();
        String model = meta.getModel() == null || meta.getModel().isBlank() ? configuredEmbeddingModel : meta.getModel();
        var usage = meta.getUsage();
        return new AiEmbeddings(vectors, model, usage == null ? null : usage.getPromptTokens());
    }

    private <T> T withTimeout(Callable<T> work) {
        return withTimeout(work, timeout);
    }

    private <T> T withTimeout(Callable<T> work, Duration timeout) {
        Future<T> call = executor.submit(work);
        try {
            return call.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            call.cancel(true);
            throw new AiUnavailableException("The model did not answer within " + timeout.toSeconds() + " seconds", e);
        } catch (InterruptedException e) {
            call.cancel(true);
            Thread.currentThread().interrupt();
            throw new AiUnavailableException("Interrupted while waiting for the model", e);
        } catch (ExecutionException e) {
            throw new AiUnavailableException("The model call failed: " + e.getCause().getClass().getSimpleName(), e);
        }
    }
}
