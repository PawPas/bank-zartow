package pl.bankzartow.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pl.bankzartow.MutableClock;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.joke.JokeVersionRepository;
import pl.bankzartow.joke.PunchlineRepository;

/**
 * Integration tests for T-146: metrics recording, awaitingMeasurement flag, and ranking.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class,
        PublicationMetricsIT.ClockConfig.class})
class PublicationMetricsIT {

    static final Instant BASE = Instant.parse("2026-07-01T12:00:00Z");

    @TestConfiguration
    static class ClockConfig {
        @Primary
        @Bean
        Clock mutableClock() {
            return new MutableClock(BASE);
        }
    }

    @org.springframework.boot.test.web.server.LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;
    @Autowired
    private PunchlineRepository punchlineRepository;
    @Autowired
    private JokeVersionRepository jokeVersionRepository;
    @Autowired
    private PublicationDraftRepository publicationDraftRepository;
    @Autowired
    private PublishedSnapshotRepository snapshotRepository;
    @Autowired
    private LoginTokenService tokenService;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private Clock clock;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("app.auth.email", () -> AuthTestFixtures.EMAIL);
        registry.add("app.public-url", () -> AuthTestFixtures.PUBLIC_URL);
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @BeforeEach
    void resetClockAndData() {
        ((MutableClock) clock).setInstant(BASE);
        snapshotRepository.deleteAll();
        publicationDraftRepository.deleteAll();
        jokeVersionRepository.deleteAll();
        punchlineRepository.deleteAll();
        jokeRepository.deleteAll();
    }

    // ─── helpers ──────────────────────────────────────────────────────────────

    private ScheduleTestClient authenticatedClient() throws Exception {
        ScheduleTestClient client = new ScheduleTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }

    private long createJokeInGotowy(ScheduleTestClient client, String content) throws Exception {
        HttpResponse<String> resp = client.postJson("/api/jokes",
                "{\"content\":\"" + content + "\"}");
        assertThat(resp.statusCode()).isEqualTo(201);
        long jokeId = ((Number) JsonPath.read(resp.body(), "$.id")).longValue();
        long version = ((Number) JsonPath.read(resp.body(), "$.version")).longValue();
        HttpResponse<String> statusResp = client.patchJson("/api/jokes/" + jokeId + "/status",
                "{\"status\":\"gotowy\",\"version\":" + version + "}");
        assertThat(statusResp.statusCode()).isEqualTo(200);
        return jokeId;
    }

    private long createDraftAndPublish(ScheduleTestClient client, long jokeId) throws Exception {
        HttpResponse<String> draftResp = client.postJson("/api/jokes/" + jokeId + "/publications",
                "{\"template\":\"SINGLE_SLIDE\"}");
        assertThat(draftResp.statusCode()).isEqualTo(201);
        long draftId = ((Number) JsonPath.read(draftResp.body(), "$.id")).longValue();

        HttpResponse<String> publishResp = client.postJson(
                "/api/publications/" + draftId + "/publish",
                "{\"link\":\"https://www.instagram.com/p/test\"}");
        assertThat(publishResp.statusCode()).isEqualTo(201);
        return draftId;
    }

    private HttpResponse<String> putMetrics(ScheduleTestClient client, long draftId,
            String measuredAt, Integer reach, Integer shares, Integer saves) throws Exception {
        String body = "{\"measuredAt\":\"" + measuredAt + "\""
                + (reach != null ? ",\"reach\":" + reach : "")
                + (shares != null ? ",\"shares\":" + shares : "")
                + (saves != null ? ",\"saves\":" + saves : "")
                + "}";
        return client.putJson("/api/publications/" + draftId + "/metrics", body);
    }

    // ─── NULL/0 distinction ───────────────────────────────────────────────────

    @Test
    void publicationWithoutMeasurementReturnsNullNotZeroForMetrics() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Żart bez pomiaru");
        long draftId = createDraftAndPublish(client, jokeId);

        HttpResponse<String> resp = client.get("/api/publications/" + draftId + "/snapshot");

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((Object) JsonPath.read(resp.body(), "$.reach"))
                .as("reach without measurement must be null, not 0")
                .isNull();
        assertThat((Object) JsonPath.read(resp.body(), "$.shares"))
                .as("shares without measurement must be null, not 0")
                .isNull();
        assertThat((Object) JsonPath.read(resp.body(), "$.saves"))
                .as("saves without measurement must be null, not 0")
                .isNull();
        assertThat((Object) JsonPath.read(resp.body(), "$.measuredAt"))
                .as("measuredAt without measurement must be null")
                .isNull();
    }

    // ─── Bean Validation: reject negative values ──────────────────────────────

    @Test
    void negativeMeasurementValuesAreRejectedWith400() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Żart z ujemnym zasięgiem");
        long draftId = createDraftAndPublish(client, jokeId);

        HttpResponse<String> resp = putMetrics(client, draftId, "2026-07-02T10:00:00Z",
                -1, 5, 3);

        assertThat(resp.statusCode())
                .as("negative reach must be rejected with 400")
                .isEqualTo(400);
    }

    @Test
    void negativeSharesAreRejectedWith400() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Żart z ujemnym udostępnieniem");
        long draftId = createDraftAndPublish(client, jokeId);

        HttpResponse<String> resp = putMetrics(client, draftId, "2026-07-02T10:00:00Z",
                100, -5, 3);

        assertThat(resp.statusCode())
                .as("negative shares must be rejected with 400")
                .isEqualTo(400);
    }

    // ─── Database CHECK constraint as a defensive layer ───────────────────────

    @Test
    void databaseCheckConstraintRejectsNegativeReachBypassingApplication() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Żart do CHECK constraint");
        long draftId = createDraftAndPublish(client, jokeId);

        long snapshotId = snapshotRepository.findByPublicationDraftId(draftId).orElseThrow().getId();

        assertThatThrownBy(() ->
                jdbc.update("UPDATE published_snapshot SET reach = -1 WHERE id = ?", snapshotId))
                .as("CHECK constraint must reject negative reach even when bypassing the application layer")
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ─── Correction: PUT overwrites previous metrics ──────────────────────────

    @Test
    void metricsCanBeOverwrittenByCallingPutTwice() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Żart do korekty pomiaru");
        long draftId = createDraftAndPublish(client, jokeId);

        putMetrics(client, draftId, "2026-07-02T10:00:00Z", 500, 20, 10);
        HttpResponse<String> secondResp = putMetrics(client, draftId, "2026-07-03T10:00:00Z",
                600, 30, 15);

        assertThat(secondResp.statusCode()).isEqualTo(200);
        assertThat(((Number) JsonPath.read(secondResp.body(), "$.reach")).intValue())
                .as("reach must reflect the second (corrected) measurement")
                .isEqualTo(600);
        assertThat(((Number) JsonPath.read(secondResp.body(), "$.shares")).intValue())
                .as("shares must reflect the second (corrected) measurement")
                .isEqualTo(30);
        assertThat((String) JsonPath.read(secondResp.body(), "$.measuredAt"))
                .as("measuredAt must reflect the second correction timestamp")
                .startsWith("2026-07-03");
    }

    // ─── awaitingMeasurement flag ─────────────────────────────────────────────

    @Test
    void awaitingMeasurementTrueWhenMoreThan48hOldWithoutMeasurement() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        // publish while clock is at BASE
        long jokeId = createJokeInGotowy(client, "Żart opublikowany dawno temu");
        long draftId = createDraftAndPublish(client, jokeId);

        // advance clock 49 hours: threshold (48h) is now crossed
        ((MutableClock) clock).advance(Duration.ofHours(49));

        HttpResponse<String> resp = client.get("/api/publications/" + draftId + "/snapshot");

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(resp.body(), "$.awaitingMeasurement"))
                .as("awaitingMeasurement must be true for a post >48h old with no measurement")
                .isTrue();
    }

    @Test
    void awaitingMeasurementFalseWhenLessThan48hOld() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        // publish while clock is at BASE
        long jokeId = createJokeInGotowy(client, "Żart opublikowany niedawno");
        long draftId = createDraftAndPublish(client, jokeId);

        // advance clock only 1 hour: still within 48h threshold
        ((MutableClock) clock).advance(Duration.ofHours(1));

        HttpResponse<String> resp = client.get("/api/publications/" + draftId + "/snapshot");

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(resp.body(), "$.awaitingMeasurement"))
                .as("awaitingMeasurement must be false for a post published less than 48h ago")
                .isFalse();
    }

    @Test
    void awaitingMeasurementFalseWhenMeasurementAlreadyRecorded() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Żart z pomiarem po czasie");
        long draftId = createDraftAndPublish(client, jokeId);

        // advance past the threshold
        ((MutableClock) clock).advance(Duration.ofHours(49));
        // record metrics
        putMetrics(client, draftId, "2026-07-03T13:00:00Z", 100, 10, 5);

        HttpResponse<String> resp = client.get("/api/publications/" + draftId + "/snapshot");

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(resp.body(), "$.awaitingMeasurement"))
                .as("awaitingMeasurement must be false once a measurement has been recorded")
                .isFalse();
    }

    // ─── 404 on metrics PUT for unpublished draft ─────────────────────────────

    @Test
    void metricsFor404WhenNoSnapshotExists() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Żart bez publikacji");
        HttpResponse<String> draftResp = client.postJson("/api/jokes/" + jokeId + "/publications",
                "{\"template\":\"SINGLE_SLIDE\"}");
        long draftId = ((Number) JsonPath.read(draftResp.body(), "$.id")).longValue();

        HttpResponse<String> resp = putMetrics(client, draftId, "2026-07-02T10:00:00Z",
                100, 10, 5);

        assertThat(resp.statusCode())
                .as("PUT metrics for a not-yet-published draft must return 404")
                .isEqualTo(404);
    }

    // ─── Ranking per joke ─────────────────────────────────────────────────────

    @Test
    void jokeRankingSortsByViralityDescAndExcludesNullOrZeroReach() throws Exception {
        ScheduleTestClient client = authenticatedClient();

        // Joke A: virality = 20/200*1000 = 100
        long jokeA = createJokeInGotowy(client, "Żart A rankinig");
        long draftA = createDraftAndPublish(client, jokeA);
        putMetrics(client, draftA, "2026-07-02T10:00:00Z", 200, 20, 5);

        // Joke B: virality = 50/100*1000 = 500
        long jokeB = createJokeInGotowy(client, "Żart B ranking");
        long draftB = createDraftAndPublish(client, jokeB);
        putMetrics(client, draftB, "2026-07-02T10:00:00Z", 100, 50, 10);

        // Joke C: reach=null — excluded from ranking
        long jokeC = createJokeInGotowy(client, "Żart C bez pomiaru");
        createDraftAndPublish(client, jokeC);

        // Joke D: reach=0 — excluded from ranking (avoid division by zero)
        long jokeD = createJokeInGotowy(client, "Żart D zerowy zasieg");
        long draftD = createDraftAndPublish(client, jokeD);
        putMetrics(client, draftD, "2026-07-02T10:00:00Z", 0, 5, 2);

        HttpResponse<String> resp = client.get("/api/publications/ranking/jokes");

        assertThat(resp.statusCode()).isEqualTo(200);
        List<Object> entries = JsonPath.read(resp.body(), "$[*]");
        assertThat(entries)
                .as("only publications with reach > 0 appear in the ranking")
                .hasSize(2);
        double firstScore = ((Number) JsonPath.read(resp.body(), "$[0].viralityScore")).doubleValue();
        double secondScore = ((Number) JsonPath.read(resp.body(), "$[1].viralityScore")).doubleValue();
        assertThat(firstScore)
                .as("highest virality must come first")
                .isGreaterThan(secondScore);
        assertThat(firstScore).isEqualTo(500.0);
        assertThat(secondScore).isEqualTo(100.0);
    }

    @Test
    void jokeRankingWithReachZeroDoesNotCauseError() throws Exception {
        ScheduleTestClient client = authenticatedClient();

        long jokeA = createJokeInGotowy(client, "Żart zerowy zasieg w rankingu");
        long draftA = createDraftAndPublish(client, jokeA);
        putMetrics(client, draftA, "2026-07-02T10:00:00Z", 0, 5, 2);

        HttpResponse<String> resp = client.get("/api/publications/ranking/jokes");

        assertThat(resp.statusCode())
                .as("ranking must succeed even if all publications have reach=0")
                .isEqualTo(200);
        List<Object> entries = JsonPath.read(resp.body(), "$[*]");
        assertThat(entries)
                .as("publications with reach=0 must be excluded, not cause an error")
                .isEmpty();
    }

    // ─── Ranking per tag ──────────────────────────────────────────────────────

    @Test
    void tagRankingAggregatesSumSharesOverSumReachAndExcludesTagsWithoutMeasuredPublications()
            throws Exception {
        ScheduleTestClient client = authenticatedClient();

        // Joke A: tags "humor,sport", reach=100, shares=20
        // -> humor contributes (100,20), sport contributes (100,20)
        long jokeA = createJokeInGotowy(client, "Żart A z tagami");
        addTag(client, jokeA, "humor");
        addTag(client, jokeA, "sport");
        long draftA = createDraftAndPublish(client, jokeA);
        putMetrics(client, draftA, "2026-07-02T10:00:00Z", 100, 20, 5);

        // Joke B: tags "humor", reach=100, shares=30
        // -> humor aggregated: totalShares=50, totalReach=200, virality=250
        long jokeB = createJokeInGotowy(client, "Żart B tylko humor");
        addTag(client, jokeB, "humor");
        long draftB = createDraftAndPublish(client, jokeB);
        putMetrics(client, draftB, "2026-07-02T10:00:00Z", 100, 30, 10);

        // Joke C: tag "news", reach=null — excluded from ranking, "news" gets no contribution
        long jokeC = createJokeInGotowy(client, "Żart C bez pomiaru");
        addTag(client, jokeC, "news");
        createDraftAndPublish(client, jokeC);

        HttpResponse<String> resp = client.get("/api/publications/ranking/tags");

        assertThat(resp.statusCode()).isEqualTo(200);
        List<Object> entries = JsonPath.read(resp.body(), "$[*]");
        // sport: virality = 20/100*1000 = 200
        // humor: virality = 50/200*1000 = 250
        // "news" has no publications with reach>0 → excluded
        assertThat(entries)
                .as("only tags with at least one measured (reach>0) publication appear")
                .hasSize(2);

        List<String> tags = JsonPath.read(resp.body(), "$[*].tag");
        assertThat(tags.get(0))
                .as("humor (virality=250) must rank above sport (virality=200)")
                .isEqualTo("humor");
        assertThat(tags.get(1)).isEqualTo("sport");

        double humorScore = ((Number) JsonPath.read(resp.body(), "$[0].viralityScore")).doubleValue();
        assertThat(humorScore).isEqualTo(250.0);
    }

    // ─── helper: add tag to a joke (re-read version before each tag) ──────────

    private void addTag(ScheduleTestClient client, long jokeId, String tag) throws Exception {
        HttpResponse<String> jokeResp = client.get("/api/jokes/" + jokeId);
        long version = ((Number) JsonPath.read(jokeResp.body(), "$.version")).longValue();
        HttpResponse<String> tagResp = client.postJson("/api/jokes/" + jokeId + "/tags",
                "{\"name\":\"" + tag + "\",\"version\":" + version + "}");
        assertThat(tagResp.statusCode()).isEqualTo(200);
    }
}
