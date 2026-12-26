package pl.bankzartow.joke;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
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
 * Behavioural integration tests for joke tags (task T-016), against the real
 * HTTP stack and a Testcontainers PostgreSQL.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class TagIT {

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
        HttpResponse<String> created = http.postJson("/api/jokes", "{\"content\":\"" + content + "\"}");
        assertThat(created.statusCode()).isEqualTo(201);
        return ((Number) JsonPath.read(created.body(), "$.id")).longValue();
    }

    private long getJokeVersion(JokeHttpClient http, long jokeId) throws Exception {
        HttpResponse<String> resp = http.get("/api/jokes/" + jokeId);
        assertThat(resp.statusCode()).isEqualTo(200);
        return ((Number) JsonPath.read(resp.body(), "$.version")).longValue();
    }

    private HttpResponse<String> addTag(JokeHttpClient http, long jokeId, String name, long version)
            throws Exception {
        String body = "{\"name\":\"" + name + "\",\"version\":" + version + "}";
        return http.postJson("/api/jokes/" + jokeId + "/tags", body);
    }

    private HttpResponse<String> removeTag(JokeHttpClient http, long jokeId, String name, long version)
            throws Exception {
        String encoded = URLEncoder.encode(name, StandardCharsets.UTF_8);
        return http.delete("/api/jokes/" + jokeId + "/tags/" + encoded, String.valueOf(version));
    }

    private static void assertProblemDetail(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type").orElse(""))
                .as("errors must use the ProblemDetail media type (CONVENTIONS.md)")
                .contains("application/problem+json");
        assertThat(((Number) JsonPath.read(response.body(), "$.status")).intValue())
                .isEqualTo(status);
    }

    @Test
    void normalisationDeduplicatesTagAcrossDifferentInputForms() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Żart tagowy");
        long v0 = getJokeVersion(http, jokeId);

        HttpResponse<String> resp1 = addTag(http, jokeId, "Absurd", v0);
        assertThat(resp1.statusCode()).isEqualTo(200);
        long tagId1 = tagRepository.findByName("absurd").orElseThrow().getId();

        // Remove it so we can add again with a different spelling
        long v1 = ((Number) JsonPath.read(resp1.body(), "$.version")).longValue();
        removeTag(http, jokeId, "absurd", v1);
        long v2 = getJokeVersion(http, jokeId);

        HttpResponse<String> resp2 = addTag(http, jokeId, "absurd ", v2);
        assertThat(resp2.statusCode()).isEqualTo(200);
        long tagId2 = tagRepository.findByName("absurd").orElseThrow().getId();
        assertThat(tagId2).as("\"absurd \" normalises to same Tag row as \"Absurd\"").isEqualTo(tagId1);

        long v3 = ((Number) JsonPath.read(resp2.body(), "$.version")).longValue();
        removeTag(http, jokeId, "absurd", v3);
        long v4 = getJokeVersion(http, jokeId);

        HttpResponse<String> resp3 = addTag(http, jokeId, " ABSURD", v4);
        assertThat(resp3.statusCode()).isEqualTo(200);
        long tagId3 = tagRepository.findByName("absurd").orElseThrow().getId();
        assertThat(tagId3).as("\" ABSURD\" normalises to same Tag row as \"Absurd\"").isEqualTo(tagId1);
    }

    @Test
    void idempotentReAddDoesNotCreateDuplicate() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Żart idempotentny");
        long v0 = getJokeVersion(http, jokeId);

        // Add "absurd" once
        HttpResponse<String> resp1 = addTag(http, jokeId, "absurd", v0);
        assertThat(resp1.statusCode()).isEqualTo(200);
        long v1 = ((Number) JsonPath.read(resp1.body(), "$.version")).longValue();

        // Add same tag again — idempotent
        HttpResponse<String> resp2 = addTag(http, jokeId, "absurd", v1);
        assertThat(resp2.statusCode()).isEqualTo(200);

        long count = jokeTagRepository.findAll().stream()
                .filter(jt -> jt.getJokeId().equals(jokeId))
                .count();
        assertThat(count).as("re-adding the same tag must not create a second joke_tag row").isEqualTo(1);

        // The returned tag list must still have exactly one entry
        List<String> tags = JsonPath.read(resp2.body(), "$.tags");
        assertThat(tags).containsExactly("absurd");
    }

    @Test
    void jokeCanHaveMultipleTags() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Żart wielotagowy");
        long v0 = getJokeVersion(http, jokeId);

        HttpResponse<String> r1 = addTag(http, jokeId, "absurd", v0);
        long v1 = ((Number) JsonPath.read(r1.body(), "$.version")).longValue();
        HttpResponse<String> r2 = addTag(http, jokeId, "gra słów", v1);
        long v2 = ((Number) JsonPath.read(r2.body(), "$.version")).longValue();
        HttpResponse<String> r3 = addTag(http, jokeId, "limeryk", v2);

        assertThat(r3.statusCode()).isEqualTo(200);
        List<String> tags = JsonPath.read(r3.body(), "$.tags");
        // Tags are sorted alphabetically
        assertThat(tags).containsExactly("absurd", "gra słów", "limeryk");
    }

    @Test
    void sameTagSharedBetweenTwoJokesHasSameTagId() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeA = createJoke(http, "Żart A");
        long jokeB = createJoke(http, "Żart B");
        long vA = getJokeVersion(http, jokeA);
        long vB = getJokeVersion(http, jokeB);

        addTag(http, jokeA, "absurd", vA);
        addTag(http, jokeB, "absurd", vB);

        List<Tag> tags = tagRepository.findAll();
        List<Tag> absurdTags = tags.stream().filter(t -> "absurd".equals(t.getName())).toList();
        assertThat(absurdTags).as("only one global Tag row for 'absurd'").hasSize(1);

        long tagId = absurdTags.get(0).getId();
        List<JokeTag> jokeTags = jokeTagRepository.findAll();
        assertThat(jokeTags).as("both jokes have a joke_tag row for the shared tag")
                .extracting(JokeTag::getTagId)
                .containsOnly(tagId);
    }

    @Test
    void removingTagFromOneJokeDoesNotAffectOtherJoke() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeA = createJoke(http, "Żart A");
        long jokeB = createJoke(http, "Żart B");
        long vA = getJokeVersion(http, jokeA);
        long vB = getJokeVersion(http, jokeB);

        HttpResponse<String> addedToA = addTag(http, jokeA, "absurd", vA);
        addTag(http, jokeB, "absurd", vB);

        long vAAfterAdd = ((Number) JsonPath.read(addedToA.body(), "$.version")).longValue();
        HttpResponse<String> removeResp = removeTag(http, jokeA, "absurd", vAAfterAdd);
        assertThat(removeResp.statusCode()).isEqualTo(200);

        // Joke A no longer has the tag
        List<String> tagsA = JsonPath.read(removeResp.body(), "$.tags");
        assertThat(tagsA).as("tag removed from joke A").isEmpty();

        // The global tag and joke B's association are untouched
        assertThat(tagRepository.findByName("absurd")).isPresent();
        HttpResponse<String> jokeB_detail = http.get("/api/jokes/" + jokeB);
        List<String> tagsB = JsonPath.read(jokeB_detail.body(), "$.tags");
        assertThat(tagsB).as("joke B still has the tag").containsExactly("absurd");
    }

    @Test
    void staleVersionOnAddTagGets409() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Żart");
        long v0 = getJokeVersion(http, jokeId);
        // Bump version via adding a different tag
        addTag(http, jokeId, "absurd", v0);

        // Now try to add with stale v0
        HttpResponse<String> resp = addTag(http, jokeId, "limeryk", v0);

        assertProblemDetail(resp, 409);
        // Only one tag must exist (the one added successfully)
        HttpResponse<String> detail = http.get("/api/jokes/" + jokeId);
        List<String> tags = JsonPath.read(detail.body(), "$.tags");
        assertThat(tags).as("stale add must not add another tag").containsExactly("absurd");
    }

    @Test
    void staleVersionOnRemoveTagGets409() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Żart");
        long v0 = getJokeVersion(http, jokeId);
        HttpResponse<String> addResp = addTag(http, jokeId, "absurd", v0);
        long v1 = ((Number) JsonPath.read(addResp.body(), "$.version")).longValue();
        // Bump version via adding another tag
        addTag(http, jokeId, "limeryk", v1);

        // Try to remove using stale v1
        HttpResponse<String> resp = removeTag(http, jokeId, "absurd", v1);

        assertProblemDetail(resp, 409);
        // Both tags must still be present
        HttpResponse<String> detail = http.get("/api/jokes/" + jokeId);
        List<String> tags = JsonPath.read(detail.body(), "$.tags");
        assertThat(tags).as("stale remove must not remove the tag").contains("absurd");
    }

    @Test
    void addTagRequiresSession() throws Exception {
        JokeHttpClient owner = authenticatedClient();
        long jokeId = createJoke(owner, "Prywatny");
        long v0 = getJokeVersion(owner, jokeId);

        JokeHttpClient anonymous = new JokeHttpClient(port);
        anonymous.get("/api/auth/session");
        assertThat(anonymous.postJson("/api/jokes/" + jokeId + "/tags",
                "{\"name\":\"absurd\",\"version\":" + v0 + "}").statusCode()).isEqualTo(401);
    }

    @Test
    void removeTagRequiresSession() throws Exception {
        JokeHttpClient owner = authenticatedClient();
        long jokeId = createJoke(owner, "Prywatny");
        long v0 = getJokeVersion(owner, jokeId);
        HttpResponse<String> addResp = addTag(owner, jokeId, "absurd", v0);
        long v1 = ((Number) JsonPath.read(addResp.body(), "$.version")).longValue();

        JokeHttpClient anonymous = new JokeHttpClient(port);
        anonymous.get("/api/auth/session");
        assertThat(anonymous.delete("/api/jokes/" + jokeId + "/tags/absurd",
                String.valueOf(v1)).statusCode()).isEqualTo(401);
    }
}
