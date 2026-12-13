package pl.bankzartow.arena;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import pl.bankzartow.TestcontainersConfiguration;

/**
 * Integration tests for JokeCandidate persistence (task T-037).
 * Verifies save/read behaviour, deduplication via the partial unique index on
 * (owner_user_id, content_hash), and that all three indexes from V6 exist.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "app.post.anthropic.enabled=false")
class JokeCandidateIT {

    private static final Instant NOW = Instant.parse("2026-12-13T12:00:00Z");
    private static final String OWNER = "test@example.com";

    @Autowired
    private JokeCandidateRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void clearData() {
        repository.deleteAll();
    }

    @Test
    void savesAndReadsAiGeneratedCandidate() {
        JokeCandidate candidate = new JokeCandidate(
                OWNER, null, "group-1",
                "Dlaczego programiści nie lubią przyrody?", "Bo jest za dużo bugów.",
                "pl", CandidateOrigin.AI_GENERATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                "gen-001", "claude-haiku-5-5", "v1",
                "abc123hash", NOW);

        repository.saveAndFlush(candidate);

        List<JokeCandidate> found = repository.findByOwnerUserId(OWNER);
        assertThat(found).hasSize(1);
        JokeCandidate loaded = found.get(0);
        assertThat(loaded.getId()).isNotNull();
        assertThat(loaded.getOwnerUserId()).isEqualTo(OWNER);
        assertThat(loaded.getOrigin()).isEqualTo(CandidateOrigin.AI_GENERATED);
        assertThat(loaded.getStatus()).isEqualTo(CandidateStatus.GENERATED);
        assertThat(loaded.getVisibility()).isEqualTo(CandidateVisibility.PRIVATE);
        assertThat(loaded.getSetup()).isEqualTo("Dlaczego programiści nie lubią przyrody?");
        assertThat(loaded.getPunchline()).isEqualTo("Bo jest za dużo bugów.");
        assertThat(loaded.getLanguage()).isEqualTo("pl");
        assertThat(loaded.getGenerationId()).isEqualTo("gen-001");
        assertThat(loaded.getModel()).isEqualTo("claude-haiku-5-5");
        assertThat(loaded.getPromptVersion()).isEqualTo("v1");
        assertThat(loaded.getContentHash()).isEqualTo("abc123hash");
        assertThat(loaded.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    void savesAndReadsUserCreatedCandidate() {
        JokeCandidate candidate = new JokeCandidate(
                OWNER, null, "group-2",
                "Co mówi zero do ósemki?", "Fajny pasek.",
                "pl", CandidateOrigin.USER_CREATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null,
                null, NOW);

        repository.saveAndFlush(candidate);

        List<JokeCandidate> found = repository.findByOwnerUserId(OWNER);
        assertThat(found).hasSize(1);
        JokeCandidate loaded = found.get(0);
        assertThat(loaded.getOrigin()).isEqualTo(CandidateOrigin.USER_CREATED);
        assertThat(loaded.getGenerationId()).isNull();
        assertThat(loaded.getModel()).isNull();
        assertThat(loaded.getContentHash()).isNull();
        assertThat(loaded.getSourceJokeId()).isNull();
    }

    @Test
    void duplicateContentHashForSameOwnerThrowsDataIntegrityViolation() {
        String hash = "deadbeef1234";
        JokeCandidate first = new JokeCandidate(
                OWNER, null, "group-3",
                "Setup A", "Punchline A",
                "pl", CandidateOrigin.AI_GENERATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, hash, NOW);
        JokeCandidate second = new JokeCandidate(
                OWNER, null, "group-3",
                "Setup B", "Punchline B",
                "pl", CandidateOrigin.AI_GENERATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, hash, NOW);

        repository.saveAndFlush(first);

        assertThatThrownBy(() -> repository.saveAndFlush(second))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void nullContentHashDoesNotTriggerUniquenessConstraint() {
        JokeCandidate first = new JokeCandidate(
                OWNER, null, "group-4",
                "Setup X", "Punchline X",
                "pl", CandidateOrigin.AI_GENERATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, null, NOW);
        JokeCandidate second = new JokeCandidate(
                OWNER, null, "group-4",
                "Setup Y", "Punchline Y",
                "pl", CandidateOrigin.AI_GENERATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, null, NOW);

        repository.saveAndFlush(first);
        repository.saveAndFlush(second);

        assertThat(repository.findByOwnerUserId(OWNER)).hasSize(2);
    }

    @Test
    void expectedIndexesExistOnJokeCandidateTable() {
        List<String> indexes = jdbc.queryForList(
                "select indexname from pg_indexes where tablename = 'joke_candidate'",
                String.class);

        assertThat(indexes)
                .contains(
                        "idx_joke_candidate_owner_vis_lang",
                        "idx_joke_candidate_setup_group_lang",
                        "idx_joke_candidate_owner_content_hash");
    }
}
