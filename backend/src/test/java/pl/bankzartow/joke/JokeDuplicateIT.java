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
 * Behavioural integration tests for POST /api/jokes/{id}/duplicate (task T-119).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class JokeDuplicateIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private JokeTagRepository jokeTagRepository;

    @Autowired
    private TagRepository tagRepository;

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

    private void addTag(JokeHttpClient http, long jokeId, String tagName, long version) throws Exception {
        HttpResponse<String> resp = http.postJson(
                "/api/jokes/" + jokeId + "/tags",
                "{\"name\":\"" + tagName + "\",\"version\":" + version + "}");
        assertThat(resp.statusCode()).isEqualTo(200);
    }

    private long getVersion(JokeHttpClient http, long jokeId) throws Exception {
        HttpResponse<String> resp = http.get("/api/jokes/" + jokeId);
        assertThat(resp.statusCode()).isEqualTo(200);
        return ((Number) JsonPath.read(resp.body(), "$.version")).longValue();
    }

    @Test
    void duplicateCreatesNewJokeWithOwnIdAndSameContent() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long sourceId = createJoke(http, "Treść oryginalnego żartu");

        HttpResponse<String> resp = http.postJson("/api/jokes/" + sourceId + "/duplicate", "{}");

        assertThat(resp.statusCode()).isEqualTo(201);
        long duplicateId = ((Number) JsonPath.read(resp.body(), "$.id")).longValue();
        assertThat(duplicateId).isNotEqualTo(sourceId);
        assertThat((String) JsonPath.read(resp.body(), "$.content")).isEqualTo("Treść oryginalnego żartu");
    }

    @Test
    void duplicateAlwaysHasStatusPomyslRegardlessOfSource() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long sourceId = createJoke(http, "Żart gotowy do publikacji");
        long sourceVersion = getVersion(http, sourceId);
        // Promote source to a non-pomysl status.
        http.patchJson("/api/jokes/" + sourceId + "/status",
                "{\"status\":\"gotowy\",\"version\":" + sourceVersion + "}");

        HttpResponse<String> resp = http.postJson("/api/jokes/" + sourceId + "/duplicate", "{}");

        assertThat(resp.statusCode()).isEqualTo(201);
        assertThat((String) JsonPath.read(resp.body(), "$.status")).isEqualTo("pomysl");
    }

    @Test
    void duplicateCopiesTagsFromSource() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long sourceId = createJoke(http, "Żart z tagami");
        long v0 = getVersion(http, sourceId);
        addTag(http, sourceId, "humor", v0);
        long v1 = getVersion(http, sourceId);
        addTag(http, sourceId, "absurd", v1);

        HttpResponse<String> resp = http.postJson("/api/jokes/" + sourceId + "/duplicate", "{}");

        assertThat(resp.statusCode()).isEqualTo(201);
        List<String> dupTags = JsonPath.read(resp.body(), "$.tags");
        assertThat(dupTags).containsExactlyInAnyOrder("absurd", "humor");
    }

    @Test
    void duplicateHasNoPunchlines() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long sourceId = createJoke(http, "Żart z puentami");
        long sourceVersion = getVersion(http, sourceId);
        // Add a punchline to the source.
        http.postJson("/api/jokes/" + sourceId + "/punchlines",
                "{\"content\":\"Puenta alternatywna\",\"version\":" + sourceVersion + "}");

        HttpResponse<String> resp = http.postJson("/api/jokes/" + sourceId + "/duplicate", "{}");

        assertThat(resp.statusCode()).isEqualTo(201);
        List<?> punchlines = JsonPath.read(resp.body(), "$.punchlines");
        assertThat(punchlines).isEmpty();
    }

    @Test
    void sourceIsUntouchedAfterDuplicate() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long sourceId = createJoke(http, "Niezmieniony oryginał");
        long v0 = getVersion(http, sourceId);
        addTag(http, sourceId, "oryginalny", v0);
        long vBeforeDuplicate = getVersion(http, sourceId);

        http.postJson("/api/jokes/" + sourceId + "/duplicate", "{}");

        HttpResponse<String> sourceResp = http.get("/api/jokes/" + sourceId);
        assertThat(sourceResp.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(sourceResp.body(), "$.content")).isEqualTo("Niezmieniony oryginał");
        assertThat(((Number) JsonPath.read(sourceResp.body(), "$.version")).longValue()).isEqualTo(vBeforeDuplicate);
        List<String> sourceTags = JsonPath.read(sourceResp.body(), "$.tags");
        assertThat(sourceTags).containsExactly("oryginalny");
    }

    @Test
    void duplicateOfNonExistentJokeReturns404() throws Exception {
        JokeHttpClient http = authenticatedClient();

        HttpResponse<String> resp = http.postJson("/api/jokes/99999/duplicate", "{}");

        assertThat(resp.statusCode()).isEqualTo(404);
    }
}
