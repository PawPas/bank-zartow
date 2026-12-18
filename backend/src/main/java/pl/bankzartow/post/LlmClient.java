package pl.bankzartow.post;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Low-level non-streaming HTTP client for the Anthropic Messages API.
 * Shared by all four roles in JokeOrchestrator.
 *
 * Uses stream:false (unlike the old SSE adapter) since all roles need
 * the full JSON response before the next role can proceed.
 *
 * Error contract: any failure ends as LlmCallException — never exposes API key,
 * prompt text, or response content. Total deadline managed by AlternateEndingsService;
 * a per-call timeout (45s in production, configurable) is enforced here so a single
 * hung call cannot eat the whole budget without a clear signal.
 *
 * Telemetry: one {@link LlmCall} row is written per call (success or failure) via
 * {@link LlmCallTelemetryService}. generationId and ownerUserId are read from Reactor
 * Context (set by the SSE controller via contextWrite); both are nullable (null outside
 * of a generation request, e.g. in direct tests).
 */
class LlmClient implements LlmPort {

    private static final Logger log = LoggerFactory.getLogger(LlmClient.class);
    private static final String API_PATH = "/v1/messages";
    private static final String HEADER_API_KEY = "x-api-key";
    private static final String HEADER_VERSION = "anthropic-version";
    static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();
    /** Production per-call timeout. Overridable via the constructor (tests use a short value).
     * 45s rather than 20s: production telemetry (T-018 rollout) showed the Doctor role
     * batching several REVISE proposals with effort=high regularly exceeds 20s even though
     * Writer/Critic typically finish in 18-20s — 20s was too tight and caused real requests
     * to fail with a spurious timeout rather than a genuine provider error. */
    static final Duration DEFAULT_PER_CALL_TIMEOUT = Duration.ofSeconds(45);

    private final WebClient webClient;
    private final String apiKey;
    private final String model;
    private final String apiVersion;
    private final Duration perCallTimeout;
    private final LlmCallTelemetryService telemetryService;

    /** Production constructor: uses {@link #DEFAULT_PER_CALL_TIMEOUT}. */
    LlmClient(WebClient webClient, String apiKey, String model, String apiVersion,
              LlmCallTelemetryService telemetryService) {
        this(webClient, apiKey, model, apiVersion, DEFAULT_PER_CALL_TIMEOUT, telemetryService);
    }

    LlmClient(WebClient webClient, String apiKey, String model, String apiVersion,
              Duration perCallTimeout, LlmCallTelemetryService telemetryService) {
        this.webClient = Objects.requireNonNull(webClient, "webClient");
        this.apiKey = Objects.requireNonNull(apiKey, "apiKey");
        this.model = Objects.requireNonNull(model, "model");
        this.apiVersion = Objects.requireNonNull(apiVersion, "apiVersion");
        this.perCallTimeout = Objects.requireNonNull(perCallTimeout, "perCallTimeout");
        this.telemetryService = Objects.requireNonNull(telemetryService, "telemetryService");
    }

    @Override
    public String modelName() {
        return model;
    }

    @Override
    public String provider() {
        return "anthropic";
    }

    @Override
    public Mono<String> call(String role, String promptVersion,
                      String systemPrompt, String userMessage,
                      int maxTokens, ThinkingConfig thinking) {
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(systemPrompt, "systemPrompt");
        Objects.requireNonNull(userMessage, "userMessage");
        Objects.requireNonNull(thinking, "thinking");

        Map<String, Object> body = buildBody(systemPrompt, userMessage, maxTokens, thinking);

        return Mono.deferContextual(ctx -> {
            String generationId = ctx.getOrDefault("generationId", null);
            String ownerUserId = ctx.getOrDefault("ownerUserId", null);
            long startMs = System.currentTimeMillis();

            return webClient.post()
                    .uri(API_PATH)
                    .header(HEADER_API_KEY, apiKey)
                    .header(HEADER_VERSION, apiVersion)
                    .bodyValue(body)
                    .retrieve()
                    .onStatus(status -> !status.is2xxSuccessful(),
                            resp -> Mono.error(new LlmHttpStatusError(resp.statusCode().value())))
                    .bodyToMono(String.class)
                    .timeout(perCallTimeout)
                    .map(LlmClient::parseBody)
                    .doOnSuccess(parsed -> {
                        long durationMs = System.currentTimeMillis() - startMs;
                        telemetryService.record(generationId, role, "anthropic", model,
                                promptVersion, parsed.inputTokens(), parsed.outputTokens(),
                                durationMs, parsed.stopReason(), null, ownerUserId);
                    })
                    .doOnError(e -> {
                        long durationMs = System.currentTimeMillis() - startMs;
                        telemetryService.record(generationId, role, "anthropic", model,
                                promptVersion, null, null, durationMs, null,
                                e.getClass().getSimpleName(), ownerUserId);
                    })
                    .onErrorMap(e -> !(e instanceof LlmCallException), LlmClient::sanitizeError)
                    .map(ParsedResponse::text)
                    .doOnSubscribe(s -> log.debug("LLM call started"))
                    .doOnSuccess(s -> log.debug("LLM call completed"))
                    .doOnError(e -> log.debug("LLM call error: {}", e.getClass().getSimpleName()));
        });
    }

    private Map<String, Object> buildBody(String systemPrompt, String userMessage,
                                           int maxTokens, ThinkingConfig thinking) {
        Map<String, Object> body = new HashMap<>();
        body.put("model", model);
        body.put("max_tokens", maxTokens);
        body.put("stream", false);
        body.put("system", systemPrompt);
        body.put("messages", List.of(Map.of("role", "user", "content", userMessage)));
        if (thinking.enabled()) {
            body.put("thinking", Map.of("type", "adaptive"));
            body.put("output_config", Map.of("effort", thinking.effort()));
        }
        return body;
    }

    private record ParsedResponse(String text, Integer inputTokens, Integer outputTokens,
                                   String stopReason) {}

    private static ParsedResponse parseBody(String responseBody) {
        try {
            JsonNode root = JSON_MAPPER.readTree(responseBody);
            String stopReason = root.path("stop_reason").asText();
            if (!"end_turn".equals(stopReason)) {
                throw new LlmCallException("Unacceptable stop_reason: " + stopReason);
            }
            JsonNode content = root.path("content");
            // Concatenate every text block. A response may split its text output
            // across several blocks (e.g. interleaved with thinking blocks, which
            // are skipped); keeping only the last one would drop earlier output.
            StringBuilder text = new StringBuilder();
            if (content.isArray()) {
                for (JsonNode block : content) {
                    if ("text".equals(block.path("type").asText())) {
                        text.append(block.path("text").asText());
                    }
                }
            }
            if (text.isEmpty() || text.toString().isBlank()) {
                throw new LlmCallException("No text content in LLM response");
            }
            JsonNode usage = root.path("usage");
            Integer inputTokens = usage.isMissingNode() ? null
                    : (usage.path("input_tokens").isMissingNode() ? null
                       : usage.path("input_tokens").asInt());
            Integer outputTokens = usage.isMissingNode() ? null
                    : (usage.path("output_tokens").isMissingNode() ? null
                       : usage.path("output_tokens").asInt());
            return new ParsedResponse(text.toString(), inputTokens, outputTokens, stopReason);
        } catch (LlmCallException e) {
            throw e;
        } catch (Exception e) {
            throw new LlmCallException("Failed to parse LLM response");
        }
    }

    /** Kept for backward compatibility with tests that call extractTextContent directly. */
    static String extractTextContent(String responseBody) {
        return parseBody(responseBody).text();
    }

    static String extractJson(String text) {
        String s = text.strip();
        if (s.startsWith("```json")) {
            int end = s.lastIndexOf("```");
            if (end > 7) return s.substring(7, end).strip();
        }
        if (s.startsWith("```")) {
            int end = s.lastIndexOf("```");
            if (end > 3) return s.substring(3, end).strip();
        }
        int objStart = s.indexOf('{');
        int arrStart = s.indexOf('[');
        if (objStart >= 0 && (arrStart < 0 || objStart < arrStart)) {
            return s.substring(objStart);
        }
        if (arrStart >= 0) {
            return s.substring(arrStart);
        }
        return s;
    }

    static Throwable sanitizeError(Throwable error) {
        if (error instanceof WebClientRequestException) {
            return new LlmCallException("LLM connection failed");
        }
        return new LlmCallException("LLM call failed");
    }

    record ThinkingConfig(boolean enabled, String effort) {
        static ThinkingConfig disabled() {
            return new ThinkingConfig(false, null);
        }
        static ThinkingConfig highEffort() {
            return new ThinkingConfig(true, "high");
        }
    }

    static class LlmCallException extends RuntimeException {
        LlmCallException(String message) {
            super(message);
        }
    }

    static class LlmHttpStatusError extends LlmCallException {
        LlmHttpStatusError(int statusCode) {
            super("LLM API returned HTTP " + statusCode);
        }
    }
}
