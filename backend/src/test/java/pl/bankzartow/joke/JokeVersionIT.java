package pl.bankzartow.joke;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;

/**
 * Integration tests for joke versioning before punchline selection (T-123).
 * Verifies that a snapshot row is written to {@code joke_version} when
 * {@code selectPunchline} changes the joke content, and that the snapshot is
 * atomically rolled back on a 409 conflict.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class JokeVersionIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private PunchlineRepository punchlineRepository;

    @Autowired
    private JokeVersionRepository jokeVersionRepository;

    @Autowired
    private LoginTokenService tokenService;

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
        jokeVersionRepository.deleteAll();
        punchlineRepository.deleteAll();
        jokeRepository.deleteAll();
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

    private HttpResponse<String> addPunchline(JokeHttpClient http, long jokeId, String content, long version)
            throws Exception {
        return http.postJson("/api/jokes/" + jokeId + "/punchlines",
                "{\"content\":\"" + content + "\",\"version\":" + version + "}");
    }

    private HttpResponse<String> selectPunchline(JokeHttpClient http, long jokeId, long punchlineId, long version)
            throws Exception {
        return http.postJson("/api/jokes/" + jokeId + "/punchlines/" + punchlineId + "/select",
                "{\"version\":" + version + "}");
    }

    // ─── snapshot created on real content change ───────────────────────────────

    @Test
    void selectPunchlineSavesSnapshotWithOldContent_splitJoke() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Wstęp stara puenta");
        // Set up split: intro="Wstęp " (6 cp), ending="stara puenta"
        Joke joke = jokeRepository.findById(jokeId).orElseThrow();
        joke.setEditorContent("Wstęp stara puenta", 6, Instant.now());
        jokeRepository.saveAndFlush(joke);

        long v0 = getJokeVersion(http, jokeId);
        HttpResponse<String> addResp = addPunchline(http, jokeId, "nowa puenta", v0);
        assertThat(addResp.statusCode()).isEqualTo(201);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, jokeId);

        HttpResponse<String> selectResp = selectPunchline(http, jokeId, punchlineId, v1);

        assertThat(selectResp.statusCode()).isEqualTo(200);
        List<JokeVersion> versions = jokeVersionRepository.findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeId);
        assertThat(versions)
                .as("exactly one snapshot saved before the content change")
                .hasSize(1);
        assertThat(versions.get(0).getContent())
                .as("snapshot stores the old full content")
                .isEqualTo("Wstęp stara puenta");
        assertThat(versions.get(0).getPunchlineStart())
                .as("snapshot stores the old punchlineStart (6 code points)")
                .isEqualTo(6);
        assertThat(versions.get(0).getReason())
                .isEqualTo("BEFORE_SELECT");
    }

    @Test
    void selectPunchlineSavesSnapshotWithOldContent_noSplit() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Oryginalny wstęp");
        long v0 = getJokeVersion(http, jokeId);
        HttpResponse<String> addResp = addPunchline(http, jokeId, "nowa puenta", v0);
        assertThat(addResp.statusCode()).isEqualTo(201);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, jokeId);

        HttpResponse<String> selectResp = selectPunchline(http, jokeId, punchlineId, v1);

        assertThat(selectResp.statusCode()).isEqualTo(200);
        List<JokeVersion> versions = jokeVersionRepository.findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeId);
        assertThat(versions)
                .as("exactly one snapshot saved before the content change")
                .hasSize(1);
        assertThat(versions.get(0).getContent())
                .as("snapshot stores the old full content (no punchline embedded yet)")
                .isEqualTo("Oryginalny wstęp");
        assertThat(versions.get(0).getPunchlineStart())
                .as("snapshot stores null punchlineStart when joke had no split")
                .isNull();
    }

    // ─── emoji and Polish characters ───────────────────────────────────────────

    @Test
    void selectPunchlineSnapshotsContentWithEmojiAndPolishChars() throws Exception {
        JokeHttpClient http = authenticatedClient();
        // "żółć 😀 " = 7 code points; "stara puenta" after
        long jokeId = createJoke(http, "żółć 😀 stara puenta");
        Joke joke = jokeRepository.findById(jokeId).orElseThrow();
        joke.setEditorContent("żółć 😀 stara puenta", 7, Instant.now());
        jokeRepository.saveAndFlush(joke);

        long v0 = getJokeVersion(http, jokeId);
        HttpResponse<String> addResp = addPunchline(http, jokeId, "emoji puenta", v0);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, jokeId);

        selectPunchline(http, jokeId, punchlineId, v1);

        List<JokeVersion> versions = jokeVersionRepository.findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeId);
        assertThat(versions).hasSize(1);
        assertThat(versions.get(0).getContent()).isEqualTo("żółć 😀 stara puenta");
        assertThat(versions.get(0).getPunchlineStart()).isEqualTo(7);
    }

    // ─── promote candidate (add + select) ─────────────────────────────────────

    @Test
    void promoteCandidate_addThenSelect_savesExactlyOneSnapshot() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Oryginalny wstęp");
        long v0 = getJokeVersion(http, jokeId);

        // addPunchline alone must NOT create a snapshot
        HttpResponse<String> addResp = addPunchline(http, jokeId, "kandydat AI", v0);
        assertThat(addResp.statusCode()).isEqualTo(201);
        assertThat(jokeVersionRepository.countByJokeId(jokeId))
                .as("addPunchline alone must not create a snapshot")
                .isZero();

        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, jokeId);

        HttpResponse<String> selectResp = selectPunchline(http, jokeId, punchlineId, v1);

        assertThat(selectResp.statusCode()).isEqualTo(200);
        assertThat(jokeVersionRepository.countByJokeId(jokeId))
                .as("exactly one snapshot after add+select (from the select step)")
                .isEqualTo(1);
    }

    // ─── no snapshot when content does not change ──────────────────────────────

    @Test
    void reselectingSamePunchlineWithoutContentChange_noSnapshot() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Wstęp");
        long v0 = getJokeVersion(http, jokeId);

        HttpResponse<String> addResp = addPunchline(http, jokeId, "puenta", v0);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, jokeId);

        // First select: sets content = "Wstęp puenta" and punchlineStart
        selectPunchline(http, jokeId, punchlineId, v1);
        long vAfterFirstSelect = getJokeVersion(http, jokeId);
        assertThat(jokeVersionRepository.countByJokeId(jokeId)).isEqualTo(1);

        // Re-select the same punchline: intro = "Wstęp ", punchline = "puenta",
        // newContent = "Wstęp puenta" == current content → no new snapshot
        HttpResponse<String> reselect = selectPunchline(http, jokeId, punchlineId, vAfterFirstSelect);

        assertThat(reselect.statusCode()).isEqualTo(200);
        assertThat(jokeVersionRepository.countByJokeId(jokeId))
                .as("re-selecting the same punchline without content change must not add a snapshot")
                .isEqualTo(1);
    }

    // ─── 409 leaves no snapshot and no content change ─────────────────────────

    @Test
    void staleVersionOn409_noSnapshotAndNoContentChange() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Oryginalny content");
        long v0 = getJokeVersion(http, jokeId);
        HttpResponse<String> addResp = addPunchline(http, jokeId, "puenta A", v0);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, jokeId);
        // Bump version so v1 becomes stale
        addPunchline(http, jokeId, "puenta B", v1);

        long countBefore = jokeVersionRepository.countByJokeId(jokeId);

        // v1 is now stale (v2 is current)
        HttpResponse<String> resp = selectPunchline(http, jokeId, punchlineId, v1);

        assertThat(resp.statusCode()).isEqualTo(409);
        assertThat(jokeVersionRepository.countByJokeId(jokeId))
                .as("409 must not leave any snapshot row")
                .isEqualTo(countBefore);
        HttpResponse<String> fresh = http.get("/api/jokes/" + jokeId);
        assertThat((String) JsonPath.read(fresh.body(), "$.content"))
                .as("409 must not modify joke content")
                .isEqualTo("Oryginalny content");
    }

    // ─── cascade delete ───────────────────────────────────────────────────────

    @Test
    void deletingJokeDeletesItsVersionsCascade() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart do usuniecia");
        long v0 = getJokeVersion(http, jokeId);
        HttpResponse<String> addResp = addPunchline(http, jokeId, "puenta", v0);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, jokeId);
        selectPunchline(http, jokeId, punchlineId, v1);
        long vAfterSelect = getJokeVersion(http, jokeId);
        assertThat(jokeVersionRepository.countByJokeId(jokeId)).isEqualTo(1);

        HttpResponse<String> deleteResp = http.delete("/api/jokes/" + jokeId, String.valueOf(vAfterSelect));
        assertThat(deleteResp.statusCode()).isEqualTo(204);

        assertThat(jokeVersionRepository.countByJokeId(jokeId))
                .as("versions cascade-deleted with the joke (ON DELETE CASCADE in V23__create_joke_version.sql)")
                .isZero();
    }

    // ─── migration with existing data ─────────────────────────────────────────

    @Test
    void migrationV23DoesNotAlterExistingJokeContent() throws Exception {
        JokeHttpClient http = authenticatedClient();
        // Any joke created after all Flyway migrations (including V23) must have intact content.
        long jokeId = createJoke(http, "Żart ze znakami: żółć, 😀, ąęśćźń");

        HttpResponse<String> resp = http.get("/api/jokes/" + jokeId);

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(resp.body(), "$.content"))
                .as("V23 migration must not corrupt existing joke content")
                .isEqualTo("Żart ze znakami: żółć, 😀, ąęśćźń");
        assertThat(jokeVersionRepository.countByJokeId(jokeId))
                .as("newly created joke has no snapshots")
                .isZero();
    }
}
