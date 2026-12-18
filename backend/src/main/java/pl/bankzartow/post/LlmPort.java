package pl.bankzartow.post;

import reactor.core.publisher.Mono;

/**
 * Port abstracting access to an LLM provider.
 * Roles and JokeOrchestrator depend on this interface, not on the concrete adapter.
 */
interface LlmPort {

    /**
     * Makes a single (non-streaming) LLM call and returns the text content of the response.
     * On any failure the returned Mono terminates with {@link LlmClient.LlmCallException}.
     */
    Mono<String> call(String role, String promptVersion,
                      String systemPrompt, String userMessage,
                      int maxTokens, LlmClient.ThinkingConfig thinking);

    /** Model identifier passed to the provider (e.g. "claude-haiku-5-5"). */
    String modelName();

    /** Provider name used in telemetry (e.g. "anthropic"). */
    String provider();
}
