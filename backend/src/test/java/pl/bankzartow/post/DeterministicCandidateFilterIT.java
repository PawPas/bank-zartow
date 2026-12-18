package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import pl.bankzartow.TestcontainersConfiguration;

/**
 * IT for T-074: rejection reasons are persisted in generation_candidate.
 */
@SpringBootTest(webEnvironment = WebEnvironment.NONE)
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {"app.post.anthropic.enabled=false", "app.arena.retention-cron=-"})
class DeterministicCandidateFilterIT {

    @Autowired
    private DeterministicCandidateFilter filter;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void clearData() {
        jdbc.update("delete from generation_candidate");
    }

    @Test
    void acceptedCandidatePersistsWithNullRejectionFields() {
        FilterResult result = filter.filter(
                List.of(input("oryginalna puenta")), List.of());

        assertThat(result.hasAccepted()).isTrue();
        Long id = result.candidates().get(0).candidate().getId();
        assertThat(rejectionStage(id)).isNull();
        assertThat(rejectionReason(id)).isNull();
    }

    @Test
    void tooLongCandidatePersistsWithRejectionInfo() {
        // default maxLength is 200; use 201 characters
        String tooLong = "a".repeat(201);
        FilterResult result = filter.filter(List.of(input(tooLong)), List.of());

        Long id = result.candidates().get(0).candidate().getId();
        assertThat(rejectionStage(id)).isEqualTo(DeterministicCandidateFilter.STAGE);
        assertThat(rejectionReason(id)).isEqualTo(DeterministicCandidateFilter.TOO_LONG);
    }

    @Test
    void duplicateCandidatePersistsWithRejectionInfo() {
        List<CandidateInput> candidates = List.of(
                input("duplikat"), input("duplikat"));

        FilterResult result = filter.filter(candidates, List.of());

        assertThat(result.candidates().get(0).accepted()).isTrue();
        Long duplicateId = result.candidates().get(1).candidate().getId();
        assertThat(rejectionStage(duplicateId)).isEqualTo(DeterministicCandidateFilter.STAGE);
        assertThat(rejectionReason(duplicateId)).isEqualTo(DeterministicCandidateFilter.DUPLICATE);
    }

    @Test
    void predictableEndingCandidatePersistsWithRejectionInfo() {
        FilterResult result = filter.filter(
                List.of(input("oczywista puenta")), List.of("oczywista puenta"));

        Long id = result.candidates().get(0).candidate().getId();
        assertThat(rejectionStage(id)).isEqualTo(DeterministicCandidateFilter.STAGE);
        assertThat(rejectionReason(id)).isEqualTo(DeterministicCandidateFilter.PREDICTABLE_ENDING);
    }

    @Test
    void emptyPoolAfterFilterSignalsNoAccepted() {
        String tooLong = "a".repeat(201);
        FilterResult result = filter.filter(
                List.of(input(tooLong), input(tooLong)), List.of());

        assertThat(result.candidates()).hasSize(2);
        assertThat(result.hasAccepted()).isFalse();

        Integer count = jdbc.queryForObject("select count(*) from generation_candidate", Integer.class);
        assertThat(count).isEqualTo(2);
    }

    // ---- helpers ----

    private static CandidateInput input(String punchline) {
        return new CandidateInput("gen-it", punchline, "irony", "mock", "model-1", "v1");
    }

    private String rejectionStage(Long id) {
        return jdbc.queryForObject(
                "select rejection_stage from generation_candidate where id = ?", String.class, id);
    }

    private String rejectionReason(Long id) {
        return jdbc.queryForObject(
                "select rejection_reason from generation_candidate where id = ?", String.class, id);
    }
}
