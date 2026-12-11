package pl.bankzartow.post;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link AlternateEndingsGenerator} that calls the Anthropic Messages API over HTTP using
 * {@link WebClient}, consuming the response as a Server-Sent Events stream.
 *
 * <p>Each {@link AlternateEnding} is emitted as soon as a complete line (proposal) is
 * accumulated from the incoming token deltas — incremental delivery at proposal granularity,
 * not at token granularity.
 *
 * <p>Error contract (from SCOPE E-RX and T-012): any failure — non-2xx HTTP status,
 * {@code event: error} mid-stream, malformed event data, unacceptable {@code stop_reason},
 * missing {@code message_stop}, buffer overflow, or connection loss — ends the stream with
 * an error. No automatic retry and no fallback to another provider. Success requires both
 * {@code stop_reason: end_turn} in {@code message_delta} AND a subsequent {@code message_stop}.
 *
 * <p>Logging is neutral: no API key, no request text, no response content, no URL token.
 * Transport exceptions are sanitized at the adapter boundary so credential-bearing causes
 * never escape to callers.
 */
public class AnthropicAlternateEndingsGenerator implements AlternateEndingsGenerator {

    private static final Logger log = LoggerFactory.getLogger(AnthropicAlternateEndingsGenerator.class);

    private static final String API_PATH = "/v1/messages";
    private static final String HEADER_API_KEY = "x-api-key";
    private static final String HEADER_VERSION = "anthropic-version";
    private static final ParameterizedTypeReference<ServerSentEvent<String>> SSE_TYPE =
            new ParameterizedTypeReference<>() {};
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    // terminal state values (per-subscription int[1])
    private static final int STATE_PENDING = 0;
    private static final int STATE_END_TURN_ACCEPTED = 1;
    private static final int STATE_FULLY_TERMINATED = 2;

    private final WebClient webClient;
    private final String apiKey;
    private final String model;
    private final String apiVersion;
    private final int maxOutputTokens;
    private final int maxLineLength;

    AnthropicAlternateEndingsGenerator(WebClient webClient,
                                        String apiKey,
                                        AnthropicProperties properties,
                                        int maxLineLength) {
        this.webClient = Objects.requireNonNull(webClient, "webClient");
        this.apiKey = Objects.requireNonNull(apiKey, "apiKey");
        this.model = Objects.requireNonNull(properties.model(), "model");
        this.apiVersion = Objects.requireNonNull(properties.apiVersion(), "apiVersion");
        this.maxOutputTokens = properties.maxOutputTokens();
        this.maxLineLength = maxLineLength;
    }

    @Override
    public Flux<AlternateEnding> generate(AlternateEndingsRequest request) {
        Objects.requireNonNull(request, "request");
        log.debug("Requesting alternate endings from Anthropic");

        Flux<ServerSentEvent<String>> sseEvents = webClient.post()
                .uri(API_PATH)
                .header(HEADER_API_KEY, apiKey)
                .header(HEADER_VERSION, apiVersion)
                .bodyValue(buildRequestBody(request))
                .retrieve()
                .onStatus(status -> !status.is2xxSuccessful(),
                        resp -> Mono.error(new AnthropicHttpStatusError(resp.statusCode().value())))
                .bodyToFlux(SSE_TYPE);

        return Flux.<AlternateEnding>create(sink -> {
            StringBuilder buf = new StringBuilder();
            int[] state = {STATE_PENDING};

            Disposable sub = sseEvents.subscribe(
                    event -> handleSseEvent(event, buf, maxLineLength, state, sink),
                    error -> sink.error(sanitizeTransportError(error)),
                    () -> {
                        if (state[0] != STATE_FULLY_TERMINATED) {
                            sink.error(new RuntimeException(
                                    "SSE stream ended without valid message_stop"));
                        } else {
                            flushRemaining(buf, sink);
                            sink.complete();
                        }
                    });
            sink.onCancel(sub::dispose);
            sink.onDispose(sub::dispose);
        })
                .doOnComplete(() -> log.debug("Anthropic alternate endings stream completed"))
                .doOnError(e -> log.debug("Anthropic alternate endings stream error: {}",
                        e.getClass().getSimpleName()));
    }

    private static void handleSseEvent(ServerSentEvent<String> event, StringBuilder buf,
            int maxLen, int[] state, FluxSink<AlternateEnding> sink) {

        String eventName = event.event();

        if (state[0] == STATE_FULLY_TERMINATED) {
            sink.error(new RuntimeException("Anthropic event received after message_stop"));
            return;
        }

        if ("error".equals(eventName)) {
            sink.error(new RuntimeException("Anthropic SSE error event received"));
            return;
        }

        if ("message_delta".equals(eventName)) {
            String data = event.data();
            if (data == null) return;
            try {
                JsonNode root = JSON_MAPPER.readTree(data);
                JsonNode stopReasonNode = root.path("delta").path("stop_reason");
                if (!stopReasonNode.isMissingNode() && !stopReasonNode.isNull()) {
                    String stopReason = stopReasonNode.asText();
                    if ("end_turn".equals(stopReason)) {
                        state[0] = STATE_END_TURN_ACCEPTED;
                    } else {
                        sink.error(new RuntimeException("Anthropic unacceptable stop_reason"));
                    }
                }
            } catch (Exception e) {
                sink.error(new RuntimeException("Failed to parse Anthropic message_delta"));
            }
            return;
        }

        if ("message_stop".equals(eventName)) {
            String stopData = event.data();
            try {
                if (stopData == null || stopData.isBlank()) {
                    throw new IllegalArgumentException("message_stop has no data");
                }
                JsonNode node = JSON_MAPPER.readTree(stopData);
                if (!node.isObject() || !"message_stop".equals(node.path("type").asText())) {
                    throw new IllegalArgumentException("message_stop data has unexpected type");
                }
            } catch (Exception e) {
                sink.error(new RuntimeException("Failed to parse Anthropic message_stop data"));
                return;
            }
            if (state[0] == STATE_END_TURN_ACCEPTED) {
                state[0] = STATE_FULLY_TERMINATED;
            } else {
                sink.error(new RuntimeException(
                        "Anthropic message_stop received without prior end_turn"));
            }
            return;
        }

        if (!"content_block_delta".equals(eventName)) {
            return; // ping, message_start, content_block_start/stop — skip
        }

        String data = event.data();
        if (data == null) return;
        try {
            JsonNode root = JSON_MAPPER.readTree(data);
            JsonNode delta = root.path("delta");
            if ("text_delta".equals(delta.path("type").asText())) {
                String text = delta.path("text").asText();
                if (!text.isEmpty()) {
                    emitCompleteLines(buf, text, maxLen, sink);
                }
            }
        } catch (Exception e) {
            sink.error(new RuntimeException("Failed to parse Anthropic content_block_delta data"));
        }
    }

    private static void emitCompleteLines(StringBuilder buf, String delta, int maxLen,
            FluxSink<AlternateEnding> sink) {
        buf.append(delta);
        int pos;
        while ((pos = buf.indexOf("\n")) >= 0) {
            String line = normalize(buf.substring(0, pos));
            buf.delete(0, pos + 1);
            if (!line.isBlank()) {
                int length = line.codePointCount(0, line.length());
                if (length > maxLen) {
                    sink.error(new RuntimeException(
                            "Anthropic response line exceeds maximum length: " + length));
                    return;
                }
                sink.next(new AlternateEnding(line));
            }
        }
        if (buf.length() > maxLen * 2 + 10) {
            sink.error(new RuntimeException(
                    "Anthropic response accumulating line exceeds maximum length"));
            return;
        }
        String stripped = buf.toString().strip();
        boolean mightBeIncompleteNumericPrefix = !stripped.isEmpty()
                && stripped.chars().allMatch(Character::isDigit);
        if (!mightBeIncompleteNumericPrefix) {
            String bufPreview = normalize(buf.toString());
            if (!bufPreview.isBlank() && bufPreview.codePointCount(0, bufPreview.length()) > maxLen) {
                sink.error(new RuntimeException(
                        "Anthropic response accumulating line exceeds maximum length"));
            }
        }
    }

    private static void flushRemaining(StringBuilder buf, FluxSink<AlternateEnding> sink) {
        String remaining = normalize(buf.toString());
        if (!remaining.isBlank()) {
            sink.next(new AlternateEnding(remaining));
        }
    }

    /** Strips leading "1. " / "1) " numbering; requires explicit punctuation after the digit. */
    static String normalize(String line) {
        return line.strip().replaceFirst("^\\d+[.)]+\\s+", "").strip();
    }

    /**
     * Sanitizes transport-layer errors so that {@link WebClientRequestException}, which stores
     * a copy of outgoing request headers including {@code x-api-key}, never escapes as a cause.
     * Only {@link AnthropicHttpStatusError} (our own typed class) is passed through; all other
     * exceptions — including any external exception whose message begins with "Anthropic " — are
     * replaced with a fixed-category message.
     */
    static Throwable sanitizeTransportError(Throwable error) {
        if (error instanceof WebClientRequestException) {
            return new RuntimeException("Anthropic connection failed");
        }
        if (error instanceof AnthropicHttpStatusError) {
            return error;
        }
        return new RuntimeException("Anthropic stream error");
    }

    private static final class AnthropicHttpStatusError extends RuntimeException {
        AnthropicHttpStatusError(int statusCode) {
            super("Anthropic API returned HTTP " + statusCode);
        }
    }

    private Map<String, Object> buildRequestBody(AlternateEndingsRequest request) {
        return Map.of(
                "model", model,
                "max_tokens", maxOutputTokens,
                "stream", true,
                "thinking", Map.of("type", "adaptive"),
                "output_config", Map.of("effort", "high"),
                "messages", List.of(Map.of(
                        "role", "user",
                        "content", buildUserContent(request))));
    }

    private static String buildUserContent(AlternateEndingsRequest request) {
        return "Zaproponuj 3 alternatywne, zabawne puenty do żartu. "
                + "Każda puenta to JEDNO krótkie, mocne zdanie w stylu \"drop the mic\" — "
                + "bez rozwijania, bez tłumaczenia żartu, bez dodatkowych zdań po puencie. "
                + "Postaw na nieoczekiwany zwrot akcji, absurd, ironię lub grę słów, "
                + "ale podane maksymalnie zwięźle — jak w dobrym standupie, nie w opowiadaniu. "
                + "Unikaj oczywistych i przewidywalnych zakończeń oraz przegadanych, wielozdaniowych puent. "
                + "Napisz tylko trzy puenty, każdą w osobnej linii, bez numerowania i bez dodatkowego tekstu.\n\n"
                + "Wstęp: " + request.intro() + "\n"
                + "Puenta oryginalna: " + request.originalEnding();
    }
}
