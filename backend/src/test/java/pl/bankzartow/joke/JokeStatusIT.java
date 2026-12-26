package pl.bankzartow.joke;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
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
 * Behavioural coverage for joke status (task T-015). Tests the PATCH endpoint,
 * default status after creation, all four valid transitions, the 400 for unknown
 * statuses and the 409 for stale versions — against a real HTTP stack and
 * Testcontainers PostgreSQL. Security is exercised for real (D-ML5).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class JokeStatusIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository repository;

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
    void clearJokes() {
        repository.deleteAll();
    }

    private JokeHttpClient authenticatedClient() throws Exception {
        JokeHttpClient http = new JokeHttpClient(port);
        http.loginViaMagicLink(tokenService.issue().token());
        return http;
    }

    private long createJoke(JokeHttpClient http, String content) throws Exception {
        HttpResponse<String> created =
                http.postJson("/api/jokes", "{\"content\":\"" + content + "\"}");
        assertThat(created.statusCode()).isEqualTo(201);
        return ((Number) JsonPath.read(created.body(), "$.id")).longValue();
    }

    private long getVersion(JokeHttpClient http, long jokeId) throws Exception {
        HttpResponse<String> response = http.get("/api/jokes/" + jokeId);
        assertThat(response.statusCode()).isEqualTo(200);
        return ((Number) JsonPath.read(response.body(), "$.version")).longValue();
    }

    @Test
    void newlyCreatedJokeHasDefaultStatusPomysl() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "Żart testowy");

        HttpResponse<String> response = http.get("/api/jokes/" + id);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(response.body(), "$.status")).isEqualTo("pomysl");
    }

    @Test
    void statusIsIncludedInJokeList() throws Exception {
        JokeHttpClient http = authenticatedClient();
        createJoke(http, "Żart na liście");

        HttpResponse<String> response = http.get("/api/jokes");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(response.body(), "$.items[0].status")).isEqualTo("pomysl");
    }

    @Test
    void patchChangesStatusToDoPoprawy() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "Żart do poprawy");
        long version = getVersion(http, id);

        HttpResponse<String> response = http.patchJson(
                "/api/jokes/" + id + "/status",
                "{\"status\":\"do_poprawy\",\"version\":" + version + "}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(response.body(), "$.status")).isEqualTo("do_poprawy");
    }

    @Test
    void patchChangesStatusToGotowy() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "Żart gotowy");
        long version = getVersion(http, id);

        HttpResponse<String> response = http.patchJson(
                "/api/jokes/" + id + "/status",
                "{\"status\":\"gotowy\",\"version\":" + version + "}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(response.body(), "$.status")).isEqualTo("gotowy");
    }

    @Test
    void patchChangesStatusToOpublikowany() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "Żart do opublikowania");
        long version = getVersion(http, id);

        HttpResponse<String> response = http.patchJson(
                "/api/jokes/" + id + "/status",
                "{\"status\":\"opublikowany\",\"version\":" + version + "}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(response.body(), "$.status")).isEqualTo("opublikowany");
    }

    @Test
    void patchAllowsArbitraryTransitionBackwardFromGoTowyToPomysl() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "Żart cofnięty");
        long version = getVersion(http, id);

        // First advance to gotowy
        HttpResponse<String> first = http.patchJson(
                "/api/jokes/" + id + "/status",
                "{\"status\":\"gotowy\",\"version\":" + version + "}");
        assertThat(first.statusCode()).isEqualTo(200);
        long bumpedVersion = ((Number) JsonPath.read(first.body(), "$.version")).longValue();

        // Then go back to pomysl — arbitrary transitions are allowed
        HttpResponse<String> second = http.patchJson(
                "/api/jokes/" + id + "/status",
                "{\"status\":\"pomysl\",\"version\":" + bumpedVersion + "}");

        assertThat(second.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(second.body(), "$.status")).isEqualTo("pomysl");
    }

    @Test
    void unknownStatusReturns400ProblemDetailWithNoStateChange() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "Żart z błędnym statusem");
        long version = getVersion(http, id);

        HttpResponse<String> response = http.patchJson(
                "/api/jokes/" + id + "/status",
                "{\"status\":\"nieznany\",\"version\":" + version + "}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.headers().firstValue("Content-Type").orElse(""))
                .contains("application/problem+json");
        assertThat(((Number) JsonPath.read(response.body(), "$.status")).intValue()).isEqualTo(400);

        // Status must remain unchanged
        String currentStatus = JsonPath.read(http.get("/api/jokes/" + id).body(), "$.status");
        assertThat(currentStatus).isEqualTo("pomysl");
    }

    @Test
    void staleVersionReturns409ProblemDetailWithNoStateChange() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "Żart z konfliktem wersji");
        long version = getVersion(http, id);

        HttpResponse<String> response = http.patchJson(
                "/api/jokes/" + id + "/status",
                "{\"status\":\"gotowy\",\"version\":" + (version - 1) + "}");

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(response.headers().firstValue("Content-Type").orElse(""))
                .contains("application/problem+json");

        // Status must remain unchanged
        String currentStatus = JsonPath.read(http.get("/api/jokes/" + id).body(), "$.status");
        assertThat(currentStatus).isEqualTo("pomysl");
    }
}
