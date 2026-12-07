package pl.bankzartow.post;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SynchronousSink;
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
 * {@code event: error} mid-stream, malformed event data, {@code max_tokens} truncation, or
 * connection loss — ends the stream with an error. No automatic retry and no fallback to
 * another provider.
 *
 * <p>Logging is neutral: no API key, no request text, no response content.
 */
public class AnthropicAlternateEndingsGenerator implements AlternateEndingsGenerator {

    private static final Logger log = LoggerFactory.getLogger(AnthropicAlternateEndingsGenerator.class);

    private static final String API_PATH = "/v1/messages";
    private static final String HEADER_API_KEY = "x-api-key";
    private static final String HEADER_VERSION = "anthropic-version";
    private static final ParameterizedTypeReference<ServerSentEvent<String>> SSE_TYPE =
            new ParameterizedTypeReference<>() {};
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    private final WebClient webClient;
    private final String apiKey;
    private final String model;
    private final String apiVersion;
    private final int maxOutputTokens;

    AnthropicAlternateEndingsGenerator(WebClient webClient,
                                        String apiKey,
                                        AnthropicProperties properties) {
        this.webClient = Objects.requireNonNull(webClient, "webClient");
        this.apiKey = Objects.requireNonNull(apiKey, "apiKey");
        this.model = Objects.requireNonNull(properties.model(), "model");
        this.apiVersion = Objects.requireNonNull(properties.apiVersion(), "apiVersion");
        this.maxOutputTokens = properties.maxOutputTokens();
    }

    @Override
    public Flux<AlternateEnding> generate(AlternateEndingsRequest request) {
        Objects.requireNonNull(request, "request");
        log.debug("Requesting alternate endings from Anthropic");

        Flux<String> textDeltas = webClient.post()
                .uri(API_PATH)
                .header(HEADER_API_KEY, apiKey)
                .header(HEADER_VERSION, apiVersion)
                .bodyValue(buildRequestBody(request))
                .retrieve()
                .onStatus(status -> !status.is2xxSuccessful(),
                        resp -> Mono.error(new RuntimeException(
                                "Anthropic API returned HTTP " + resp.statusCode().value())))
                .bodyToFlux(SSE_TYPE)
                .handle(AnthropicAlternateEndingsGenerator::extractTextDelta);

        return assembleProposals(textDeltas)
                .doOnComplete(() -> log.debug("Anthropic alternate endings stream completed"))
                .doOnError(e -> log.debug("Anthropic alternate endings stream ended with error: {}", e.getMessage()));
    }

    private static void extractTextDelta(ServerSentEvent<String> event, SynchronousSink<String> sink) {
        String eventName = event.event();

        if ("error".equals(eventName)) {
            sink.error(new RuntimeException("Anthropic SSE error event received"));
            return;
        }

        if ("message_delta".equals(eventName)) {
            String data = event.data();
            if (data != null) {
                try {
                    JsonNode root = JSON_MAPPER.readTree(data);
                    if ("max_tokens".equals(root.path("delta").path("stop_reason").asText(""))) {
                        sink.error(new RuntimeException(
                                "Anthropic output truncated: max_tokens stop reason"));
                    }
                } catch (Exception e) {
                    log.debug("Could not parse message_delta data");
                }
            }
            return;
        }

        if (!"content_block_delta".equals(eventName)) {
            return; // ping, message_start, content_block_start/stop, message_stop — skip
        }

        String data = event.data();
        if (data == null) return;
        try {
            JsonNode root = JSON_MAPPER.readTree(data);
            JsonNode delta = root.path("delta");
            if ("text_delta".equals(delta.path("type").asText())) {
                String text = delta.path("text").asText();
                if (!text.isEmpty()) {
                    sink.next(text);
                }
            }
        } catch (Exception e) {
            sink.error(new RuntimeException("Failed to parse Anthropic content_block_delta data"));
        }
    }

    /**
     * Bridges the token delta {@link Flux} into a proposal {@link Flux} by accumulating
     * tokens into a line buffer and emitting a complete {@link AlternateEnding} each time a
     * newline is detected. The remaining buffer is flushed as a final proposal on stream
     * completion. Cancellation of the outer Flux propagates to the inner subscription.
     */
    private static Flux<AlternateEnding> assembleProposals(Flux<String> textDeltas) {
        return Flux.create(sink -> {
            StringBuilder buf = new StringBuilder();
            Disposable sub = textDeltas.subscribe(
                    delta -> emitCompleteLines(buf, delta, sink),
                    sink::error,
                    () -> {
                        flushRemaining(buf, sink);
                        sink.complete();
                    });
            sink.onCancel(sub::dispose);
            sink.onDispose(sub::dispose);
        });
    }

    private static void emitCompleteLines(StringBuilder buf, String delta, FluxSink<AlternateEnding> sink) {
        buf.append(delta);
        int pos;
        while ((pos = buf.indexOf("\n")) >= 0) {
            String line = normalize(buf.substring(0, pos));
            buf.delete(0, pos + 1);
            if (!line.isBlank()) {
                sink.next(new AlternateEnding(line));
            }
        }
    }

    private static void flushRemaining(StringBuilder buf, FluxSink<AlternateEnding> sink) {
        String remaining = normalize(buf.toString());
        if (!remaining.isBlank()) {
            sink.next(new AlternateEnding(remaining));
        }
    }

    /** Strips leading whitespace, optional "1. " / "1) " numbering, and trailing whitespace. */
    static String normalize(String line) {
        return line.strip().replaceFirst("^\\d+[.)\\s]+", "").strip();
    }

    private Map<String, Object> buildRequestBody(AlternateEndingsRequest request) {
        return Map.of(
                "model", model,
                "max_tokens", maxOutputTokens,
                "stream", true,
                "messages", List.of(Map.of(
                        "role", "user",
                        "content", buildUserContent(request))));
    }

    private static String buildUserContent(AlternateEndingsRequest request) {
        return "Zaproponuj 3 alternatywne puenty do żartu. "
                + "Napisz tylko trzy puenty, każdą w osobnej linii, bez numerowania i bez dodatkowego tekstu.\n\n"
                + "Wstęp: " + request.intro() + "\n"
                + "Puenta oryginalna: " + request.originalEnding();
    }
}
