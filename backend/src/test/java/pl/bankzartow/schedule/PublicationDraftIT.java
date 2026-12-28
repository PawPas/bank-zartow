package pl.bankzartow.schedule;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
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
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.joke.JokeVersionRepository;
import pl.bankzartow.joke.PunchlineRepository;

/**
 * Integration tests for publication draft creation and editing (T-141, Epik 2/C1).
 * Verifies that a draft is an independent copy of the joke content, that editing
 * the draft never touches the source joke, and that multiple drafts per joke work.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class PublicationDraftIT {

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
        publicationDraftRepository.deleteAll();
        jokeVersionRepository.deleteAll();
        punchlineRepository.deleteAll();
        jokeRepository.deleteAll();
    }

    private ScheduleTestClient authenticatedClient() throws Exception {
        ScheduleTestClient client = new ScheduleTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }

    private long createJoke(ScheduleTestClient client, String content) throws Exception {
        HttpResponse<String> resp = client.postJson("/api/jokes",
                "{\"content\":\"" + content + "\"}");
        assertThat(resp.statusCode()).isEqualTo(201);
        return ((Number) JsonPath.read(resp.body(), "$.id")).longValue();
    }

    private long createDraft(ScheduleTestClient client, long jokeId, String template) throws Exception {
        HttpResponse<String> resp = client.postJson("/api/jokes/" + jokeId + "/publications",
                "{\"template\":\"" + template + "\"}");
        assertThat(resp.statusCode()).isEqualTo(201);
        return ((Number) JsonPath.read(resp.body(), "$.id")).longValue();
    }

    // ─── creation copies current joke content ─────────────────────────────────

    @Test
    void createsPublicationDraftCopyingCurrentJokeContent() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJoke(client, "Żart do opublikowania");

        HttpResponse<String> resp = client.postJson("/api/jokes/" + jokeId + "/publications",
                "{\"template\":\"SINGLE_SLIDE\"}");

        assertThat(resp.statusCode()).isEqualTo(201);
        assertThat((String) JsonPath.read(resp.body(), "$.slideText"))
                .as("slideText must equal the joke content at creation time")
                .isEqualTo("Żart do opublikowania");
        assertThat((String) JsonPath.read(resp.body(), "$.template")).isEqualTo("SINGLE_SLIDE");
        assertThat((String) JsonPath.read(resp.body(), "$.status")).isEqualTo("DRAFT");
        assertThat(((Number) JsonPath.read(resp.body(), "$.jokeId")).longValue()).isEqualTo(jokeId);
    }

    // ─── editing draft does not touch the source joke ─────────────────────────

    @Test
    void patchingDraftDoesNotModifyJoke() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJoke(client, "Oryginalny żart");
        long draftId = createDraft(client, jokeId, "SINGLE_SLIDE");

        HttpResponse<String> patchResp = client.patchJson("/api/publications/" + draftId,
                "{\"slideText\":\"Zmieniony tekst planszy\",\"caption\":\"Nowy podpis\"}");
        assertThat(patchResp.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(patchResp.body(), "$.slideText"))
                .isEqualTo("Zmieniony tekst planszy");
        assertThat((String) JsonPath.read(patchResp.body(), "$.caption"))
                .isEqualTo("Nowy podpis");

        HttpResponse<String> jokeResp = client.get("/api/jokes/" + jokeId);
        assertThat(jokeResp.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(jokeResp.body(), "$.content"))
                .as("joke content must remain unchanged after draft edit")
                .isEqualTo("Oryginalny żart");
    }

    // ─── later edits to the source joke never change an already-created draft ─

    @Test
    void laterJokeContentChangeDoesNotAffectExistingDraft() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJoke(client, "Tekst w momencie utworzenia szkicu");
        long draftId = createDraft(client, jokeId, "SINGLE_SLIDE");

        // Fetch the joke's current optimistic-lock version before mutating it.
        HttpResponse<String> beforeResp = client.get("/api/jokes/" + jokeId);
        long version = ((Number) JsonPath.read(beforeResp.body(), "$.version")).longValue();

        HttpResponse<String> updateResp = client.putJson("/api/jokes/" + jokeId,
                "{\"content\":\"Tekst zmieniony PO utworzeniu szkicu\",\"version\":" + version + "}");
        assertThat(updateResp.statusCode()).isEqualTo(200);

        HttpResponse<String> draftResp = client.get("/api/jokes/" + jokeId + "/publications");
        assertThat(draftResp.statusCode()).isEqualTo(200);
        List<Object> drafts = JsonPath.read(draftResp.body(), "$[*]");
        assertThat(drafts).hasSize(1);
        assertThat((String) JsonPath.read(draftResp.body(), "$[0].slideText"))
                .as("draft created before the joke edit must keep the original text")
                .isEqualTo("Tekst w momencie utworzenia szkicu");
        assertThat(((Number) JsonPath.read(draftResp.body(), "$[0].id")).longValue())
                .isEqualTo(draftId);
    }

    // ─── multiple drafts per joke ──────────────────────────────────────────────

    @Test
    void multiplePublicationDraftsPerJoke() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJoke(client, "Żart do wielu szkiców");

        createDraft(client, jokeId, "SINGLE_SLIDE");
        createDraft(client, jokeId, "CAROUSEL");

        HttpResponse<String> listResp = client.get("/api/jokes/" + jokeId + "/publications");
        assertThat(listResp.statusCode()).isEqualTo(200);
        List<Object> drafts = JsonPath.read(listResp.body(), "$[*]");
        assertThat(drafts)
                .as("both drafts for the same joke must be returned")
                .hasSize(2);
    }

    // ─── template validation ───────────────────────────────────────────────────

    @Test
    void invalidTemplateReturns400() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJoke(client, "Żart");

        HttpResponse<String> resp = client.postJson("/api/jokes/" + jokeId + "/publications",
                "{\"template\":\"NIEZNANY_SZABLON\"}");

        assertThat(resp.statusCode())
                .as("unknown template value must be rejected with 400")
                .isEqualTo(400);
    }

    // ─── 404 for missing resources ─────────────────────────────────────────────

    @Test
    void unknownJokeIdReturns404OnCreate() throws Exception {
        ScheduleTestClient client = authenticatedClient();

        HttpResponse<String> resp = client.postJson("/api/jokes/999999/publications",
                "{\"template\":\"SINGLE_SLIDE\"}");

        assertThat(resp.statusCode()).isEqualTo(404);
    }

    @Test
    void unknownDraftIdReturns404OnPatch() throws Exception {
        ScheduleTestClient client = authenticatedClient();

        HttpResponse<String> resp = client.patchJson("/api/publications/999999",
                "{\"slideText\":\"tekst\"}");

        assertThat(resp.statusCode()).isEqualTo(404);
    }

    @Test
    void unknownDraftIdReturns404OnDelete() throws Exception {
        ScheduleTestClient client = authenticatedClient();

        HttpResponse<String> resp = client.delete("/api/publications/999999");

        assertThat(resp.statusCode()).isEqualTo(404);
    }

    // ─── delete removes the draft ──────────────────────────────────────────────

    @Test
    void deleteDraftRemovesIt() throws Exception {
        ScheduleTestClient client = authenticatedClient();
        long jokeId = createJoke(client, "Żart do usunięcia szkicu");
        long draftId = createDraft(client, jokeId, "SINGLE_SLIDE");

        HttpResponse<String> deleteResp = client.delete("/api/publications/" + draftId);
        assertThat(deleteResp.statusCode()).isEqualTo(204);

        HttpResponse<String> listResp = client.get("/api/jokes/" + jokeId + "/publications");
        List<Object> remaining = JsonPath.read(listResp.body(), "$[*]");
        assertThat(remaining)
                .as("list must be empty after the only draft is deleted")
                .isEmpty();
    }

    // ─── note on delete-blocked-for-non-DRAFT test ────────────────────────────
    // The DB CHECK constraint on status (V26, CHECK status IN ('DRAFT')) prevents
    // inserting rows with non-DRAFT status, so the IT test for "DELETE blocked for
    // non-DRAFT" cannot be run against a live DB without bypassing the constraint.
    // The service guard (PublicationDraftService#delete) is in place and covers
    // this path. T-145 will introduce additional statuses and can add this IT then.
}
