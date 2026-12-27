package pl.bankzartow.joke;

import java.time.Instant;

/** One entry in the paginated version history list for a joke. */
record JokeVersionSummary(long id, Instant createdAt, String reason, String content, Integer punchlineStart) {

    static JokeVersionSummary from(JokeVersion v) {
        return new JokeVersionSummary(v.getId(), v.getCreatedAt(), v.getReason(), v.getContent(), v.getPunchlineStart());
    }
}
