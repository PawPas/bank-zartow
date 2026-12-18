package pl.bankzartow.post;

import reactor.core.publisher.Mono;

/**
 * Port abstracting access to an LLM provider.
 * Roles and JokeOrchestrator depend on this interface, not on the concrete adapter.
 */
interface LlmPort {

    /**
     * Makes a single (non-streaming) LLM call and returns the text content of the response.
     * On any failure the returned Mono terminates with {@link LlmCallException}.
     */
    Mono<String> call(String role, String promptVersion,
                      String systemPrompt, String userMessage,
                      int maxTokens, ThinkingConfig thinking);

    /** Model identifier passed to the provider (e.g. "claude-haiku-5-5"). */
    String modelName();

    /** Provider name used in telemetry (e.g. "anthropic"). */
    String provider();

    /**
     * Shared Jackson mapper for parsing a role's own JSON response text. Not part of the
     * call contract itself (the provider response envelope is parsed by the adapter before
     * {@link #call} returns plain text) - this is a provider-neutral utility every role
     * needs to parse its OWN JSON payload out of that text.
     */
    tools.jackson.databind.json.JsonMapper JSON_MAPPER =
            tools.jackson.databind.json.JsonMapper.builder().build();

    /**
     * Extracts a JSON object/array from free-form model text (handles ```json fences and
     * incidental prose around the payload). Provider-neutral - any role, on any adapter,
     * needs this to recover its own JSON from the plain text {@link #call} returns.
     */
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

    record ThinkingConfig(boolean enabled, String effort) {
        static ThinkingConfig disabled() {
            return new ThinkingConfig(false, null);
        }
        static ThinkingConfig highEffort() {
            return new ThinkingConfig(true, "high");
        }
    }

    class LlmCallException extends RuntimeException {
        LlmCallException(String message) {
            super(message);
        }
    }

    class LlmHttpStatusError extends LlmCallException {
        LlmHttpStatusError(int statusCode) {
            super("LLM API returned HTTP " + statusCode);
        }
    }
}
