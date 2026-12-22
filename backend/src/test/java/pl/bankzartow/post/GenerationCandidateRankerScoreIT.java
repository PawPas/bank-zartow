package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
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

import java.util.ArrayList;
import java.util.List;

/**
 * Integration tests for T-113: ranker_score and ranker_position columns are persisted
 * on generation_candidate rows after the ranker runs.
 */
@SpringBootTest(webEnvironment = WebEnvironment.NONE)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class GenerationCandidateRankerScoreIT {

    @Autowired
    private GenerationCandidateService candidateService;

    @Autowired
    private GenerationCandidateRepository candidateRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private final LlmPort mockAnalyzer = mock(LlmPort.class);
    private final LlmPort mockCritic = mock(LlmPort.class);
    private final LlmPort mockDoctor = mock(LlmPort.class);
    private final LlmPort mockRanker = mock(LlmPort.class);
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
                false, true, false,
                3, 3, Integer.MAX_VALUE,
                mockRanker, true, 3, 48,
                new PromptLoader());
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

    /** Returns a v2 ranker response scoring all pIds found in the user message. */
    private static String buildRankerJsonFromPrompt(String userPrompt) {
        List<String> pIds = new ArrayList<>();
        for (String line : userPrompt.split("\n")) {
            if (line.matches("p\\d+:.*")) {
                pIds.add(line.split(":")[0].trim());
            }
        }
        StringBuilder sb = new StringBuilder("{\"scores\":{");
        for (int i = 0; i < pIds.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(pIds.get(i)).append("\":").append(70 + i);
        }
        sb.append("},\"ranking\":[");
        for (int i = 0; i < pIds.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(pIds.get(i)).append("\"");
        }
        sb.append("]}");
        return sb.toString();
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
    void rankerScoresAndPositionsSavedForAllPoolCandidates() {
        String genId = UUID.randomUUID().toString();
        GenerationCandidate c1 = candidateService.save(genId, "Puenta A", "ABSURD", "mock", "m", "v1");
        GenerationCandidate c2 = candidateService.save(genId, "Puenta B", "GRA_SLOW", "mock", "m", "v1");
        GenerationCandidate c3 = candidateService.save(genId, "Puenta C", "IRONIA", "mock", "m", "v1");

        stubWritersRoom(3);
        stubFilterAllAccepted();

        when(mockCritic.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> Mono.just(buildAcceptJsonFromPrompt(inv.getArgument(3))));
        when(mockRanker.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> Mono.just(buildRankerJsonFromPrompt(inv.getArgument(3))));

        orchestrator.generate(REQUEST)
                .contextWrite(ctx -> ctx.put("generationId", genId))
                .collectList()
                .block(Duration.ofSeconds(10));

        // All 3 pool candidates have ranker score and position saved
        assertThat(candidateRepository.findById(c1.getId()).get().getRankerScore()).isNotNull();
        assertThat(candidateRepository.findById(c2.getId()).get().getRankerScore()).isNotNull();
        assertThat(candidateRepository.findById(c3.getId()).get().getRankerScore()).isNotNull();
        assertThat(candidateRepository.findById(c1.getId()).get().getRankerPosition()).isNotNull();
        assertThat(candidateRepository.findById(c2.getId()).get().getRankerPosition()).isNotNull();
        assertThat(candidateRepository.findById(c3.getId()).get().getRankerPosition()).isNotNull();
    }

    @Test
    void rejectCandidateByCritic_getsRankerScoreWhenInPool() {
        String genId = UUID.randomUUID().toString();
        GenerationCandidate cAccept = candidateService.save(genId, "Puenta Accepted", "ABSURD", "mock", "m", "v1");
        GenerationCandidate cReject = candidateService.save(genId, "Puenta Rejected", "GRA_SLOW", "mock", "m", "v1");

        stubWritersRoom(2);
        stubFilterAllAccepted();

        when(mockCritic.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String prompt = inv.getArgument(3);
                    StringBuilder sb = new StringBuilder("{\"reviews\":[");
                    boolean first = true;
                    for (String line : prompt.split("\n")) {
                        if (line.startsWith("ID: ")) {
                            String id = line.substring(4).trim();
                            if (!first) sb.append(",");
                            String decision = id.equals(String.valueOf(cReject.getId())) ? "REJECT" : "ACCEPT";
                            int score = decision.equals("REJECT") ? 2 : 8;
                            sb.append(reviewJson(id, score, decision));
                            first = false;
                        }
                    }
                    return Mono.just(sb.append("]}").toString());
                });
        when(mockRanker.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> Mono.just(buildRankerJsonFromPrompt(inv.getArgument(3))));

        orchestrator.generate(REQUEST)
                .contextWrite(ctx -> ctx.put("generationId", genId))
                .collectList()
                .block(Duration.ofSeconds(10));

        // REJECT is in pool (tier3) → ranker scores are saved for it too
        assertThat(candidateRepository.findById(cReject.getId()).get().getRankerScore()).isNotNull();
        assertThat(candidateRepository.findById(cReject.getId()).get().getRankerPosition()).isNotNull();
        // ACCEPT still has scores too
        assertThat(candidateRepository.findById(cAccept.getId()).get().getRankerScore()).isNotNull();
    }

    @Test
    void candidateRejectedByFilterHasNullRankerScoreAndPosition() {
        String genId = UUID.randomUUID().toString();
        GenerationCandidate c1 = candidateService.save(genId, "Puenta A", "ABSURD", "mock", "m", "v1");
        GenerationCandidate c2 = candidateService.save(genId, "Puenta B", "GRA_SLOW", "mock", "m", "v1");
        // c3 will be rejected by the deterministic filter
        GenerationCandidate c3 = candidateService.save(genId, "Puenta C", "IRONIA", "mock", "m", "v1");

        stubWritersRoom(3);

        // c3 rejected by filter, c1-c2 accepted
        when(mockFilter.filterExisting(any(), any(), any())).thenAnswer(inv -> {
            List<GenerationCandidate> all = inv.getArgument(0);
            return new FilterResult(all.stream()
                    .map(c -> new FilteredCandidate(c,
                            c.getId().equals(c3.getId()) ? "TOO_LONG" : null))
                    .toList());
        });

        when(mockCritic.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> Mono.just(buildAcceptJsonFromPrompt(inv.getArgument(3))));
        when(mockRanker.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> Mono.just(buildRankerJsonFromPrompt(inv.getArgument(3))));

        orchestrator.generate(REQUEST)
                .contextWrite(ctx -> ctx.put("generationId", genId))
                .collectList()
                .block(Duration.ofSeconds(10));

        // c1 and c2 are in the pool — they get scores
        assertThat(candidateRepository.findById(c1.getId()).get().getRankerScore()).isNotNull();
        assertThat(candidateRepository.findById(c2.getId()).get().getRankerScore()).isNotNull();

        // c3 was rejected before the ranker — scores remain null
        assertThat(candidateRepository.findById(c3.getId()).get().getRankerScore()).isNull();
        assertThat(candidateRepository.findById(c3.getId()).get().getRankerPosition()).isNull();
    }
}
