package pl.bankzartow.joke;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.arena.CandidateOrigin;
import pl.bankzartow.arena.CandidateStatus;
import pl.bankzartow.arena.CandidateVisibility;
import pl.bankzartow.arena.JokeCandidate;
import pl.bankzartow.arena.JokeCandidateRepository;
import pl.bankzartow.common.JokeDeletedEvent;

/**
 * Integration tests for T-127: joke deletion cleans up all related data
 * and rolls back atomically on listener failure.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, JokeDeletionIT.FailConfig.class})
@TestPropertySource(properties = {"app.post.anthropic.enabled=false",
        "app.arena.retention-cron=-"})
class JokeDeletionIT {

    @TestConfiguration
    static class FailConfig {
        @Bean
        ControlledFailingListener controlledFailingListener() {
            return new ControlledFailingListener();
        }
    }

    static class ControlledFailingListener {
        volatile boolean failNext = false;

        @EventListener
        void onJokeDeleted(JokeDeletedEvent event) {
            if (failNext) {
                failNext = false;
                throw new IllegalStateException("Simulated cleanup failure for rollback test");
            }
        }
    }

    private static final String OWNER = "deletion-test@example.com";

    @Autowired
    private JokeRepository jokeRepository;
    @Autowired
    private JokeService jokeService;
    @Autowired
    private JokeCandidateRepository candidateRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ControlledFailingListener failingListener;

    @BeforeEach
    void clean() {
        jdbc.update("delete from generation_candidate where generation_id in "
                + "(select generation_id from generation_job where owner_user_id = ?)", OWNER);
        jdbc.update("delete from generation_job where owner_user_id = ?", OWNER);
        jdbc.update("delete from joke_candidate where owner_user_id = ?", OWNER);
        jokeRepository.deleteAll();
    }

    @AfterEach
    void resetFlag() {
        failingListener.failNext = false;
    }

    // -------------------------------------------------------------------------

    @Test
    void deletingJokeRemovesUniqueMarkerFromAllTables() {
        String marker = UUID.randomUUID().toString();

        Joke joke = jokeRepository.save(new Joke(marker + "-joke", Instant.now()));
        long jokeId = joke.getId();

        jdbc.update("insert into punchline (joke_id, content, selected, created_at, version) "
                + "values (?, ?, false, now(), 0)", jokeId, marker + "-punchline");

        jdbc.update("insert into joke_version (joke_id, content, punchline_start, reason, created_at) "
                + "values (?, ?, null, 'test', now())", jokeId, marker + "-version");

        // Arena candidate without comparison history (category: delete)
        JokeCandidate candidate = candidateRepository.saveAndFlush(new JokeCandidate(
                OWNER, jokeId, marker + "-group",
                marker + "-setup", marker + "-punchline",
                "pl", CandidateOrigin.AI_GENERATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                "del-test-gen-1", "model", null, null, Instant.now()));

        String genId = UUID.randomUUID().toString();
        jdbc.update("insert into generation_job (generation_id, joke_id, owner_user_id, "
                + "input_version_hash, status, started_at) values (?, ?, ?, 'hash', 'COMPLETED', now())",
                genId, jokeId, OWNER);
        jdbc.update("insert into generation_candidate (generation_id, punchline, technique, "
                + "provider, model, prompt_version, created_at) values (?, ?, 'T', 'P', 'M', 'V', now())",
                genId, marker + "-gen-punchline");

        jokeService.delete(jokeId, joke.getVersion());

        assertThat(countLike("joke", "content", marker))
                .as("joke row must be gone").isZero();
        assertThat(countLike("punchline", "content", marker))
                .as("punchline must be gone via CASCADE").isZero();
        assertThat(countLike("joke_version", "content", marker))
                .as("joke_version must be gone via CASCADE").isZero();
        assertThat(countLike("joke_candidate", "setup", marker)
                + countLike("joke_candidate", "punchline", marker))
                .as("joke_candidate with marker text must be deleted or anonymised").isZero();
        assertThat(countLike("generation_candidate", "punchline", marker))
                .as("generation_candidate must be deleted").isZero();
        assertThat(jdbc.queryForObject(
                "select count(*) from generation_job where generation_id = ?", Integer.class, genId))
                .as("generation_job must be deleted").isZero();
    }

    @Test
    void deletingJokeAnonymisesCandidatesWithComparisonHistoryAndSetupGroupIsRedacted() {
        String marker = UUID.randomUUID().toString();

        Joke joke = jokeRepository.save(new Joke(marker + "-joke", Instant.now()));
        long jokeId = joke.getId();

        JokeCandidate candidateA = candidateRepository.saveAndFlush(new JokeCandidate(
                OWNER, jokeId, marker + "-group",
                marker + "-setup-a", marker + "-punchline-a",
                "pl", CandidateOrigin.AI_GENERATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                "del-test-gen-2", "model", null, null, Instant.now()));

        JokeCandidate candidateB = candidateRepository.saveAndFlush(new JokeCandidate(
                OWNER, jokeId, marker + "-group",
                marker + "-setup-b", marker + "-punchline-b",
                "pl", CandidateOrigin.AI_GENERATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                "del-test-gen-2", "model", null, null, Instant.now()));

        // Create a comparison referencing only candidateA (both sides use candidateA);
        // candidateB intentionally has no comparison history so it qualifies for deletion.
        UUID duelId = UUID.randomUUID();
        jdbc.update("insert into joke_comparison (duel_id, owner_user_id, candidate_a_id, "
                + "candidate_b_id, arena_mode, ranking_scope, language, result, created_at, "
                + "rating_algorithm_version, setup_group_id) "
                + "values (?, ?, ?, ?, 'ARENA_JOKES', 'pl-jokes-v1', 'pl', 'A_WINS', now(), 'v1', ?)",
                duelId, OWNER, candidateA.getId(), candidateA.getId(), candidateA.getSetupGroupId());

        jokeService.delete(jokeId, joke.getVersion());

        // candidateA has comparison → anonymised (row stays as tombstone)
        JokeCandidate archivedA = candidateRepository.findById(candidateA.getId()).orElseThrow();
        assertThat(archivedA.getSetup())
                .as("setup must be replaced with placeholder").isEqualTo("[usunięto po okresie retencji]");
        assertThat(archivedA.getPunchline())
                .as("punchline must be replaced with placeholder").isEqualTo("[usunięto po okresie retencji]");
        assertThat(archivedA.getStatus()).isEqualTo(CandidateStatus.ARCHIVED);
        assertThat(archivedA.getContentHash()).isNull();
        assertThat(archivedA.getSetupGroupId()).isEqualTo("[archived]");

        // candidateB has no comparison → deleted
        assertThat(candidateRepository.findById(candidateB.getId()))
                .as("candidate without comparison history must be deleted").isEmpty();

        // joke_comparison.setup_group_id for candidateA must be nulled
        Integer compWithGroup = jdbc.queryForObject(
                "select count(*) from joke_comparison where candidate_a_id = ? and setup_group_id is not null",
                Integer.class, candidateA.getId());
        assertThat(compWithGroup).as("setup_group_id in comparison must be redacted to null").isZero();

        // No marker text anywhere
        assertThat(countLike("joke_candidate", "setup", marker)
                + countLike("joke_candidate", "punchline", marker))
                .as("marker must not appear in joke_candidate after deletion").isZero();
    }

    @Test
    void cleanupErrorRollsBackEntireJokeDeletion() {
        Joke joke = jokeRepository.save(new Joke("Żart do cofnięcia " + UUID.randomUUID(), Instant.now()));
        long jokeId = joke.getId();

        JokeCandidate candidate = candidateRepository.saveAndFlush(new JokeCandidate(
                OWNER, jokeId, "group-rollback",
                "Setup rollback", "Punchline rollback",
                "pl", CandidateOrigin.AI_GENERATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, null, Instant.now()));

        failingListener.failNext = true;

        assertThatThrownBy(() -> jokeService.delete(jokeId, joke.getVersion()))
                .isInstanceOf(Exception.class)
                .hasMessageContaining("Simulated cleanup failure");

        assertThat(jokeRepository.findById(jokeId))
                .as("joke must still exist after rollback").isPresent();
        assertThat(candidateRepository.findById(candidate.getId()))
                .as("candidate must still exist after rollback").isPresent();
    }

    // -------------------------------------------------------------------------

    private int countLike(String table, String column, String marker) {
        Integer count = jdbc.queryForObject(
                "select count(*) from " + table + " where " + column + " like ?",
                Integer.class, "%" + marker + "%");
        return count == null ? 0 : count;
    }
}
