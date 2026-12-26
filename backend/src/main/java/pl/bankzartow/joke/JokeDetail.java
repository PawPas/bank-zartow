package pl.bankzartow.joke;

import java.time.Instant;
import java.util.List;

/**
 * Details of a single joke for {@code GET /api/jokes/{id}}, {@code PUT /api/jokes/{id}},
 * punchline mutation endpoints, and split endpoints. Includes the full list of alternate
 * punchlines with their selected flags (task T-018) and the optional split boundary
 * in Unicode code points (task T-027, D-27-3).
 */
public record JokeDetail(
        Long id,
        String content,
        Instant createdAt,
        Instant updatedAt,
        Long version,
        Integer punchlineStart,
        String status,
        List<PunchlineInfo> punchlines) {

    static JokeDetail from(Joke joke, List<Punchline> punchlines) {
        return new JokeDetail(
                joke.getId(),
                joke.getContent(),
                joke.getCreatedAt(),
                joke.getUpdatedAt(),
                joke.getVersion(),
                joke.getPunchlineStart(),
                joke.getStatus(),
                punchlines.stream().map(PunchlineInfo::from).toList());
    }
}
