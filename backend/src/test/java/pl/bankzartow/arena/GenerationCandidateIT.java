package pl.bankzartow.arena;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.post.GenerationCandidate;
import pl.bankzartow.post.GenerationCandidateService;

/**
 * IT for T-071: GenerationCandidateService save, markRejected and retention.
 */
@SpringBootTest(webEnvironment = WebEnvironment.NONE)
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {"app.post.anthropic.enabled=false", "app.arena.retention-cron=-"})
class GenerationCandidateIT {

    @Autowired
    private GenerationCandidateService service;

    @Autowired
    private RetentionService retentionService;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void clearData() {
        jdbc.update("delete from generation_candidate");
    }

    @Test
    void savePersistsAllFieldsWithNullRejection() {
        GenerationCandidate saved = service.save(
                "gen-001", "punchline text", "subversion", "anthropic", "claude-haiku-5", "v1");

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getGenerationId()).isEqualTo("gen-001");
        assertThat(saved.getPunchline()).isEqualTo("punchline text");
        assertThat(saved.getTechnique()).isEqualTo("subversion");
        assertThat(saved.getProvider()).isEqualTo("anthropic");
        assertThat(saved.getModel()).isEqualTo("claude-haiku-5");
        assertThat(saved.getPromptVersion()).isEqualTo("v1");
        assertThat(saved.getRejectionStage()).isNull();
        assertThat(saved.getRejectionReason()).isNull();
        assertThat(saved.getCreatedAt()).isNotNull();

        Integer count = jdbc.queryForObject(
                "select count(*) from generation_candidate where id = ?", Integer.class, saved.getId());
        assertThat(count).isEqualTo(1);
    }

    @Test
    void markRejectedSetsStageAndReasonOnExistingRow() {
        GenerationCandidate saved = service.save(
                "gen-002", "another punchline", "irony", "anthropic", "claude-haiku-5", "v1");

        GenerationCandidate rejected = service.markRejected(saved.getId(), "critic", "not funny");

        assertThat(rejected.getRejectionStage()).isEqualTo("critic");
        assertThat(rejected.getRejectionReason()).isEqualTo("not funny");

        String stage = jdbc.queryForObject(
                "select rejection_stage from generation_candidate where id = ?", String.class, saved.getId());
        assertThat(stage).isEqualTo("critic");
    }

    @Test
    void retentionDeletesOldRowsAndKeepsRecent() {
        GenerationCandidate old = service.save(
                "gen-old", "old punchline", "irony", "anthropic", "model", "v1");
        jdbc.update("update generation_candidate set created_at = ? where id = ?",
                java.sql.Timestamp.from(Instant.now().minus(10, ChronoUnit.DAYS)), old.getId());

        GenerationCandidate recent = service.save(
                "gen-new", "new punchline", "subversion", "anthropic", "model", "v1");

        retentionService.applyRetention();

        Integer oldCount = jdbc.queryForObject(
                "select count(*) from generation_candidate where id = ?", Integer.class, old.getId());
        Integer newCount = jdbc.queryForObject(
                "select count(*) from generation_candidate where id = ?", Integer.class, recent.getId());

        assertThat(oldCount).as("row older than retention period must be deleted").isEqualTo(0);
        assertThat(newCount).as("recent row must not be deleted").isEqualTo(1);
    }

    @Test
    void retentionLeavesNoContentAfterDeletingAllOldRows() {
        for (int i = 0; i < 3; i++) {
            GenerationCandidate c = service.save(
                    "gen-batch-" + i, "punchline-" + i, "technique", "anthropic", "model", "v1");
            jdbc.update("update generation_candidate set created_at = ? where id = ?",
                    java.sql.Timestamp.from(Instant.now().minus(10, ChronoUnit.DAYS)), c.getId());
        }

        retentionService.applyRetention();

        Integer count = jdbc.queryForObject("select count(*) from generation_candidate", Integer.class);
        assertThat(count).as("no generation_candidate rows should remain after full retention run").isEqualTo(0);
    }
}
