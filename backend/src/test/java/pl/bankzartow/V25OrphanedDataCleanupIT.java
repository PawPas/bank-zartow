package pl.bankzartow;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

/**
 * Verifies the SQL logic of V25 migration:
 * arena candidates and generation data for jokes that no longer exist in the joke table
 * are cleaned up correctly, while data for existing jokes is left untouched.
 *
 * <p>V25 runs at startup on a clean test database (no orphaned rows). This test inserts
 * orphaned and active data AFTER migration, then reruns the V25 SQL statements directly
 * via JdbcTemplate — equivalent to testing the idempotent SQL on representative data.
 *
 * <p>Orphaned = source_joke_id / joke_id = -1 (guaranteed never to be a sequence ID).
 * Active = source_joke_id / joke_id = a real joke inserted in this test.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {"app.post.anthropic.enabled=false",
        "app.arena.retention-cron=-"})
class V25OrphanedDataCleanupIT {

    private static final String OWNER = "v25-test@example.com";
    private static final long ORPHANED_JOKE_ID = -1L;

    @Autowired
    private JdbcTemplate jdbc;

    // Tracks IDs of rows inserted in each test for cleanup.
    private long activeCandidateId;
    private long orphanedCandidateNoCompId;
    private long orphanedCandidateWithCompId;
    private UUID orphanedComparisonId;
    private String orphanedJobId;
    private String activeJobId;
    private Long activeJokeId;

    @AfterEach
    void cleanup() {
        jdbc.update("delete from joke_comparison where owner_user_id = ?", OWNER);
        jdbc.update("delete from joke_candidate where owner_user_id = ?", OWNER);
        jdbc.update("delete from generation_candidate where generation_id in "
                + "(select generation_id from generation_job where owner_user_id = ?)", OWNER);
        jdbc.update("delete from generation_job where owner_user_id = ?", OWNER);
        if (activeJokeId != null) {
            jdbc.update("delete from joke where id = ?", activeJokeId);
        }
    }

    // -------------------------------------------------------------------------

    @Test
    void v25DeletesOrphanedCandidateWithoutComparisonHistory() {
        orphanedCandidateNoCompId = insertCandidate(ORPHANED_JOKE_ID, "orphan-no-comp-setup",
                "orphan-no-comp-punchline", null);

        runV25ArenaCleanup();

        assertThat(candidateExists(orphanedCandidateNoCompId))
                .as("orphaned candidate without comparison history must be deleted by V25").isFalse();
    }

    @Test
    void v25AnonymisesOrphanedCandidateWithComparisonHistoryAndRedactsSetupGroup() {
        orphanedCandidateWithCompId = insertCandidate(ORPHANED_JOKE_ID, "orphan-with-comp-setup",
                "orphan-with-comp-punchline", "group-v25-test");
        orphanedComparisonId = UUID.randomUUID();
        jdbc.update(
                "insert into joke_comparison (duel_id, owner_user_id, candidate_a_id, candidate_b_id, "
                        + "arena_mode, ranking_scope, language, result, created_at, "
                        + "rating_algorithm_version, setup_group_id) "
                        + "values (?, ?, ?, ?, 'ARENA_JOKES', 'pl-jokes-v1', 'pl', 'A_WINS', now(), 'v1', ?)",
                orphanedComparisonId, OWNER, orphanedCandidateWithCompId, orphanedCandidateWithCompId,
                "group-v25-test");

        runV25ArenaCleanup();

        // Candidate must survive as a tombstone (ARCHIVED)
        assertThat(candidateExists(orphanedCandidateWithCompId))
                .as("orphaned candidate with comparison history must remain as tombstone").isTrue();
        assertThat(jdbc.queryForObject(
                "select setup from joke_candidate where id = ?", String.class,
                orphanedCandidateWithCompId))
                .as("setup must be replaced with anonymisation placeholder")
                .isEqualTo("[usunięto po okresie retencji]");
        assertThat(jdbc.queryForObject(
                "select punchline from joke_candidate where id = ?", String.class,
                orphanedCandidateWithCompId))
                .as("punchline must be replaced with anonymisation placeholder")
                .isEqualTo("[usunięto po okresie retencji]");
        assertThat(jdbc.queryForObject(
                "select status from joke_candidate where id = ?", String.class,
                orphanedCandidateWithCompId))
                .as("status must become ARCHIVED")
                .isEqualTo("ARCHIVED");
        assertThat(jdbc.queryForObject(
                "select content_hash from joke_candidate where id = ?", String.class,
                orphanedCandidateWithCompId))
                .as("content_hash must be nulled").isNull();
        assertThat(jdbc.queryForObject(
                "select setup_group_id from joke_candidate where id = ?", String.class,
                orphanedCandidateWithCompId))
                .as("setup_group_id must become [archived]")
                .isEqualTo("[archived]");

        // comparison.setup_group_id must be redacted
        assertThat(jdbc.queryForObject(
                "select setup_group_id from joke_comparison where duel_id = ?", String.class,
                orphanedComparisonId))
                .as("joke_comparison.setup_group_id must be nulled").isNull();
    }

    @Test
    void v25DeletesOrphanedGenerationData() {
        orphanedJobId = UUID.randomUUID().toString();
        jdbc.update(
                "insert into generation_job (generation_id, joke_id, owner_user_id, "
                        + "input_version_hash, status, started_at) values (?, ?, ?, 'hash', 'COMPLETED', ?)",
                orphanedJobId, ORPHANED_JOKE_ID, OWNER, Timestamp.from(Instant.now()));
        jdbc.update(
                "insert into generation_candidate (generation_id, punchline, technique, "
                        + "provider, model, prompt_version, created_at) values (?, ?, 'T', 'P', 'M', 'V', now())",
                orphanedJobId, "orphan-gen-punchline");

        runV25GenerationCleanup();

        assertThat(jdbc.queryForObject(
                "select count(*) from generation_job where generation_id = ?", Integer.class,
                orphanedJobId))
                .as("orphaned generation_job must be deleted").isZero();
        assertThat(jdbc.queryForObject(
                "select count(*) from generation_candidate where generation_id = ?", Integer.class,
                orphanedJobId))
                .as("orphaned generation_candidate must be deleted").isZero();
    }

    @Test
    void v25DoesNotTouchDataForExistingJokes() {
        activeJokeId = insertActiveJoke();
        activeCandidateId = insertCandidate(activeJokeId, "active-setup", "active-punchline",
                "group-active-v25");
        activeJobId = UUID.randomUUID().toString();
        jdbc.update(
                "insert into generation_job (generation_id, joke_id, owner_user_id, "
                        + "input_version_hash, status, started_at) values (?, ?, ?, 'hash', 'COMPLETED', ?)",
                activeJobId, activeJokeId, OWNER, Timestamp.from(Instant.now()));
        jdbc.update(
                "insert into generation_candidate (generation_id, punchline, technique, "
                        + "provider, model, prompt_version, created_at) values (?, ?, 'T', 'P', 'M', 'V', now())",
                activeJobId, "active-gen-punchline");

        runV25ArenaCleanup();
        runV25GenerationCleanup();

        assertThat(candidateExists(activeCandidateId))
                .as("candidate for existing joke must not be touched").isTrue();
        assertThat(jdbc.queryForObject(
                "select setup from joke_candidate where id = ?", String.class, activeCandidateId))
                .as("active candidate setup must remain unchanged")
                .isEqualTo("active-setup");
        assertThat(jdbc.queryForObject(
                "select count(*) from generation_job where generation_id = ?", Integer.class,
                activeJobId))
                .as("generation_job for existing joke must not be touched").isOne();
        assertThat(jdbc.queryForObject(
                "select count(*) from generation_candidate where generation_id = ?", Integer.class,
                activeJobId))
                .as("generation_candidate for existing joke must not be touched").isOne();
    }

    // -------------------------------------------------------------------------

    private void runV25ArenaCleanup() {
        // Statement 1: delete orphaned candidates without comparison history
        jdbc.update("""
                delete from joke_candidate
                where source_joke_id is not null
                  and source_joke_id not in (select id from joke)
                  and not exists (
                        select 1 from joke_comparison
                        where candidate_a_id = joke_candidate.id or candidate_b_id = joke_candidate.id
                  )
                """);

        // Statement 2: anonymize orphaned candidates with comparison history + redact comparison
        jdbc.execute("""
                with anonymized as (
                    update joke_candidate
                    set setup         = '[usunięto po okresie retencji]',
                        punchline     = '[usunięto po okresie retencji]',
                        content_hash  = null,
                        setup_group_id = '[archived]',
                        status        = 'ARCHIVED'
                    where source_joke_id is not null
                      and source_joke_id not in (select id from joke)
                      and exists (
                            select 1 from joke_comparison
                            where candidate_a_id = joke_candidate.id or candidate_b_id = joke_candidate.id
                      )
                    returning id
                )
                update joke_comparison
                set setup_group_id = null
                where candidate_a_id in (select id from anonymized)
                """);
    }

    private void runV25GenerationCleanup() {
        // Statement 3: delete orphaned generation_candidate rows
        jdbc.update("""
                delete from generation_candidate
                where generation_id in (
                    select generation_id from generation_job
                    where joke_id not in (select id from joke)
                )
                """);

        // Statement 4: delete orphaned generation_job rows
        jdbc.update("""
                delete from generation_job
                where joke_id not in (select id from joke)
                """);
    }

    private long insertCandidate(long sourceJokeId, String setup, String punchline,
                                  String setupGroupId) {
        String group = setupGroupId != null ? setupGroupId : "group-v25-" + UUID.randomUUID();
        jdbc.update(
                "insert into joke_candidate (owner_user_id, source_joke_id, setup_group_id, "
                        + "setup, punchline, language, origin, visibility, status, created_at) "
                        + "values (?, ?, ?, ?, ?, 'pl', 'AI_GENERATED', 'PRIVATE', 'GENERATED', now())",
                OWNER, sourceJokeId, group, setup, punchline);
        return jdbc.queryForObject(
                "select id from joke_candidate where owner_user_id = ? and setup = ?",
                Long.class, OWNER, setup);
    }

    private long insertActiveJoke() {
        jdbc.update("insert into joke (content, created_at, updated_at, version) values (?, now(), now(), 0)",
                "V25 active joke " + UUID.randomUUID());
        return jdbc.queryForObject(
                "select max(id) from joke where content like 'V25 active joke%'", Long.class);
    }

    private boolean candidateExists(long id) {
        Integer count = jdbc.queryForObject(
                "select count(*) from joke_candidate where id = ?", Integer.class, id);
        return count != null && count > 0;
    }
}
