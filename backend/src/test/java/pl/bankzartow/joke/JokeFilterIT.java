package pl.bankzartow.joke;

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

/**
 * Integration tests for the combined status/tag filters and pagination on
 * {@code GET /api/jokes} (task T-017). Uses the real HTTP stack and
 * Testcontainers PostgreSQL.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class JokeFilterIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private JokeTagRepository jokeTagRepository;

    @Autowired
    private TagRepository tagRepository;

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
        jokeTagRepository.deleteAll();
        tagRepository.deleteAll();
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

    private long getVersion(JokeHttpClient http, long jokeId) throws Exception {
        HttpResponse<String> resp = http.get("/api/jokes/" + jokeId);
        assertThat(resp.statusCode()).isEqualTo(200);
        return ((Number) JsonPath.read(resp.body(), "$.version")).longValue();
    }

    private void setStatus(JokeHttpClient http, long jokeId, String status, long version) throws Exception {
        HttpResponse<String> resp = http.patchJson("/api/jokes/" + jokeId + "/status",
                "{\"status\":\"" + status + "\",\"version\":" + version + "}");
        assertThat(resp.statusCode()).isEqualTo(200);
    }

    private void addTag(JokeHttpClient http, long jokeId, String tagName, long version) throws Exception {
        HttpResponse<String> resp = http.postJson("/api/jokes/" + jokeId + "/tags",
                "{\"name\":\"" + tagName + "\",\"version\":" + version + "}");
        assertThat(resp.statusCode()).isEqualTo(200);
    }

    @Test
    void filterByStatusReturnsOnlyMatchingJokes() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long joke1 = createJoke(http, "Żart pomysł A");
        long joke2 = createJoke(http, "Żart gotowy");
        long joke3 = createJoke(http, "Żart pomysł B");
        setStatus(http, joke2, "gotowy", getVersion(http, joke2));

        HttpResponse<String> response = http.get("/api/jokes?status=gotowy");

        assertThat(response.statusCode()).isEqualTo(200);
        List<String> contents = JsonPath.read(response.body(), "$.items[*].content");
        assertThat(contents)
                .as("only the gotowy joke is returned")
                .containsExactly("Żart gotowy");
        long total = ((Number) JsonPath.read(response.body(), "$.totalElements")).longValue();
        assertThat(total).isEqualTo(1);
    }

    @Test
    void filterByTagReturnsOnlyJokesWithThatTag() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeWithTag = createJoke(http, "Żart z tagiem");
        createJoke(http, "Żart bez tagu");
        addTag(http, jokeWithTag, "absurd", getVersion(http, jokeWithTag));

        HttpResponse<String> response = http.get("/api/jokes?tag=absurd");

        assertThat(response.statusCode()).isEqualTo(200);
        List<String> contents = JsonPath.read(response.body(), "$.items[*].content");
        assertThat(contents)
                .as("only the joke with the 'absurd' tag is returned")
                .containsExactly("Żart z tagiem");
    }

    @Test
    void filterByTagNormalizesInputBeforeMatching() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Żart absurdowy");
        addTag(http, jokeId, "absurd", getVersion(http, jokeId));

        // "ABSURD " (uppercased with trailing space) must match the same tag
        HttpResponse<String> response = http.get("/api/jokes?tag=ABSURD%20");

        assertThat(response.statusCode()).isEqualTo(200);
        List<String> contents = JsonPath.read(response.body(), "$.items[*].content");
        assertThat(contents)
                .as("'ABSURD ' normalises to 'absurd' and matches the stored tag")
                .containsExactly("Żart absurdowy");
    }

    @Test
    void filterByBothStatusAndTagWorksAsAnd() throws Exception {
        JokeHttpClient http = authenticatedClient();
        // joke1: pomysl + absurd  → matches AND(pomysl, absurd)
        long joke1 = createJoke(http, "Pomysł absurdalny");
        addTag(http, joke1, "absurd", getVersion(http, joke1));
        // joke2: gotowy + absurd  → status doesn't match
        long joke2 = createJoke(http, "Gotowy absurdalny");
        addTag(http, joke2, "absurd", getVersion(http, joke2));
        setStatus(http, joke2, "gotowy", getVersion(http, joke2));
        // joke3: pomysl, no tag  → tag doesn't match
        createJoke(http, "Pomysł bez tagu");

        HttpResponse<String> response = http.get("/api/jokes?status=pomysl&tag=absurd");

        assertThat(response.statusCode()).isEqualTo(200);
        List<String> contents = JsonPath.read(response.body(), "$.items[*].content");
        assertThat(contents)
                .as("only the joke that satisfies both status=pomysl AND tag=absurd")
                .containsExactly("Pomysł absurdalny");
    }

    @Test
    void noFiltersReturnsAllJokesNewestFirst() throws Exception {
        JokeHttpClient http = authenticatedClient();
        createJoke(http, "Najstarszy");
        createJoke(http, "Środkowy");
        createJoke(http, "Najnowszy");

        HttpResponse<String> response = http.get("/api/jokes");

        assertThat(response.statusCode()).isEqualTo(200);
        List<String> contents = JsonPath.read(response.body(), "$.items[*].content");
        assertThat(contents)
                .as("all jokes, newest first")
                .containsExactly("Najnowszy", "Środkowy", "Najstarszy");
        long total = ((Number) JsonPath.read(response.body(), "$.totalElements")).longValue();
        assertThat(total).isEqualTo(3);
    }

    @Test
    void paginationSplitsResultsIntoPages() throws Exception {
        JokeHttpClient http = authenticatedClient();
        for (int i = 1; i <= 3; i++) {
            createJoke(http, "Żart " + i);
        }

        HttpResponse<String> page0 = http.get("/api/jokes?page=0&size=2");
        HttpResponse<String> page1 = http.get("/api/jokes?page=1&size=2");

        assertThat(page0.statusCode()).isEqualTo(200);
        List<String> page0Items = JsonPath.read(page0.body(), "$.items[*].content");
        assertThat(page0Items).hasSize(2);
        long total0 = ((Number) JsonPath.read(page0.body(), "$.totalElements")).longValue();
        assertThat(total0).isEqualTo(3);

        assertThat(page1.statusCode()).isEqualTo(200);
        List<String> page1Items = JsonPath.read(page1.body(), "$.items[*].content");
        assertThat(page1Items).hasSize(1);
        long total1 = ((Number) JsonPath.read(page1.body(), "$.totalElements")).longValue();
        assertThat(total1).isEqualTo(3);

        // No overlap between pages
        assertThat(page0Items).doesNotContainAnyElementsOf(page1Items);
    }

    @Test
    void sizeAboveCapIsCappedNotRejected() throws Exception {
        JokeHttpClient http = authenticatedClient();
        createJoke(http, "Jeden żart");

        HttpResponse<String> response = http.get("/api/jokes?size=200");

        assertThat(response.statusCode())
                .as("size above cap must be accepted (capped to 100), not rejected")
                .isEqualTo(200);
        int actualSize = (int) ((Number) JsonPath.read(response.body(), "$.size")).longValue();
        assertThat(actualSize)
                .as("returned size is capped at 100")
                .isEqualTo(100);
    }

    @Test
    void unknownStatusFilterReturnsEmptyResultNotError() throws Exception {
        JokeHttpClient http = authenticatedClient();
        createJoke(http, "Jakiś żart");

        HttpResponse<String> response = http.get("/api/jokes?status=nieznany_status");

        assertThat(response.statusCode())
                .as("unknown status filter returns 200 with empty items, not 400")
                .isEqualTo(200);
        List<?> items = JsonPath.read(response.body(), "$.items");
        assertThat(items).isEmpty();
    }
}
