package pl.bankzartow.joke;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.post.GenerationCandidate;
import pl.bankzartow.post.GenerationCandidateService;

/**
 * Behavioural integration tests for T-130: punchline origin tracking
 * (USER / AI / AI_EDITED / UNKNOWN for pre-migration rows).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class PunchlineOriginIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private PunchlineRepository punchlineRepository;

    @Autowired
    private GenerationCandidateService candidateService;

    @Autowired
    private LoginTokenService tokenService;

    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        AuthTestFixtures.registerMagicLinkProperties(registry);
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @BeforeEach
    void clearData() {
        punchlineRepository.deleteAll();
        jdbc.update("DELETE FROM generation_candidate");
        jokeRepository.deleteAll();
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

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

    private HttpResponse<String> addPunchline(JokeHttpClient http, long jokeId,
                                               String content, long version) throws Exception {
        return http.postJson("/api/jokes/" + jokeId + "/punchlines",
                "{\"content\":\"" + content + "\",\"version\":" + version + "}");
    }

    private HttpResponse<String> addPunchlineWithCandidate(JokeHttpClient http, long jokeId,
                                                            String content, long version,
                                                            long candidateId) throws Exception {
        return http.postJson("/api/jokes/" + jokeId + "/punchlines",
                "{\"content\":\"" + content + "\",\"version\":" + version
                        + ",\"candidateId\":" + candidateId + "}");
    }

    // ─── Tests ───────────────────────────────────────────────────────────────

    @Test
    void manualAddYieldsUserOrigin() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Żart ręczny");
        long v0 = getJokeVersion(http, jokeId);

        HttpResponse<String> resp = addPunchline(http, jokeId, "Puenta ręczna", v0);

        assertThat(resp.statusCode()).isEqualTo(201);
        List<String> origins = JsonPath.read(resp.body(), "$.punchlines[*].origin");
        assertThat(origins).containsExactly("USER");
    }

    @Test
    void acceptAiProposalUnchangedYieldsAiOrigin() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Żart AI");
        long v0 = getJokeVersion(http, jokeId);
        GenerationCandidate candidate = candidateService.save(
                UUID.randomUUID().toString(), "Propozycja AI", "ABSURD", "mock", "m", "v1");

        HttpResponse<String> resp = addPunchlineWithCandidate(
                http, jokeId, "Propozycja AI", v0, candidate.getId());

        assertThat(resp.statusCode()).isEqualTo(201);
        List<String> origins = JsonPath.read(resp.body(), "$.punchlines[*].origin");
        assertThat(origins).containsExactly("AI");
    }

    @Test
    void acceptAiProposalWithEditYieldsAiEditedOrigin() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Żart AI edytowane");
        long v0 = getJokeVersion(http, jokeId);
        GenerationCandidate candidate = candidateService.save(
                UUID.randomUUID().toString(), "Propozycja AI oryginalna", "ABSURD", "mock", "m", "v1");

        HttpResponse<String> resp = addPunchlineWithCandidate(
                http, jokeId, "Propozycja AI po edycji autora", v0, candidate.getId());

        assertThat(resp.statusCode()).isEqualTo(201);
        List<String> origins = JsonPath.read(resp.body(), "$.punchlines[*].origin");
        assertThat(origins)
                .as("server compares texts server-side; different content → AI_EDITED")
                .containsExactly("AI_EDITED");
    }

    @Test
    void originIsAiWhenSourceCandidateDeletedBeforeAdd() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Żart retencja");
        long v0 = getJokeVersion(http, jokeId);
        GenerationCandidate candidate = candidateService.save(
                UUID.randomUUID().toString(), "Puenta retencja", "ABSURD", "mock", "m", "v1");
        long deletedCandidateId = candidate.getId();

        // Simulate retention: delete the source candidate before the punchline is added.
        jdbc.update("DELETE FROM generation_candidate WHERE id = ?", deletedCandidateId);

        HttpResponse<String> resp = addPunchlineWithCandidate(
                http, jokeId, "Puenta retencja", v0, deletedCandidateId);

        assertThat(resp.statusCode()).isEqualTo(201);
        List<String> origins = JsonPath.read(resp.body(), "$.punchlines[*].origin");
        assertThat(origins)
                .as("when source is gone, optimistic AI because candidateId was supplied")
                .containsExactly("AI");
        // source_candidate_id still stored even though candidate row is gone
        Long storedSourceId = jdbc.queryForObject(
                "SELECT source_candidate_id FROM punchline WHERE joke_id = ?",
                Long.class, jokeId);
        assertThat(storedSourceId).isEqualTo(deletedCandidateId);
    }

    @Test
    void preV30RowsHaveUnknownOriginAfterMigration() {
        Joke joke = jokeRepository.save(new Joke("Stary żart przed migracją", Instant.now()));

        // Insert a punchline row using an explicit column list that excludes `origin`
        // — this simulates a row that existed before V30 added the column with DEFAULT 'UNKNOWN'.
        jdbc.update(
                "INSERT INTO punchline (joke_id, content, selected, created_at, version) VALUES (?, ?, ?, ?, ?)",
                joke.getId(), "Stara puenta", false, Timestamp.from(Instant.now()), 0L);

        String origin = jdbc.queryForObject(
                "SELECT origin FROM punchline WHERE joke_id = ? AND content = ?",
                String.class, joke.getId(), "Stara puenta");

        assertThat(origin)
                .as("rows inserted without origin get the DEFAULT 'UNKNOWN' from V30 migration")
                .isEqualTo("UNKNOWN");
    }
}
