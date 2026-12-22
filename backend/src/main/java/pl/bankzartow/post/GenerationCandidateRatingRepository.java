package pl.bankzartow.post;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class GenerationCandidateRatingRepository {

    private final JdbcTemplate jdbc;

    GenerationCandidateRatingRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void upsert(long candidateId, String ownerUserId, int score) {
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO generation_candidate_rating
                    (candidate_id, owner_user_id, user_score, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (candidate_id, owner_user_id) DO UPDATE
                SET user_score = EXCLUDED.user_score,
                    updated_at = EXCLUDED.updated_at
                """,
                candidateId, ownerUserId, score,
                Timestamp.from(now), Timestamp.from(now));
    }

    Map<Long, Integer> findUserScoresByCandidateIds(List<Long> candidateIds, String ownerUserId) {
        if (candidateIds.isEmpty()) return Map.of();
        String placeholders = candidateIds.stream()
                .map(id -> "?")
                .collect(Collectors.joining(", "));
        String sql = "SELECT candidate_id, user_score FROM generation_candidate_rating "
                + "WHERE candidate_id IN (" + placeholders + ") AND owner_user_id = ?";
        Object[] args = new Object[candidateIds.size() + 1];
        for (int i = 0; i < candidateIds.size(); i++) {
            args[i] = candidateIds.get(i);
        }
        args[candidateIds.size()] = ownerUserId;
        return jdbc.query(sql, args,
                        (rs, rowNum) -> Map.entry(rs.getLong("candidate_id"), rs.getInt("user_score")))
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }
}
