package pl.bankzartow.joke;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.post.GenerationJobRepository;

/**
 * Integration tests for T-128: edit-session window and generation versioning.
 *
 * Uses a controllable Clock so autosave timing can be simulated without real sleeps.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class,
        JokeEditorSessionWindowIT.ClockConfig.class})
class JokeEditorSessionWindowIT {

    static final AtomicReference<Instant> NOW =
            new AtomicReference<>(Instant.parse("2026-01-01T12:00:00Z"));

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfig {
        @Primary
        @Bean
        Clock testClock() {
            return new Clock() {
                @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
                @Override public Clock withZone(java.time.ZoneId zone) { return this; }
                @Override public Instant instant() { return NOW.get(); }
            };
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private PunchlineRepository punchlineRepository;

    @Autowired
    private JokeVersionRepository jokeVersionRepository;

    @Autowired
    private GenerationJobRepository generationJobRepository;

    @Autowired
    private LoginTokenService tokenService;

    @Autowired
    private JdbcTemplate jdbc;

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
    void clearData() {
        generationJobRepository.deleteAll();
        jokeVersionRepository.deleteAll();
        punchlineRepository.deleteAll();
        jokeRepository.deleteAll();
        NOW.set(Instant.parse("2026-01-01T12:00:00Z"));
    }

    private JokeHttpClient authenticatedClient() throws Exception {
        JokeHttpClient http = new JokeHttpClient(port);
        http.loginViaMagicLink(tokenService.issue().token());
        return http;
    }

    private long createJoke(JokeHttpClient http, String content) throws Exception {
        HttpResponse<String> resp = http.postJson("/api/jokes", "{\"content\":\"" + content + "\"}");
        assertThat(resp.statusCode()).isEqualTo(201);
        return ((Number) JsonPath.read(resp.body(), "$.id")).longValue();
    }

    private long getJokeVersion(JokeHttpClient http, long jokeId) throws Exception {
        HttpResponse<String> resp = http.get("/api/jokes/" + jokeId);
        assertThat(resp.statusCode()).isEqualTo(200);
        return ((Number) JsonPath.read(resp.body(), "$.version")).longValue();
    }

    private HttpResponse<String> autosave(JokeHttpClient http, long jokeId, String intro, long version)
            throws Exception {
        return http.putJson("/api/jokes/" + jokeId + "/editor",
                "{\"intro\":\"" + intro + "\",\"ending\":\"\",\"version\":" + version + "}");
    }

    // ─── 10 autosaves in one session window → exactly 1 version ──────────────

    @Test
    void tenAutosavesInShortWindow_createsExactlyOneVersion() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Oryginalny tekst");
        long version = getJokeVersion(http, jokeId);

        for (int i = 1; i <= 10; i++) {
            HttpResponse<String> resp = autosave(http, jokeId, "Tekst wersja " + i, version);
            assertThat(resp.statusCode()).isEqualTo(200);
            version = ((Number) JsonPath.read(resp.body(), "$.version")).longValue();
            // advance clock by 30 seconds between saves (stays well within 10-min window)
            NOW.set(NOW.get().plus(Duration.ofSeconds(30)));
        }

        assertThat(jokeVersionRepository.countByJokeId(jokeId))
                .as("10 autosaves in one session window must produce exactly 1 version")
                .isEqualTo(1);
        JokeVersion v = jokeVersionRepository.findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeId).get(0);
        assertThat(v.getReason()).isEqualTo("BEFORE_EDIT_SESSION");
        assertThat(v.getContent()).isEqualTo("Oryginalny tekst");
    }

    // ─── autosave after >10 min gap → 2 versions (new session) ──────────────

    @Test
    void autosaveAfterMoreThanTenMinutes_opensNewSession() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Tekst poczatkowy");
        long version = getJokeVersion(http, jokeId);

        // First autosave: starts session, creates version #1
        HttpResponse<String> resp1 = autosave(http, jokeId, "Tekst po pierwszym zapisie", version);
        assertThat(resp1.statusCode()).isEqualTo(200);
        version = ((Number) JsonPath.read(resp1.body(), "$.version")).longValue();
        assertThat(jokeVersionRepository.countByJokeId(jokeId)).isEqualTo(1);

        // Advance clock by 11 minutes (past the 10-min session window)
        NOW.set(NOW.get().plus(Duration.ofMinutes(11)));

        // Second autosave: new session, creates version #2
        HttpResponse<String> resp2 = autosave(http, jokeId, "Tekst po drugiej sesji", version);
        assertThat(resp2.statusCode()).isEqualTo(200);

        assertThat(jokeVersionRepository.countByJokeId(jokeId))
                .as("autosave after >10 min gap must start a new session and create a second version")
                .isEqualTo(2);
        // The second snapshot must capture the state BEFORE the second autosave
        JokeVersion newest = jokeVersionRepository.findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeId).get(0);
        assertThat(newest.getReason()).isEqualTo("BEFORE_EDIT_SESSION");
        assertThat(newest.getContent()).isEqualTo("Tekst po pierwszym zapisie");
    }

    // ─── autosave within window after first session version → no new version ─

    @Test
    void autosaveWithinWindowAfterFirstVersion_noNewVersion() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Poczatek");
        long version = getJokeVersion(http, jokeId);

        // First autosave starts session at t=0
        HttpResponse<String> r1 = autosave(http, jokeId, "Wersja 1", version);
        assertThat(r1.statusCode()).isEqualTo(200);
        version = ((Number) JsonPath.read(r1.body(), "$.version")).longValue();

        // Advance 9 minutes (within window from the first version)
        NOW.set(NOW.get().plus(Duration.ofMinutes(9)));

        HttpResponse<String> r2 = autosave(http, jokeId, "Wersja 2", version);
        assertThat(r2.statusCode()).isEqualTo(200);
        version = ((Number) JsonPath.read(r2.body(), "$.version")).longValue();

        HttpResponse<String> r3 = autosave(http, jokeId, "Wersja 3", version);
        assertThat(r3.statusCode()).isEqualTo(200);

        assertThat(jokeVersionRepository.countByJokeId(jokeId))
                .as("saves within the 10-min window must not create additional versions")
                .isEqualTo(1);
    }

    // ─── manualSave creates version regardless of window ──────────────────────

    @Test
    void manualSave_createsVersionIndependentOfWindow() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Tekst zArtu");
        long version = getJokeVersion(http, jokeId);

        // Autosave starts session at t=0 → 1 version
        HttpResponse<String> r1 = autosave(http, jokeId, "Autosave", version);
        assertThat(r1.statusCode()).isEqualTo(200);
        version = ((Number) JsonPath.read(r1.body(), "$.version")).longValue();
        assertThat(jokeVersionRepository.countByJokeId(jokeId)).isEqualTo(1);

        // Advance 2 minutes (still within the 10-min window)
        NOW.set(NOW.get().plus(Duration.ofMinutes(2)));

        // Manual save at t=2 (within window) → still creates a new version
        HttpResponse<String> saveResp = http.postJson(
                "/api/jokes/" + jokeId + "/versions/save",
                "{\"version\":" + version + "}");
        assertThat(saveResp.statusCode()).isEqualTo(200);
        String reason = JsonPath.read(saveResp.body(), "$.reason");
        assertThat(reason).isEqualTo("MANUAL_SAVE");

        assertThat(jokeVersionRepository.countByJokeId(jokeId))
                .as("manualSave must create a new version regardless of the edit-session window")
                .isEqualTo(2);
    }

    // ─── start generation saves input_joke_version_id ─────────────────────────

    @Test
    void startGeneration_savesInputJokeVersionId() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart do generacji");

        // Start generation
        HttpResponse<String> startResp = http.postJson(
                "/api/jokes/" + jokeId + "/alternate-endings/start", "{}");
        assertThat(startResp.statusCode()).isEqualTo(200);
        String generationId = JsonPath.read(startResp.body(), "$.generationId");

        // Verify BEFORE_GENERATION snapshot was saved
        assertThat(jokeVersionRepository.countByJokeId(jokeId))
                .as("start generation must create a BEFORE_GENERATION snapshot")
                .isEqualTo(1);
        JokeVersion snapshot = jokeVersionRepository
                .findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeId).get(0);
        assertThat(snapshot.getReason()).isEqualTo("BEFORE_GENERATION");

        // Verify generation_job has correct input_joke_version_id
        Long inputVersionId = jdbc.queryForObject(
                "SELECT input_joke_version_id FROM generation_job WHERE generation_id = ?",
                Long.class, generationId);
        assertThat(inputVersionId)
                .as("generation_job.input_joke_version_id must point to the BEFORE_GENERATION snapshot")
                .isEqualTo(snapshot.getId());
    }

    // ─── old generation_job rows with NULL input_joke_version_id are safe ──────

    @Test
    void existingGenerationJobWithNullInputVersionId_doesNotBreakRead() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart legacy");

        // Insert a legacy generation_job row directly (NULL input_joke_version_id)
        jdbc.update(
                "INSERT INTO generation_job (generation_id, joke_id, owner_user_id, "
                        + "input_version_hash, status, started_at) "
                        + "VALUES ('legacy-gen-id', ?, 'owner@example.test', "
                        + "'deadbeef', 'COMPLETED', NOW())",
                jokeId);

        // Reading latest candidates must not throw even with NULL input_joke_version_id
        HttpResponse<String> resp = http.get("/api/jokes/" + jokeId + "/candidates/latest");
        assertThat(resp.statusCode()).isEqualTo(200);
    }
}
