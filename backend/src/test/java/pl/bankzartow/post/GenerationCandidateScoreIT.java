package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import reactor.core.publisher.Mono;

/**
 * Integration tests for T-110: ai_composite_score is persisted for every GenerationCandidate
 * that was evaluated by the Critic, regardless of ACCEPT/REVISE/REJECT decision.
 */
@SpringBootTest(webEnvironment = WebEnvironment.NONE)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class GenerationCandidateScoreIT {

    @Autowired
    private GenerationCandidateService candidateService;

    @Autowired
    private GenerationCandidateRepository candidateRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private final LlmPort mockAnalyzer = mock(LlmPort.class);
    private final LlmPort mockCritic = mock(LlmPort.class);
    private final LlmPort mockDoctor = mock(LlmPort.class);
    private final WritersRoomService mockWritersRoom = mock(WritersRoomService.class);
    private final DeterministicCandidateFilter mockFilter = mock(DeterministicCandidateFilter.class);

    private WidePipelineOrchestrator orchestrator;

    private static final AlternateEndingsRequest REQUEST =
            new AlternateEndingsRequest("Długa droga", "No i co z tego?");

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        AuthTestFixtures.registerMagicLinkProperties(registry);
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
        registry.add("app.post.alternate-endings.mock-count", () -> "2");
        registry.add("app.post.alternate-endings.mock-interval", () -> "0ms");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM generation_candidate");
        orchestrator = new WidePipelineOrchestrator(
                mockAnalyzer, mockWritersRoom, candidateRepository, mockFilter,
                candidateService, mockCritic, mockDoctor,
                false, true, false, 3, 3, new PromptLoader());
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static String reviewJson(String id, int uniformScore, String decision) {
        return "{\"id\":\"" + id + "\","
                + "\"scores\":{\"potencjal_komediowy\":" + uniformScore
                + ",\"zaskoczenie\":" + uniformScore
                + ",\"spojnosc\":" + uniformScore
                + ",\"oryginalnosc\":" + uniformScore
                + ",\"naturalnosc\":" + uniformScore
                + ",\"rytm\":" + uniformScore + "},"
                + "\"composite\":" + uniformScore + ".0,"
                + "\"justification\":\"ok\",\"strongest\":\"s\","
                + "\"weaknesses\":\"w\",\"suggestions\":\"s\","
                + "\"decision\":\"" + decision + "\"}";
    }

    private static String buildAcceptJsonFromPrompt(String userPrompt) {
        StringBuilder sb = new StringBuilder("{\"reviews\":[");
        boolean first = true;
        for (String line : userPrompt.split("\n")) {
            if (line.startsWith("ID: ")) {
                String id = line.substring(4).trim();
                if (!first) sb.append(",");
                sb.append(reviewJson(id, 7, "ACCEPT"));
                first = false;
            }
        }
        return sb.append("]}").toString();
    }

    private void stubWritersRoom(int candidateCount) {
        when(mockWritersRoom.run(any(), any(), any(), any()))
                .thenReturn(Mono.just(new WritersRoomService.WritersRoomResult(1, candidateCount)));
    }

    private void stubFilterAllAccepted() {
        when(mockFilter.filterExisting(any(), any(), any())).thenAnswer(inv -> {
            List<GenerationCandidate> all = inv.getArgument(0);
            return new FilterResult(all.stream()
                    .map(c -> new FilteredCandidate(c, null))
                    .toList());
        });
    }

    // -------------------------------------------------------------------------
    // Tests
    // -------------------------------------------------------------------------

    @Test
    void criticScoresSavedForAllEvaluatedCandidatesRegardlessOfDecision() {
        String genId = UUID.randomUUID().toString();
        GenerationCandidate c1 = candidateService.save(genId, "Puenta A", "ABSURD", "mock", "m", "v1");
        GenerationCandidate c2 = candidateService.save(genId, "Puenta B", "GRA_SLOW", "mock", "m", "v1");
        GenerationCandidate c3 = candidateService.save(genId, "Puenta C", "IRONIA", "mock", "m", "v1");
        // c4 will be rejected by deterministicFilter — never reaches Critic
        GenerationCandidate c4 = candidateService.save(genId, "Puenta D", "ABSURD", "mock", "m", "v1");

        stubWritersRoom(4);

        // c4 rejected by filter, c1-c3 accepted
        when(mockFilter.filterExisting(any(), any(), any())).thenAnswer(inv -> {
            List<GenerationCandidate> all = inv.getArgument(0);
            return new FilterResult(all.stream()
                    .map(c -> new FilteredCandidate(c,
                            c.getId().equals(c4.getId()) ? "TOO_LONG" : null))
                    .toList());
        });

        // Critic: c1=ACCEPT/8.0, c2=REVISE/6.0, c3=REJECT/3.0
        when(mockCritic.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"reviews\":["
                        + reviewJson(String.valueOf(c1.getId()), 8, "ACCEPT") + ","
                        + reviewJson(String.valueOf(c2.getId()), 6, "REVISE") + ","
                        + reviewJson(String.valueOf(c3.getId()), 3, "REJECT")
                        + "]}"));

        orchestrator.generate(REQUEST)
                .contextWrite(ctx -> ctx.put("generationId", genId))
                .collectList()
                .block(Duration.ofSeconds(10));

        assertThat(candidateRepository.findById(c1.getId()).get().getAiCompositeScore()).isEqualTo(8.0);
        assertThat(candidateRepository.findById(c2.getId()).get().getAiCompositeScore()).isEqualTo(6.0);
        assertThat(candidateRepository.findById(c3.getId()).get().getAiCompositeScore()).isEqualTo(3.0);
        assertThat(candidateRepository.findById(c4.getId()).get().getAiCompositeScore()).isNull();
    }

    @Test
    void criticBatchFailure_onlySuccessfulBatchCandidatesGetScores() {
        String genId = UUID.randomUUID().toString();
        List<GenerationCandidate> all = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            all.add(candidateService.save(genId, "Puenta " + i, "ABSURD", "mock", "m", "v1"));
        }

        stubWritersRoom(20);
        stubFilterAllAccepted();

        // Batch 1 (contains all.get(0) by ascending-ID ordering) fails; batch 2 succeeds
        when(mockCritic.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userPrompt = inv.getArgument(3);
                    if (userPrompt.contains("ID: " + all.get(0).getId() + "\n")) {
                        return Mono.error(new LlmPort.LlmCallException("Critic batch 1 timed out"));
                    }
                    return Mono.just(buildAcceptJsonFromPrompt(userPrompt));
                });

        orchestrator.generate(REQUEST)
                .contextWrite(ctx -> ctx.put("generationId", genId))
                .collectList()
                .block(Duration.ofSeconds(10));

        // First 10 candidates (batch 1 failed) have no score
        for (int i = 0; i < 10; i++) {
            assertThat(candidateRepository.findById(all.get(i).getId()).get().getAiCompositeScore())
                    .as("candidate %d (batch 1) should have null score", i)
                    .isNull();
        }
        // Last 10 candidates (batch 2 succeeded) have scores
        for (int i = 10; i < 20; i++) {
            assertThat(candidateRepository.findById(all.get(i).getId()).get().getAiCompositeScore())
                    .as("candidate %d (batch 2) should have score", i)
                    .isNotNull();
        }
    }
}
