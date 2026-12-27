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
 * Integration tests for version history API and restore (T-124).
 * Covers all acceptance criteria: content restored, pre-restore snapshot,
 * round-trip sequence, 409 on stale version, 404 for wrong joke, punchline
 * reconciliation (match and no-match), and no-op on identical content.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class JokeRestoreIT {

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

    private HttpResponse<String> restore(JokeHttpClient http, long jokeId, long versionId, long jokeVersion)
            throws Exception {
        return http.postJson("/api/jokes/" + jokeId + "/versions/" + versionId + "/restore",
                "{\"version\":" + jokeVersion + "}");
    }

    // ─── GET /api/jokes/{id}/versions ────────────────────────────────────────

    @Test
    void listVersionsReturnsEmptyPageForNewJoke() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Żart bez historii");

        HttpResponse<String> resp = http.get("/api/jokes/" + jokeId + "/versions");

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(resp.body(), "$.totalElements")).isEqualTo(0);
        assertThat((List<?>) JsonPath.read(resp.body(), "$.items")).isEmpty();
    }

    @Test
    void listVersionsReturnsSnapshotAfterSelectPunchline() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Wstęp puenta");
        Joke joke = jokeRepository.findById(jokeId).orElseThrow();
        joke.setEditorContent("Wstęp puenta", 6, Instant.now());
        jokeRepository.saveAndFlush(joke);

        long v0 = getJokeVersion(http, jokeId);
        HttpResponse<String> addResp = addPunchline(http, jokeId, "nowa puenta", v0);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, jokeId);
        selectPunchline(http, jokeId, punchlineId, v1);

        HttpResponse<String> resp = http.get("/api/jokes/" + jokeId + "/versions");

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(resp.body(), "$.totalElements")).isEqualTo(1);
        assertThat((String) JsonPath.read(resp.body(), "$.items[0].reason")).isEqualTo("BEFORE_SELECT");
        assertThat((String) JsonPath.read(resp.body(), "$.items[0].content")).isEqualTo("Wstęp puenta");
    }

    // ─── restore: content and punchlineStart restored ─────────────────────────

    @Test
    void restoresSetsContentAndPunchlineStartFromVersion() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Wstęp stara puenta");
        Joke joke = jokeRepository.findById(jokeId).orElseThrow();
        joke.setEditorContent("Wstęp stara puenta", 6, Instant.now());
        jokeRepository.saveAndFlush(joke);

        long v0 = getJokeVersion(http, jokeId);
        HttpResponse<String> addResp = addPunchline(http, jokeId, "nowa puenta", v0);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, jokeId);
        selectPunchline(http, jokeId, punchlineId, v1);

        List<JokeVersion> versions = jokeVersionRepository.findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeId);
        long snapshotId = versions.get(0).getId();
        long v2 = getJokeVersion(http, jokeId);

        HttpResponse<String> resp = restore(http, jokeId, snapshotId, v2);

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(resp.body(), "$.content")).isEqualTo("Wstęp stara puenta");
        assertThat((Integer) JsonPath.read(resp.body(), "$.punchlineStart")).isEqualTo(6);
    }

    // ─── restore: pre-restore state saved in history ──────────────────────────

    @Test
    void restoreSavesCurrentStateAsBeforeRestoreSnapshot() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Wstęp puenta A");
        Joke joke = jokeRepository.findById(jokeId).orElseThrow();
        joke.setEditorContent("Wstęp puenta A", 6, Instant.now());
        jokeRepository.saveAndFlush(joke);

        long v0 = getJokeVersion(http, jokeId);
        HttpResponse<String> addResp = addPunchline(http, jokeId, "puenta B", v0);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, jokeId);
        selectPunchline(http, jokeId, punchlineId, v1);

        List<JokeVersion> versions = jokeVersionRepository.findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeId);
        long snapshotId = versions.get(0).getId(); // BEFORE_SELECT snapshot
        long v2 = getJokeVersion(http, jokeId);
        String contentBeforeRestore = (String) JsonPath.read(http.get("/api/jokes/" + jokeId).body(), "$.content");

        HttpResponse<String> resp = restore(http, jokeId, snapshotId, v2);

        assertThat(resp.statusCode()).isEqualTo(200);
        List<JokeVersion> after = jokeVersionRepository.findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeId);
        assertThat(after).hasSize(2);
        JokeVersion beforeRestoreSnapshot = after.get(0); // most recent
        assertThat(beforeRestoreSnapshot.getReason()).isEqualTo("BEFORE_RESTORE");
        assertThat(beforeRestoreSnapshot.getContent()).isEqualTo(contentBeforeRestore);
    }

    // ─── restore: round-trip sequence A → B → restore A → restore B ──────────

    @Test
    void roundTripSequenceABAndBack() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Wstęp puenta A");
        Joke joke = jokeRepository.findById(jokeId).orElseThrow();
        joke.setEditorContent("Wstęp puenta A", 6, Instant.now());
        jokeRepository.saveAndFlush(joke);

        // Add punchline B, then select it → snapshot of A is created
        long v0 = getJokeVersion(http, jokeId);
        HttpResponse<String> addResp = addPunchline(http, jokeId, "puenta B", v0);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, jokeId);
        selectPunchline(http, jokeId, punchlineId, v1);
        long v2 = getJokeVersion(http, jokeId);

        // Current content should contain "puenta B"
        assertThat((String) JsonPath.read(http.get("/api/jokes/" + jokeId).body(), "$.content"))
                .contains("puenta B");

        // Snapshot of A
        List<JokeVersion> snapshots = jokeVersionRepository.findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeId);
        long snapshotAId = snapshots.get(0).getId();

        // Restore to A
        HttpResponse<String> restoreAResp = restore(http, jokeId, snapshotAId, v2);
        assertThat(restoreAResp.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(restoreAResp.body(), "$.content")).isEqualTo("Wstęp puenta A");
        long v3 = getJokeVersion(http, jokeId);

        // A BEFORE_RESTORE snapshot should now exist for B state
        List<JokeVersion> afterFirstRestore = jokeVersionRepository.findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeId);
        assertThat(afterFirstRestore).hasSizeGreaterThanOrEqualTo(2);
        JokeVersion beforeRestoreB = afterFirstRestore.get(0);
        assertThat(beforeRestoreB.getReason()).isEqualTo("BEFORE_RESTORE");
        long snapshotBId = beforeRestoreB.getId();

        // Restore to B using the BEFORE_RESTORE snapshot
        HttpResponse<String> restoreBResp = restore(http, jokeId, snapshotBId, v3);
        assertThat(restoreBResp.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(restoreBResp.body(), "$.content")).contains("puenta B");
    }

    // ─── restore: 409 on stale version, no DB changes ─────────────────────────

    @Test
    void staleVersionReturns409WithNoChanges() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Wstęp puenta A");
        Joke joke = jokeRepository.findById(jokeId).orElseThrow();
        joke.setEditorContent("Wstęp puenta A", 6, Instant.now());
        jokeRepository.saveAndFlush(joke);

        long v0 = getJokeVersion(http, jokeId);
        HttpResponse<String> addResp = addPunchline(http, jokeId, "puenta B", v0);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, jokeId);
        selectPunchline(http, jokeId, punchlineId, v1);

        List<JokeVersion> snapshots = jokeVersionRepository.findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeId);
        long snapshotId = snapshots.get(0).getId();
        long staleVersion = v1; // already bumped by selectPunchline
        long countBefore = jokeVersionRepository.countByJokeId(jokeId);
        String contentBefore = (String) JsonPath.read(http.get("/api/jokes/" + jokeId).body(), "$.content");

        HttpResponse<String> resp = restore(http, jokeId, snapshotId, staleVersion);

        assertThat(resp.statusCode()).isEqualTo(409);
        assertThat(jokeVersionRepository.countByJokeId(jokeId))
                .as("409 must not create any new snapshot")
                .isEqualTo(countBefore);
        assertThat((String) JsonPath.read(http.get("/api/jokes/" + jokeId).body(), "$.content"))
                .as("409 must not modify joke content")
                .isEqualTo(contentBefore);
    }

    // ─── restore: version of another joke returns 404 ─────────────────────────

    @Test
    void versionOfAnotherJokeReturns404() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeIdA = createJoke(http, "Żart A");
        long jokeIdB = createJoke(http, "Żart B");

        // Create a version for joke B via selectPunchline
        long vB0 = getJokeVersion(http, jokeIdB);
        HttpResponse<String> addResp = addPunchline(http, jokeIdB, "puenta", vB0);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long vB1 = getJokeVersion(http, jokeIdB);
        selectPunchline(http, jokeIdB, punchlineId, vB1);

        List<JokeVersion> versionsOfB = jokeVersionRepository.findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeIdB);
        long versionOfBId = versionsOfB.get(0).getId();
        long vA = getJokeVersion(http, jokeIdA);

        HttpResponse<String> resp = restore(http, jokeIdA, versionOfBId, vA);

        assertThat(resp.statusCode()).isEqualTo(404);
    }

    // ─── restore: punchline reconciliation — match found ──────────────────────

    @Test
    void afterRestoreSelectedPunchlineMatchesRestoredEnding() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Wstęp stara puenta");
        Joke joke = jokeRepository.findById(jokeId).orElseThrow();
        joke.setEditorContent("Wstęp stara puenta", 6, Instant.now());
        jokeRepository.saveAndFlush(joke);

        // Add "stara puenta" as an alternate punchline so it can be selected after restore
        long v0 = getJokeVersion(http, jokeId);
        HttpResponse<String> addOld = addPunchline(http, jokeId, "stara puenta", v0);
        long oldPunchlineId = ((Number) JsonPath.read(addOld.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, jokeId);
        // Select the old punchline first to record a snapshot
        selectPunchline(http, jokeId, oldPunchlineId, v1);
        long v2 = getJokeVersion(http, jokeId);

        // Add "nowa puenta" and select it → content changes, another snapshot saved
        HttpResponse<String> addNew = addPunchline(http, jokeId, "nowa puenta", v2);
        long newPunchlineId = ((Number) JsonPath.read(addNew.body(), "$.punchlines[1].id")).longValue();
        long v3 = getJokeVersion(http, jokeId);
        selectPunchline(http, jokeId, newPunchlineId, v3);
        long v4 = getJokeVersion(http, jokeId);

        // Find the snapshot that corresponds to the state with "stara puenta"
        List<JokeVersion> all = jokeVersionRepository.findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeId);
        JokeVersion withOldContent = all.stream()
                .filter(v -> v.getContent().endsWith("stara puenta"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Snapshot with 'stara puenta' not found"));

        HttpResponse<String> resp = restore(http, jokeId, withOldContent.getId(), v4);

        assertThat(resp.statusCode()).isEqualTo(200);
        List<?> punchlines = JsonPath.read(resp.body(), "$.punchlines");
        boolean anySelected = punchlines.stream()
                .anyMatch(p -> Boolean.TRUE.equals(((java.util.Map<?, ?>) p).get("selected")));
        assertThat(anySelected).as("some punchline should be selected after restore with matching ending").isTrue();
        String selectedContent = punchlines.stream()
                .filter(p -> Boolean.TRUE.equals(((java.util.Map<?, ?>) p).get("selected")))
                .map(p -> (String) ((java.util.Map<?, ?>) p).get("content"))
                .findFirst()
                .orElseThrow();
        assertThat(selectedContent).isEqualTo("stara puenta");
    }

    // ─── restore: punchline reconciliation — no match, none selected ──────────

    @Test
    void afterRestoreNoPunchlineSelectedWhenNoMatchingEnding() throws Exception {
        JokeHttpClient http = authenticatedClient();
        // Joke with no punchline split - restoring it means ending is "" → no match
        long jokeId = createJoke(http, "Oryginalny content bez podzialu");

        long v0 = getJokeVersion(http, jokeId);
        // Add a punchline so there's something that could be selected
        HttpResponse<String> addResp = addPunchline(http, jokeId, "puenta", v0);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, jokeId);
        // Select it to get a snapshot of the original (no-split) state
        selectPunchline(http, jokeId, punchlineId, v1);
        long v2 = getJokeVersion(http, jokeId);

        // The snapshot of the original state has no punchlineStart
        List<JokeVersion> snapshots = jokeVersionRepository.findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeId);
        JokeVersion noSplitSnapshot = snapshots.stream()
                .filter(v -> v.getPunchlineStart() == null)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Snapshot with null punchlineStart not found"));

        HttpResponse<String> resp = restore(http, jokeId, noSplitSnapshot.getId(), v2);

        assertThat(resp.statusCode()).isEqualTo(200);
        List<?> punchlines = JsonPath.read(resp.body(), "$.punchlines");
        boolean anySelected = punchlines.stream()
                .anyMatch(p -> Boolean.TRUE.equals(((java.util.Map<?, ?>) p).get("selected")));
        assertThat(anySelected).as("no punchline should be selected when restored content has no matching ending").isFalse();
    }

    // ─── restore: no-op when content is identical ─────────────────────────────

    @Test
    void restoreIdenticalContentIsNoOp() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Wstęp puenta");
        Joke joke = jokeRepository.findById(jokeId).orElseThrow();
        joke.setEditorContent("Wstęp puenta", 6, Instant.now());
        jokeRepository.saveAndFlush(joke);

        long v0 = getJokeVersion(http, jokeId);
        HttpResponse<String> addResp = addPunchline(http, jokeId, "puenta", v0);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, jokeId);
        selectPunchline(http, jokeId, punchlineId, v1);
        long v2 = getJokeVersion(http, jokeId);

        // Current content after selectPunchline
        String currentContent = (String) JsonPath.read(http.get("/api/jokes/" + jokeId).body(), "$.content");

        // Create a version row that matches the CURRENT state by injecting directly
        JokeVersion identicalVersion = jokeVersionRepository.save(
                new JokeVersion(jokeId, currentContent, joke.getPunchlineStart(), "TEST", Instant.now()));

        // Re-read punchlineStart from DB (may have been updated by selectPunchline)
        Joke reloaded = jokeRepository.findById(jokeId).orElseThrow();
        JokeVersion matchingVersion = jokeVersionRepository.save(
                new JokeVersion(jokeId, reloaded.getContent(), reloaded.getPunchlineStart(), "TEST_IDENTICAL", Instant.now()));

        long countBefore = jokeVersionRepository.countByJokeId(jokeId);

        HttpResponse<String> resp = restore(http, jokeId, matchingVersion.getId(), v2);

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat(jokeVersionRepository.countByJokeId(jokeId))
                .as("no new snapshot created for a no-op restore")
                .isEqualTo(countBefore);
        assertThat((String) JsonPath.read(resp.body(), "$.content"))
                .isEqualTo(reloaded.getContent());
    }
}
