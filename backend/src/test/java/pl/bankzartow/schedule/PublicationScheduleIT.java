package pl.bankzartow.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.joke.JokeService;
import pl.bankzartow.joke.JokeVersionRepository;
import pl.bankzartow.joke.PunchlineRepository;

/**
 * Integration tests for T-145: scheduling, publishing, transactionality, and
 * snapshot immutability (Epik 3/C5).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class PublicationScheduleIT {

    @LocalServerPort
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
    private PublishedSnapshotRepository publishedSnapshotRepository;

    @Autowired
    private LoginTokenService tokenService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private JokeService jokeService;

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
        publishedSnapshotRepository.deleteAll();
        publicationDraftRepository.deleteAll();
        jokeVersionRepository.deleteAll();
        punchlineRepository.deleteAll();
        jokeRepository.deleteAll();
    }

    @AfterEach
    void resetSpy() {
        reset(jokeService);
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

    private long createDraft(ScheduleTestClient client, long jokeId) throws Exception {
        HttpResponse<String> resp = client.postJson("/api/jokes/" + jokeId + "/publications",
                "{\"template\":\"SINGLE_SLIDE\"}");
        assertThat(resp.statusCode()).isEqualTo(201);
        return ((Number) JsonPath.read(resp.body(), "$.id")).longValue();
    }

    // ─── scheduling: set, change, remove date ─────────────────────────────────

    @Test
    void scheduleSetChangesAndRemovesDate() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Zart do planu");
        long draftId = createDraft(client, jokeId);

        HttpResponse<String> setResp = client.putJson("/api/publications/" + draftId + "/schedule",
                "{\"scheduledDate\":\"2027-01-10\"}");
        assertThat(setResp.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(setResp.body(), "$.scheduledDate")).isEqualTo("2027-01-10");

        HttpResponse<String> changeResp = client.putJson("/api/publications/" + draftId + "/schedule",
                "{\"scheduledDate\":\"2027-01-15\"}");
        assertThat(changeResp.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(changeResp.body(), "$.scheduledDate")).isEqualTo("2027-01-15");

        HttpResponse<String> removeResp = client.putJson("/api/publications/" + draftId + "/schedule",
                "{\"scheduledDate\":null}");
        assertThat(removeResp.statusCode()).isEqualTo(200);
        assertThat((Object) JsonPath.read(removeResp.body(), "$.scheduledDate")).isNull();
    }

    // ─── schedule view: list by date range ─────────────────────────────────────

    @Test
    void scheduleViewShowsPublicationsInDateRange() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Zart do widoku tygodnia");
        long draftId = createDraft(client, jokeId);
        client.putJson("/api/publications/" + draftId + "/schedule",
                "{\"scheduledDate\":\"2027-02-05\"}");

        HttpResponse<String> rangeResp = client.get(
                "/api/publications/schedule?from=2027-02-01&to=2027-02-28");
        assertThat(rangeResp.statusCode()).isEqualTo(200);
        List<Object> items = JsonPath.read(rangeResp.body(), "$[*]");
        assertThat(items).as("exactly one draft must be in range").hasSize(1);
        assertThat((String) JsonPath.read(rangeResp.body(), "$[0].scheduledDate"))
                .isEqualTo("2027-02-05");
        assertThat(((Number) JsonPath.read(rangeResp.body(), "$[0].id")).longValue())
                .isEqualTo(draftId);
    }

    @Test
    void scheduleViewExcludesDraftsOutsideDateRange() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Zart poza zasiegiem");
        long draftId = createDraft(client, jokeId);
        client.putJson("/api/publications/" + draftId + "/schedule",
                "{\"scheduledDate\":\"2027-03-20\"}");

        HttpResponse<String> rangeResp = client.get(
                "/api/publications/schedule?from=2027-04-01&to=2027-04-30");
        assertThat(rangeResp.statusCode()).isEqualTo(200);
        List<Object> items = JsonPath.read(rangeResp.body(), "$[*]");
        assertThat(items).as("draft outside date range must not appear").isEmpty();
    }

    // ─── scheduling: requires joke in gotowy status ────────────────────────────

    @Test
    void scheduleRequiresJokeInGotowyStatus() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        HttpResponse<String> jokeResp = client.postJson("/api/jokes",
                "{\"content\":\"Zart w statusie pomysl\"}");
        assertThat(jokeResp.statusCode()).isEqualTo(201);
        long jokeId = ((Number) JsonPath.read(jokeResp.body(), "$.id")).longValue();
        long draftId = createDraft(client, jokeId);

        HttpResponse<String> scheduleResp = client.putJson(
                "/api/publications/" + draftId + "/schedule",
                "{\"scheduledDate\":\"2027-01-10\"}");

        assertThat(scheduleResp.statusCode())
                .as("scheduling a draft for a non-gotowy joke must return 409")
                .isEqualTo(409);
        assertThat(scheduleResp.headers().firstValue("Content-Type").orElse(""))
                .contains("application/problem+json");
    }

    // ─── publish: full cycle ───────────────────────────────────────────────────

    @Test
    void publishCreatesSnapshotAndChangesJokeStatusToOpublikowany() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Zart do opublikowania");
        long draftId = createDraft(client, jokeId);
        client.putJson("/api/publications/" + draftId + "/schedule",
                "{\"scheduledDate\":\"2027-01-20\"}");

        HttpResponse<String> publishResp = client.postJson(
                "/api/publications/" + draftId + "/publish",
                "{\"link\":\"https://www.instagram.com/p/example123\"}");

        assertThat(publishResp.statusCode()).isEqualTo(201);
        assertThat((String) JsonPath.read(publishResp.body(), "$.link"))
                .isEqualTo("https://www.instagram.com/p/example123");
        assertThat((String) JsonPath.read(publishResp.body(), "$.mechanism")).isEqualTo("UNKNOWN");
        assertThat((String) JsonPath.read(publishResp.body(), "$.slideTextSnapshot"))
                .isEqualTo("Zart do opublikowania");

        // Draft must be PUBLISHED
        HttpResponse<String> draftsResp = client.get("/api/jokes/" + jokeId + "/publications");
        assertThat((String) JsonPath.read(draftsResp.body(), "$[0].status")).isEqualTo("PUBLISHED");

        // Joke status must be "opublikowany" — verified via existing status API (A5)
        HttpResponse<String> jokeResp = client.get("/api/jokes/" + jokeId);
        assertThat((String) JsonPath.read(jokeResp.body(), "$.status")).isEqualTo("opublikowany");
    }

    // ─── publish: transactionality — rollback on failure ──────────────────────

    @Test
    void publishRollsBackEntirelyOnChangeStatusFailure() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Zart do rollbacku");
        long draftId = createDraft(client, jokeId);

        // Spy on JokeService.changeStatusInternal to throw after the snapshot is saved
        doThrow(new RuntimeException("Simulated status-change failure for rollback test"))
                .when(jokeService).changeStatusInternal(anyLong(), eq("opublikowany"));

        HttpResponse<String> publishResp = client.postJson(
                "/api/publications/" + draftId + "/publish",
                "{\"link\":\"https://www.instagram.com/p/rollback\"}");

        // HTTP layer turns the uncaught RuntimeException into 5xx
        assertThat(publishResp.statusCode())
                .as("simulated failure must surface as a server error")
                .isGreaterThanOrEqualTo(500);

        // Entire transaction must have rolled back
        assertThat(publishedSnapshotRepository.count())
                .as("snapshot must NOT be persisted after rollback").isZero();
        assertThat(jokeRepository.findById(jokeId).orElseThrow().getStatus())
                .as("joke status must remain 'gotowy' after rollback").isEqualTo("gotowy");
        assertThat(publicationDraftRepository.findById(draftId).orElseThrow().getStatus())
                .as("draft status must remain DRAFT after rollback").isEqualTo("DRAFT");
    }

    // ─── publish: snapshot immutability after post-publication changes ─────────

    @Test
    void snapshotIsImmutableAfterDraftModifiedPostPublication() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Tekst zrodlowy zartu");
        long draftId = createDraft(client, jokeId);

        // Patch draft slide text before publish to distinguish draft from joke content
        client.patchJson("/api/publications/" + draftId,
                "{\"slideText\":\"Tekst planszy w momencie publikacji\"}");

        client.postJson("/api/publications/" + draftId + "/publish",
                "{\"link\":\"https://www.instagram.com/p/snap\"}");

        // Verify snapshot captured draft content (not raw joke content)
        PublishedSnapshot snap = publishedSnapshotRepository
                .findByPublicationDraftId(draftId).orElseThrow();
        assertThat(snap.getSlideTextSnapshot())
                .as("snapshot must capture draft slide text, not raw joke content")
                .isEqualTo("Tekst planszy w momencie publikacji");
        assertThat(snap.getMechanism()).isEqualTo("UNKNOWN");

        // Force-modify the draft's slide_text directly in SQL, bypassing Hibernate
        jdbc.update("UPDATE publication_draft SET slide_text = 'Zmodyfikowany tekst po publikacji' "
                + "WHERE id = ?", draftId);

        // Re-read snapshot — it must still reflect the original content
        PublishedSnapshot snapAfter = publishedSnapshotRepository
                .findByPublicationDraftId(draftId).orElseThrow();
        assertThat(snapAfter.getSlideTextSnapshot())
                .as("snapshot must be unchanged after post-publication draft modification")
                .isEqualTo("Tekst planszy w momencie publikacji");
    }

    // ─── publish: already published draft returns 409 ─────────────────────────

    @Test
    void publishAlreadyPublishedDraftReturns409() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Zart do podwojnej publikacji");
        long draftId = createDraft(client, jokeId);
        client.postJson("/api/publications/" + draftId + "/publish",
                "{\"link\":\"https://www.instagram.com/p/first\"}");

        HttpResponse<String> secondResp = client.postJson(
                "/api/publications/" + draftId + "/publish",
                "{\"link\":\"https://www.instagram.com/p/second\"}");

        assertThat(secondResp.statusCode()).isEqualTo(409);
    }

    // ─── publish: tags snapshot format (comma-separated, alphabetical) ────────

    @Test
    void publishSnapshotsTagsAlphabeticallySorted() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Zart z tagami");

        // Add tags out of alphabetical order to prove the snapshot sorts them,
        // not just preserves insertion order.
        HttpResponse<String> currentJokeResp = client.get("/api/jokes/" + jokeId);
        long versionAfterGotowy = ((Number) JsonPath.read(currentJokeResp.body(), "$.version")).longValue();
        HttpResponse<String> firstTagResp = client.postJson("/api/jokes/" + jokeId + "/tags",
                "{\"name\":\"polityka\",\"version\":" + versionAfterGotowy + "}");
        assertThat(firstTagResp.statusCode()).isEqualTo(200);
        long versionAfterFirstTag = ((Number) JsonPath.read(firstTagResp.body(), "$.version")).longValue();
        HttpResponse<String> secondTagResp = client.postJson("/api/jokes/" + jokeId + "/tags",
                "{\"name\":\"humor\",\"version\":" + versionAfterFirstTag + "}");
        assertThat(secondTagResp.statusCode()).isEqualTo(200);

        long draftId = createDraft(client, jokeId);
        HttpResponse<String> publishResp = client.postJson(
                "/api/publications/" + draftId + "/publish",
                "{\"link\":\"https://www.instagram.com/p/tags-example\"}");

        assertThat(publishResp.statusCode()).isEqualTo(201);
        assertThat((String) JsonPath.read(publishResp.body(), "$.tagsSnapshot"))
                .as("tags must be comma-separated and alphabetically sorted regardless of insertion order")
                .isEqualTo("humor,polityka");
    }

    // ─── patch: rejected once the draft is published ──────────────────────────

    @Test
    void patchIsRejectedAfterPublication() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJokeInGotowy(client, "Zart niezmienny po publikacji");
        long draftId = createDraft(client, jokeId);
        HttpResponse<String> publishResp = client.postJson(
                "/api/publications/" + draftId + "/publish",
                "{\"link\":\"https://www.instagram.com/p/immutable\"}");
        assertThat(publishResp.statusCode()).isEqualTo(201);

        HttpResponse<String> patchResp = client.patchJson("/api/publications/" + draftId,
                "{\"slideText\":\"Probuje zmienic po publikacji\"}");

        assertThat(patchResp.statusCode())
                .as("editing a PUBLISHED draft must be rejected")
                .isEqualTo(409);
        assertThat(patchResp.headers().firstValue("Content-Type").orElse(""))
                .contains("application/problem+json");
    }

    // ─── schedule view: inclusive date-range boundaries ────────────────────────

    @Test
    void scheduleViewIncludesPublicationsExactlyOnRangeBoundaries() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeOnFrom = createJokeInGotowy(client, "Zart na dolnej granicy");
        long draftOnFrom = createDraft(client, jokeOnFrom);
        client.putJson("/api/publications/" + draftOnFrom + "/schedule",
                "{\"scheduledDate\":\"2027-05-01\"}");

        long jokeOnTo = createJokeInGotowy(client, "Zart na gornej granicy");
        long draftOnTo = createDraft(client, jokeOnTo);
        client.putJson("/api/publications/" + draftOnTo + "/schedule",
                "{\"scheduledDate\":\"2027-05-31\"}");

        HttpResponse<String> rangeResp = client.get(
                "/api/publications/schedule?from=2027-05-01&to=2027-05-31");
        assertThat(rangeResp.statusCode()).isEqualTo(200);
        List<Object> items = JsonPath.read(rangeResp.body(), "$[*]");
        assertThat(items)
                .as("both boundary dates (from and to) must be included, not just the interior")
                .hasSize(2);
        List<Long> ids = JsonPath.<List<Number>>read(rangeResp.body(), "$[*].id").stream()
                .map(Number::longValue).toList();
        assertThat(ids).containsExactlyInAnyOrder(draftOnFrom, draftOnTo);
    }
}
