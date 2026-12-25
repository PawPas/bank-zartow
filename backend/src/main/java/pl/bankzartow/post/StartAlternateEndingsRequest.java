package pl.bankzartow.post;

/**
 * Optional body for {@code POST /{id}/alternate-endings/start}.
 * When {@code version} is present the endpoint verifies it against the current
 * joke version and returns 409 on mismatch — no generation job is created.
 * When {@code version} is absent (null, or body omitted entirely) the endpoint
 * behaves exactly as before this field existed (backward-compatible).
 */
public record StartAlternateEndingsRequest(Long version) {
}
