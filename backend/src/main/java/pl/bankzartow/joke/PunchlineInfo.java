package pl.bankzartow.joke;

import java.time.Instant;

/** A single alternate punchline as returned in {@link JokeDetail}. */
public record PunchlineInfo(Long id, String content, boolean selected, Instant createdAt, Long version, String origin) {

    static PunchlineInfo from(Punchline punchline) {
        return new PunchlineInfo(
                punchline.getId(),
                punchline.getContent(),
                punchline.isSelected(),
                punchline.getCreatedAt(),
                punchline.getVersion(),
                punchline.getOrigin());
    }
}
