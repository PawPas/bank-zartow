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
 * Integration tests for the optional joke split (task T-027): PATCH /split,
 * DELETE /split, D-27-1 (PUT clears split), D-27-3 (code points).
 * SSE-related split tests live in {@code pl.bankzartow.post.JokeSplitSseIT}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class JokeSplitIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private PunchlineRepository punchlineRepository;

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

    private long getVersion(JokeHttpClient http, long id) throws Exception {
        HttpResponse<String> resp = http.get("/api/jokes/" + id);
        assertThat(resp.statusCode()).isEqualTo(200);
        return ((Number) JsonPath.read(resp.body(), "$.version")).longValue();
    }

    private static void assertProblemDetail(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type").orElse(""))
                .contains("application/problem+json");
        assertThat(((Number) JsonPath.read(response.body(), "$.status")).intValue())
                .isEqualTo(status);
    }

    @Test
    void setSplitBoundaryAndReturnsUpdatedDetail() throws Exception {
        JokeHttpClient http = authenticatedClient();
        // "Wstep\\nPuenta" in JSON → stored as "Wstep\nPuenta" (13 ASCII code points).
        // punchlineStart=6 is valid (1 ≤ 6 < 13).
        long id = createJoke(http, "Wstep\\nPuenta");
        long v0 = getVersion(http, id);

        HttpResponse<String> resp = http.patchJson("/api/jokes/" + id + "/split",
                "{\"punchlineStart\":6,\"version\":" + v0 + "}");

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat(((Number) JsonPath.read(resp.body(), "$.punchlineStart")).intValue())
                .isEqualTo(6);
        long vAfter = ((Number) JsonPath.read(resp.body(), "$.version")).longValue();
        assertThat(vAfter).as("setting split bumps version").isGreaterThan(v0);

        // Confirm via GET
        HttpResponse<String> get = http.get("/api/jokes/" + id);
        assertThat(((Number) JsonPath.read(get.body(), "$.punchlineStart")).intValue()).isEqualTo(6);
        assertThat(((Number) JsonPath.read(get.body(), "$.version")).longValue()).isEqualTo(vAfter);
    }

    @Test
    void rejectsSplitOffsetAtZero() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "ZartZOfszemZero");
        long v0 = getVersion(http, id);

        HttpResponse<String> resp = http.patchJson("/api/jokes/" + id + "/split",
                "{\"punchlineStart\":0,\"version\":" + v0 + "}");

        assertProblemDetail(resp, 400);
        // State unchanged — cast to Object to avoid assertThat ambiguity
        Object punchlineStart = JsonPath.read(http.get("/api/jokes/" + id).body(), "$.punchlineStart");
        assertThat(punchlineStart).isNull();
    }

    @Test
    void rejectsSplitOffsetAtOrBeyondContentLength() throws Exception {
        JokeHttpClient http = authenticatedClient();
        // "Zart" = 4 code points; punchlineStart=4 (== length) must be rejected
        long id = createJoke(http, "Zart");
        long v0 = getVersion(http, id);

        HttpResponse<String> respEqual = http.patchJson("/api/jokes/" + id + "/split",
                "{\"punchlineStart\":4,\"version\":" + v0 + "}");
        assertProblemDetail(respEqual, 400);

        HttpResponse<String> respBeyond = http.patchJson("/api/jokes/" + id + "/split",
                "{\"punchlineStart\":99,\"version\":" + v0 + "}");
        assertProblemDetail(respBeyond, 400);

        Object punchlineStart = JsonPath.read(http.get("/api/jokes/" + id).body(), "$.punchlineStart");
        assertThat(punchlineStart).isNull();
    }

    @Test
    void rejectsSplitWithVersionConflict() throws Exception {
        // Start with an already-set split so the 409 also proves the existing offset
        // is preserved (not null→null, but 5→still 5).
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "WstepPuenta");
        long v0 = getVersion(http, id);
        // Set split to punchlineStart=5 → v1
        http.patchJson("/api/jokes/" + id + "/split",
                "{\"punchlineStart\":5,\"version\":" + v0 + "}");
        long v1 = getVersion(http, id);

        // Try to change split with stale v0
        HttpResponse<String> resp = http.patchJson("/api/jokes/" + id + "/split",
                "{\"punchlineStart\":3,\"version\":" + v0 + "}");

        assertProblemDetail(resp, 409);
        // Existing offset and version must be unchanged by the rejected request
        HttpResponse<String> get = http.get("/api/jokes/" + id);
        assertThat(((Number) JsonPath.read(get.body(), "$.punchlineStart")).intValue())
                .as("stale PATCH must not change punchlineStart").isEqualTo(5);
        assertThat(((Number) JsonPath.read(get.body(), "$.version")).longValue())
                .as("stale PATCH must not change version").isEqualTo(v1);
    }

    @Test
    void rejectsClearSplitWithVersionConflict() throws Exception {
        // Start with an already-set split so the 409 also proves the existing offset
        // is preserved on a stale DELETE (not null→null, but 5→still 5).
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "WstepPuenta");
        long v0 = getVersion(http, id);
        // Set split to punchlineStart=5 → v1
        http.patchJson("/api/jokes/" + id + "/split",
                "{\"punchlineStart\":5,\"version\":" + v0 + "}");
        long v1 = getVersion(http, id);

        // Try to clear split with stale v0
        HttpResponse<String> resp = http.deleteJson("/api/jokes/" + id + "/split",
                "{\"version\":" + v0 + "}");

        assertProblemDetail(resp, 409);
        // Existing offset and version must be unchanged by the rejected request
        HttpResponse<String> get = http.get("/api/jokes/" + id);
        assertThat(((Number) JsonPath.read(get.body(), "$.punchlineStart")).intValue())
                .as("stale DELETE must not clear punchlineStart").isEqualTo(5);
        assertThat(((Number) JsonPath.read(get.body(), "$.version")).longValue())
                .as("stale DELETE must not change version").isEqualTo(v1);
    }

    @Test
    void clearsSplitExplicitly() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "WstepPuenta");
        long v0 = getVersion(http, id);
        http.patchJson("/api/jokes/" + id + "/split",
                "{\"punchlineStart\":5,\"version\":" + v0 + "}");
        long v1 = getVersion(http, id);

        // Add a punchline to verify selectedAlternative is not changed
        http.postJson("/api/jokes/" + id + "/punchlines",
                "{\"content\":\"Alternatywna puenta\",\"version\":" + v1 + "}");
        long v2 = getVersion(http, id);

        HttpResponse<String> resp = http.deleteJson("/api/jokes/" + id + "/split",
                "{\"version\":" + v2 + "}");

        assertThat(resp.statusCode()).isEqualTo(200);
        Object punchlineStartAfter = JsonPath.read(resp.body(), "$.punchlineStart");
        assertThat(punchlineStartAfter).as("punchlineStart is null after clear").isNull();
        long vAfter = ((Number) JsonPath.read(resp.body(), "$.version")).longValue();
        assertThat(vAfter).as("clearing split bumps version").isGreaterThan(v2);
        // selectedAlternative not touched: punchline still present and selected
        List<Boolean> selected = JsonPath.read(resp.body(), "$.punchlines[*].selected");
        assertThat(selected).contains(true);

        // Confirm via GET
        Object punchlineStartGet = JsonPath.read(http.get("/api/jokes/" + id).body(), "$.punchlineStart");
        assertThat(punchlineStartGet).isNull();
    }

    @Test
    void clearsSplitOnContentEdit() throws Exception {
        // D-27-1: PUT /api/jokes/{id} atomically clears punchlineStart
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "WstepPuenta");
        long v0 = getVersion(http, id);
        http.patchJson("/api/jokes/" + id + "/split",
                "{\"punchlineStart\":5,\"version\":" + v0 + "}");
        long v1 = getVersion(http, id);
        assertThat(((Number) JsonPath.read(http.get("/api/jokes/" + id).body(), "$.punchlineStart"))
                .intValue()).isEqualTo(5);

        HttpResponse<String> putResp = http.putJson("/api/jokes/" + id,
                "{\"content\":\"Nowa tresc\",\"version\":" + v1 + "}");

        assertThat(putResp.statusCode()).isEqualTo(200);
        Object punchlineStartAfterPut = JsonPath.read(putResp.body(), "$.punchlineStart");
        assertThat(punchlineStartAfterPut)
                .as("PUT clears punchlineStart atomically (D-27-1)")
                .isNull();
        // Confirm via GET
        Object punchlineStartGet = JsonPath.read(http.get("/api/jokes/" + id).body(), "$.punchlineStart");
        assertThat(punchlineStartGet).isNull();
    }

    @Test
    void existingDataNullSafe() throws Exception {
        // Legacy rows (NULL punchline_start) must work with all endpoints
        Joke joke = jokeRepository.save(new Joke("Stary zart", Instant.now()));
        JokeHttpClient http = authenticatedClient();

        HttpResponse<String> list = http.get("/api/jokes");
        assertThat(list.statusCode()).isEqualTo(200);

        HttpResponse<String> detail = http.get("/api/jokes/" + joke.getId());
        assertThat(detail.statusCode()).isEqualTo(200);
        Object punchlineStartDetail = JsonPath.read(detail.body(), "$.punchlineStart");
        assertThat(punchlineStartDetail).as("legacy row: punchlineStart is null").isNull();

        HttpResponse<String> put = http.putJson("/api/jokes/" + joke.getId(),
                "{\"content\":\"Zaktualizowany\",\"version\":0}");
        assertThat(put.statusCode()).isEqualTo(200);
        Object punchlineStartPut = JsonPath.read(put.body(), "$.punchlineStart");
        assertThat(punchlineStartPut).isNull();
    }

    @Test
    void setSplitRequiresCsrf() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "WstepPuenta");
        long v0 = getVersion(http, id);

        HttpResponse<String> resp = http.patchJsonWithoutCsrf("/api/jokes/" + id + "/split",
                "{\"punchlineStart\":5,\"version\":" + v0 + "}");

        assertThat(resp.statusCode()).isEqualTo(403);
        // State unchanged
        Object punchlineStart = JsonPath.read(http.get("/api/jokes/" + id).body(), "$.punchlineStart");
        assertThat(punchlineStart).isNull();
    }

    @Test
    void clearSplitRequiresCsrf() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "WstepPuenta");
        long v0 = getVersion(http, id);
        http.patchJson("/api/jokes/" + id + "/split",
                "{\"punchlineStart\":5,\"version\":" + v0 + "}");
        long v1 = getVersion(http, id);

        HttpResponse<String> resp = http.deleteJsonWithoutCsrf("/api/jokes/" + id + "/split",
                "{\"version\":" + v1 + "}");

        assertThat(resp.statusCode()).isEqualTo(403);
        // Split is still set
        assertThat(((Number) JsonPath.read(http.get("/api/jokes/" + id).body(), "$.punchlineStart"))
                .intValue()).isEqualTo(5);
    }

    @Test
    void setSplitReturns404ForUnknownJoke() throws Exception {
        JokeHttpClient http = authenticatedClient();

        HttpResponse<String> resp = http.patchJson("/api/jokes/999999/split",
                "{\"punchlineStart\":5,\"version\":0}");

        assertProblemDetail(resp, 404);
    }

    @Test
    void clearSplitReturns404ForUnknownJoke() throws Exception {
        JokeHttpClient http = authenticatedClient();

        HttpResponse<String> resp = http.deleteJson("/api/jokes/999999/split",
                "{\"version\":0}");

        assertProblemDetail(resp, 404);
    }
}
