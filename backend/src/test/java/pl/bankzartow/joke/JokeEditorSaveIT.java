package pl.bankzartow.joke;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.time.Instant;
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
 * Integration tests for PUT /api/jokes/{id}/editor — the two-field editor
 * endpoint (task T-028). Verifies atomic save of intro+ending, version
 * conflict handling, and lossless round-trip including Unicode and CRLF.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class JokeEditorSaveIT {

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

    private HttpResponse<String> putEditor(JokeHttpClient http, long id,
            String intro, String ending, long version) throws Exception {
        String body = String.format(
                "{\"intro\":\"%s\",\"ending\":\"%s\",\"version\":%d}",
                intro.replace("\"", "\\\""), ending.replace("\"", "\\\""), version);
        return http.putJson("/api/jokes/" + id + "/editor", body);
    }

    @Test
    void savesIntroAndEndingAtomically() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "WstepPuenta");
        long v0 = getVersion(http, id);

        HttpResponse<String> resp = putEditor(http, id, "Wstep", "Puenta", v0);

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(resp.body(), "$.content")).isEqualTo("WstepPuenta");
        // intro = "Wstep" = 5 code points
        assertThat(((Number) JsonPath.read(resp.body(), "$.punchlineStart")).intValue()).isEqualTo(5);
        long vAfter = ((Number) JsonPath.read(resp.body(), "$.version")).longValue();
        assertThat(vAfter).as("editor save bumps version").isGreaterThan(v0);

        // Confirm via GET
        HttpResponse<String> get = http.get("/api/jokes/" + id);
        assertThat((String) JsonPath.read(get.body(), "$.content")).isEqualTo("WstepPuenta");
        assertThat(((Number) JsonPath.read(get.body(), "$.punchlineStart")).intValue()).isEqualTo(5);
        assertThat(((Number) JsonPath.read(get.body(), "$.version")).longValue()).isEqualTo(vAfter);
    }

    @Test
    void emptyEndingClearsSplit() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "WstepPuenta");
        long v0 = getVersion(http, id);
        // First set a split
        putEditor(http, id, "Wstep", "Puenta", v0);
        long v1 = getVersion(http, id);

        // Now save with empty ending
        HttpResponse<String> resp = putEditor(http, id, "WstepPuenta", "", v1);

        assertThat(resp.statusCode()).isEqualTo(200);
        Object punchlineStart = JsonPath.read(resp.body(), "$.punchlineStart");
        assertThat(punchlineStart).as("empty ending clears punchlineStart").isNull();
        assertThat((String) JsonPath.read(resp.body(), "$.content")).isEqualTo("WstepPuenta");

        // Confirm via GET
        Object punchlineStartGet = JsonPath.read(http.get("/api/jokes/" + id).body(), "$.punchlineStart");
        assertThat(punchlineStartGet).isNull();
    }

    @Test
    void rejectsVersionConflict() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "WstepPuenta");
        long v0 = getVersion(http, id);
        // Bump version
        putEditor(http, id, "Wstep", "Puenta", v0);
        long v1 = getVersion(http, id);

        // Try to save with stale v0
        HttpResponse<String> resp = putEditor(http, id, "NowaTresc", "", v0);

        assertProblemDetail(resp, 409);
        // State unchanged
        HttpResponse<String> get = http.get("/api/jokes/" + id);
        assertThat((String) JsonPath.read(get.body(), "$.content")).isEqualTo("WstepPuenta");
        assertThat(((Number) JsonPath.read(get.body(), "$.version")).longValue()).isEqualTo(v1);
        assertThat(((Number) JsonPath.read(get.body(), "$.punchlineStart")).intValue()).isEqualTo(5);
    }

    @Test
    void noEditRoundtripPreservesExactContent() throws Exception {
        // Create a split joke, load its fields, save unchanged — exact round-trip.
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "WstepPuenta");
        long v0 = getVersion(http, id);
        putEditor(http, id, "Wstep", "Puenta", v0);
        long v1 = getVersion(http, id);

        // Save back the same fields (no edit)
        HttpResponse<String> resp = putEditor(http, id, "Wstep", "Puenta", v1);

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(resp.body(), "$.content")).isEqualTo("WstepPuenta");
        assertThat(((Number) JsonPath.read(resp.body(), "$.punchlineStart")).intValue()).isEqualTo(5);
    }

    @Test
    void unicodeAndCRLFExact() throws Exception {
        // "🎉abc" — emoji U+1F389 is 2 UTF-16 code units, 1 code point.
        // intro = "🎉" (1 code point), ending = "abc" (3 code points).
        // JSON escape: 🎉 for U+1F389.
        JokeHttpClient http = authenticatedClient();
        // Create with the full content first (intro+ending without split)
        String introJson = "\\uD83C\\uDF89";   // JSON-escaped 🎉
        String endingJson = "abc";
        long id = createJoke(http, introJson + endingJson);
        long v0 = getVersion(http, id);

        // Load the actual stored content to build our request
        String storedContent = JsonPath.read(http.get("/api/jokes/" + id).body(), "$.content");
        // storedContent = "🎉abc"; intro = first char (emoji), ending = "abc"
        String intro = storedContent.substring(0, 2); // 2 UTF-16 units for emoji
        String ending = storedContent.substring(2);

        // We need to send the actual Unicode characters in the JSON body
        String bodyWithUnicode = "{\"intro\":\"" + introJson + "\",\"ending\":\"" + endingJson + "\",\"version\":" + v0 + "}";
        HttpResponse<String> resp = http.putJson("/api/jokes/" + id + "/editor", bodyWithUnicode);

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(resp.body(), "$.content")).isEqualTo(storedContent);
        // intro "🎉" = 1 code point → punchlineStart = 1
        assertThat(((Number) JsonPath.read(resp.body(), "$.punchlineStart")).intValue()).isEqualTo(1);
    }

    @Test
    void rejectsBlankIntro() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "ZartZBlankimWstepem");
        long v0 = getVersion(http, id);

        HttpResponse<String> resp = putEditor(http, id, "   ", "Puenta", v0);

        assertProblemDetail(resp, 400);
        // State unchanged
        HttpResponse<String> get = http.get("/api/jokes/" + id);
        assertThat((String) JsonPath.read(get.body(), "$.content")).isEqualTo("ZartZBlankimWstepem");
        assertThat(((Number) JsonPath.read(get.body(), "$.version")).longValue()).isEqualTo(v0);
    }

    @Test
    void requiresCsrf() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "WstepPuenta");
        long v0 = getVersion(http, id);

        String body = "{\"intro\":\"Wstep\",\"ending\":\"Puenta\",\"version\":" + v0 + "}";
        HttpResponse<String> resp = http.putJsonWithoutCsrf("/api/jokes/" + id + "/editor", body);

        assertThat(resp.statusCode()).isEqualTo(403);
        Object punchlineStart = JsonPath.read(http.get("/api/jokes/" + id).body(), "$.punchlineStart");
        assertThat(punchlineStart).isNull();
    }

    @Test
    void returns404ForUnknownJoke() throws Exception {
        JokeHttpClient http = authenticatedClient();

        HttpResponse<String> resp = http.putJson("/api/jokes/999999/editor",
                "{\"intro\":\"x\",\"ending\":\"\",\"version\":0}");

        assertProblemDetail(resp, 404);
    }

    @Test
    void selectedAlternativeUnchangedAfterEditorSave() throws Exception {
        // Editor save must not touch selectedAlternative.
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "WstepPuenta");
        long v0 = getVersion(http, id);
        // Add a punchline so there is a selectedAlternative
        HttpResponse<String> addResp = http.postJson("/api/jokes/" + id + "/punchlines",
                "{\"content\":\"Alternatywa\",\"version\":" + v0 + "}");
        assertThat(addResp.statusCode()).isEqualTo(201);
        long v1 = getVersion(http, id);

        HttpResponse<String> resp = putEditor(http, id, "Wstep", "Puenta", v1);

        assertThat(resp.statusCode()).isEqualTo(200);
        // Punchline still present and selected
        java.util.List<Boolean> selected = JsonPath.read(resp.body(), "$.punchlines[*].selected");
        assertThat(selected).contains(true);
    }

    @Test
    void legacyUnsplitJokeRoundtrip() throws Exception {
        // A joke without punchline_start (legacy) round-trips correctly through the editor.
        Joke joke = jokeRepository.save(new Joke("Stary zart", Instant.now()));
        JokeHttpClient http = authenticatedClient();
        long v0 = joke.getVersion();

        // Simulate no-edit save: intro = full content, ending = ""
        HttpResponse<String> resp = http.putJson("/api/jokes/" + joke.getId() + "/editor",
                "{\"intro\":\"Stary zart\",\"ending\":\"\",\"version\":" + v0 + "}");

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(resp.body(), "$.content")).isEqualTo("Stary zart");
        Object punchlineStart = JsonPath.read(resp.body(), "$.punchlineStart");
        assertThat(punchlineStart).isNull();
    }

    @Test
    void crlfAndWhitespaceLosslessRoundtrip() throws Exception {
        // intro: 2 leading spaces + "Wiersz1" + CRLF + "Wiersz2" + 2 trailing spaces = 20 code points
        // ending: 2 leading spaces + "Puenta" + CRLF + 2 trailing spaces = 12 code points
        // Backend must store and return content with exact bytes — no normalization, no trim.
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "Tresc");
        long v0 = getVersion(http, id);

        // \r and \n in JSON escape sequences (\\r and \\n in Java string literal).
        String introJson = "  Wiersz1\\r\\nWiersz2  ";
        String endingJson = "  Puenta\\r\\n  ";
        String saveBody = "{\"intro\":\"" + introJson + "\",\"ending\":\"" + endingJson + "\",\"version\":" + v0 + "}";
        HttpResponse<String> saveResp = http.putJson("/api/jokes/" + id + "/editor", saveBody);
        assertThat(saveResp.statusCode()).isEqualTo(200);

        // Expected values with actual CR+LF characters (Java \r = CR, \n = LF).
        String expectedIntro = "  Wiersz1\r\nWiersz2  ";   // 20 chars = 20 code points (all ASCII)
        String expectedEnding = "  Puenta\r\n  ";           // 12 chars
        String expectedContent = expectedIntro + expectedEnding;
        int expectedPunchlineStart = 20;

        // Verify via GET that content and boundary are stored exactly.
        HttpResponse<String> getResp = http.get("/api/jokes/" + id);
        assertThat((String) JsonPath.read(getResp.body(), "$.content")).isEqualTo(expectedContent);
        assertThat(((Number) JsonPath.read(getResp.body(), "$.punchlineStart")).intValue())
                .isEqualTo(expectedPunchlineStart);

        // No-edit round-trip: same body, bumped version — exact content and boundary preserved.
        long v1 = ((Number) JsonPath.read(saveResp.body(), "$.version")).longValue();
        String noEditBody = "{\"intro\":\"" + introJson + "\",\"ending\":\"" + endingJson + "\",\"version\":" + v1 + "}";
        HttpResponse<String> noEditResp = http.putJson("/api/jokes/" + id + "/editor", noEditBody);
        assertThat(noEditResp.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(noEditResp.body(), "$.content")).isEqualTo(expectedContent);
        assertThat(((Number) JsonPath.read(noEditResp.body(), "$.punchlineStart")).intValue())
                .isEqualTo(expectedPunchlineStart);
    }
}
