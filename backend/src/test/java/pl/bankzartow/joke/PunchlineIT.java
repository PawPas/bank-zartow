package pl.bankzartow.joke;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.stream.IntStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
 * Behavioural integration tests for alternate punchlines (task T-018), against
 * the real HTTP stack and a Testcontainers PostgreSQL. The partial unique index
 * invariant is verified with a real concurrent race.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class PunchlineIT {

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
        HttpResponse<String> created = http.postJson("/api/jokes", "{\"content\":\"" + content + "\"}");
        assertThat(created.statusCode()).isEqualTo(201);
        return ((Number) JsonPath.read(created.body(), "$.id")).longValue();
    }

    private long getJokeVersion(JokeHttpClient http, long jokeId) throws Exception {
        HttpResponse<String> resp = http.get("/api/jokes/" + jokeId);
        assertThat(resp.statusCode()).isEqualTo(200);
        return ((Number) JsonPath.read(resp.body(), "$.version")).longValue();
    }

    private HttpResponse<String> addPunchline(JokeHttpClient http, long jokeId, String content, long version)
            throws Exception {
        String body = "{\"content\":\"" + content + "\",\"version\":" + version + "}";
        return http.postJson("/api/jokes/" + jokeId + "/punchlines", body);
    }

    private HttpResponse<String> selectPunchline(JokeHttpClient http, long jokeId, long punchlineId, long version)
            throws Exception {
        String body = "{\"version\":" + version + "}";
        return http.postJson("/api/jokes/" + jokeId + "/punchlines/" + punchlineId + "/select", body);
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
    void jokeWithoutAlternativesHasNoPunchlinesAndOriginalContentUnchanged() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long id = createJoke(http, "Oryginalny zart");

        HttpResponse<String> resp = http.get("/api/jokes/" + id);

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(resp.body(), "$.content"))
                .as("original content is never overwritten")
                .isEqualTo("Oryginalny zart");
        List<Object> punchlines = JsonPath.read(resp.body(), "$.punchlines");
        assertThat(punchlines).as("no alternatives → empty list").isEmpty();
    }

    @Test
    void firstPunchlineIsSelectedAutomatically() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart z puenta");
        long v0 = getJokeVersion(http, jokeId);

        HttpResponse<String> addResp = addPunchline(http, jokeId, "Puenta pierwsza", v0);

        assertThat(addResp.statusCode()).isEqualTo(201);
        List<Object> punchlines = JsonPath.read(addResp.body(), "$.punchlines");
        assertThat(punchlines).hasSize(1);
        assertThat((Boolean) JsonPath.read(addResp.body(), "$.punchlines[0].selected"))
                .as("first punchline is selected automatically")
                .isTrue();
        assertThat((String) JsonPath.read(addResp.body(), "$.content"))
                .as("original joke content is not overwritten by adding a punchline")
                .isEqualTo("Zart z puenta");
    }

    @Test
    void secondPunchlineIsNotSelected() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart");
        long v0 = getJokeVersion(http, jokeId);

        addPunchline(http, jokeId, "Pierwsza", v0);
        long v1 = getJokeVersion(http, jokeId);

        HttpResponse<String> addResp = addPunchline(http, jokeId, "Druga", v1);
        assertThat(addResp.statusCode()).isEqualTo(201);

        List<Boolean> selectedFlags = JsonPath.read(addResp.body(), "$.punchlines[*].selected");
        assertThat(selectedFlags).as("exactly one selected after two adds").containsExactlyInAnyOrder(true, false);
        // The first one remains selected; the second is not.
        assertThat((Boolean) JsonPath.read(addResp.body(), "$.punchlines[0].selected")).isTrue();
        assertThat((Boolean) JsonPath.read(addResp.body(), "$.punchlines[1].selected")).isFalse();
    }

    @Test
    void selectSwitchesSelectedPunchline() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart przełączanie");
        long v0 = getJokeVersion(http, jokeId);

        addPunchline(http, jokeId, "Puenta A", v0);
        long v1 = getJokeVersion(http, jokeId);
        HttpResponse<String> afterSecond = addPunchline(http, jokeId, "Puenta B", v1);
        long punchlineAId = ((Number) JsonPath.read(afterSecond.body(), "$.punchlines[0].id")).longValue();
        long punchlineBId = ((Number) JsonPath.read(afterSecond.body(), "$.punchlines[1].id")).longValue();

        long v2 = getJokeVersion(http, jokeId);
        HttpResponse<String> selectResp = selectPunchline(http, jokeId, punchlineBId, v2);

        assertThat(selectResp.statusCode()).isEqualTo(200);
        // After selecting B: B is selected, A is not.
        // JsonPath returns Integer (not Long) for small ids, so indexOf with a long value would
        // return -1; find each index via longValue() comparison instead.
        List<Number> ids = JsonPath.read(selectResp.body(), "$.punchlines[*].id");
        int indexA = IntStream.range(0, ids.size()).filter(i -> ids.get(i).longValue() == punchlineAId).findFirst().orElseThrow();
        int indexB = IntStream.range(0, ids.size()).filter(i -> ids.get(i).longValue() == punchlineBId).findFirst().orElseThrow();
        assertThat((Boolean) JsonPath.read(selectResp.body(), "$.punchlines[" + indexA + "].selected"))
                .as("previously selected punchline A is deselected")
                .isFalse();
        assertThat((Boolean) JsonPath.read(selectResp.body(), "$.punchlines[" + indexB + "].selected"))
                .as("newly selected punchline B is selected")
                .isTrue();
    }

    @Test
    void jokeVersionIsBumpedAfterAddingPunchline() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart wersja");
        long v0 = getJokeVersion(http, jokeId);

        HttpResponse<String> addResp = addPunchline(http, jokeId, "Puenta", v0);

        long vAfter = ((Number) JsonPath.read(addResp.body(), "$.version")).longValue();
        assertThat(vAfter).as("adding a punchline bumps the joke version").isGreaterThan(v0);
    }

    @Test
    void jokeVersionIsBumpedAfterSelectingPunchline() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart");
        long v0 = getJokeVersion(http, jokeId);
        addPunchline(http, jokeId, "A", v0);
        long v1 = getJokeVersion(http, jokeId);
        HttpResponse<String> afterB = addPunchline(http, jokeId, "B", v1);
        long punchlineBId = ((Number) JsonPath.read(afterB.body(), "$.punchlines[1].id")).longValue();
        long v2 = getJokeVersion(http, jokeId);

        HttpResponse<String> selectResp = selectPunchline(http, jokeId, punchlineBId, v2);

        long vAfter = ((Number) JsonPath.read(selectResp.body(), "$.version")).longValue();
        assertThat(vAfter).as("selecting a punchline bumps the joke version").isGreaterThan(v2);
    }

    @Test
    void staleJokeVersionOnAddGets409() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart");
        long v0 = getJokeVersion(http, jokeId);
        // First add consumes v0 and bumps the version.
        addPunchline(http, jokeId, "Pierwsza", v0);

        // Second add still sends v0, which is now stale.
        HttpResponse<String> resp = addPunchline(http, jokeId, "Druga stara wersja", v0);

        assertProblemDetail(resp, 409);
        // The first punchline must still be the only one.
        HttpResponse<String> detail = http.get("/api/jokes/" + jokeId);
        List<Object> punchlines = JsonPath.read(detail.body(), "$.punchlines");
        assertThat(punchlines).as("stale add must not add another punchline").hasSize(1);
    }

    @Test
    void staleJokeVersionOnSelectGets409() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart");
        long v0 = getJokeVersion(http, jokeId);
        addPunchline(http, jokeId, "A", v0);
        long v1 = getJokeVersion(http, jokeId);
        HttpResponse<String> afterB = addPunchline(http, jokeId, "B", v1);
        long punchlineBId = ((Number) JsonPath.read(afterB.body(), "$.punchlines[1].id")).longValue();

        // Bump version again (another add), then try to select B with the pre-add version.
        long v2 = getJokeVersion(http, jokeId);
        addPunchline(http, jokeId, "C", v2);
        // v2 is now stale (v3 is current).

        HttpResponse<String> selectResp = selectPunchline(http, jokeId, punchlineBId, v2);

        assertProblemDetail(selectResp, 409);
        // A must still be selected (no change happened).
        HttpResponse<String> detail = http.get("/api/jokes/" + jokeId);
        assertThat((Boolean) JsonPath.read(detail.body(), "$.punchlines[0].selected"))
                .as("stale select must not change the selection")
                .isTrue();
    }

    @Test
    void selectingPunchlineFromAnotherJokeGets404() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long joke1 = createJoke(http, "Zart jeden");
        long joke2 = createJoke(http, "Zart dwa");
        long v1 = getJokeVersion(http, joke1);
        long v2 = getJokeVersion(http, joke2);

        HttpResponse<String> add2 = addPunchline(http, joke2, "Puenta drugiego", v2);
        long punchlineOfJoke2 = ((Number) JsonPath.read(add2.body(), "$.punchlines[0].id")).longValue();

        // Try to select joke2's punchline via joke1's endpoint.
        HttpResponse<String> resp = selectPunchline(http, joke1, punchlineOfJoke2, v1);

        assertProblemDetail(resp, 404);
    }

    @Test
    void partialIndexEnforcesExactlyOneSelectedPerJokeUnderConcurrentFirstAdd() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Wyscig");
        long v0 = getJokeVersion(http, jokeId);

        // Both threads race to add the first punchline with the same (current) joke version.
        // One must win; the other must get 409 (either from the @Version check on the joke
        // or, if the INSERT races past it, from the unique index on the punchline table).
        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<HttpResponse<String>> first = executor.submit(() -> {
                start.await();
                return addPunchline(http, jokeId, "Puenta A", v0);
            });
            Future<HttpResponse<String>> second = executor.submit(() -> {
                start.await();
                return addPunchline(http, jokeId, "Puenta B", v0);
            });
            HttpResponse<String> respA = first.get();
            HttpResponse<String> respB = second.get();

            List<Integer> statuses = List.of(respA.statusCode(), respB.statusCode());
            assertThat(statuses)
                    .as("exactly one concurrent first-add may win; the other must conflict")
                    .containsExactlyInAnyOrder(201, 409);

            // The winning insert must be the only selected punchline in the DB.
            List<Punchline> all = punchlineRepository.findAllByJokeIdOrderByCreatedAtAscIdAsc(jokeId);
            long selectedCount = all.stream().filter(Punchline::isSelected).count();
            assertThat(selectedCount)
                    .as("partial index invariant: exactly one selected punchline per joke")
                    .isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void punchlinesCascadeWhenJokeIsDeleted() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart do usuniecia");
        long v0 = getJokeVersion(http, jokeId);
        addPunchline(http, jokeId, "Puenta", v0);
        long vAfterAdd = getJokeVersion(http, jokeId);
        assertThat(punchlineRepository.countByJokeId(jokeId)).isEqualTo(1);

        HttpResponse<String> deleteResp = http.delete("/api/jokes/" + jokeId, String.valueOf(vAfterAdd));
        assertThat(deleteResp.statusCode()).isEqualTo(204);

        assertThat(punchlineRepository.countByJokeId(jokeId))
                .as("punchlines cascade-deleted with the joke (ON DELETE CASCADE in V4__punchline.sql)")
                .isZero();
    }

    private HttpResponse<String> deletePunchline(JokeHttpClient http, long jokeId, long punchlineId, long jokeVersion)
            throws Exception {
        return http.delete("/api/jokes/" + jokeId + "/punchlines/" + punchlineId, String.valueOf(jokeVersion));
    }

    @Test
    void deletePunchlineRemovesItAndBumpsVersion() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart z puenta do usuniecia");
        long v0 = getJokeVersion(http, jokeId);
        HttpResponse<String> addResp = addPunchline(http, jokeId, "Puenta", v0);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long vAfterAdd = ((Number) JsonPath.read(addResp.body(), "$.version")).longValue();

        HttpResponse<String> deleteResp = deletePunchline(http, jokeId, punchlineId, vAfterAdd);

        assertThat(deleteResp.statusCode()).isEqualTo(200);
        List<Object> remaining = JsonPath.read(deleteResp.body(), "$.punchlines");
        assertThat(remaining).as("punchline is gone after delete").isEmpty();
        long vAfterDelete = ((Number) JsonPath.read(deleteResp.body(), "$.version")).longValue();
        assertThat(vAfterDelete).as("delete bumps the joke version").isGreaterThan(vAfterAdd);
    }

    @Test
    void deleteWithStaleJokeVersionGets409() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart");
        long v0 = getJokeVersion(http, jokeId);
        HttpResponse<String> addResp = addPunchline(http, jokeId, "Puenta", v0);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();

        // Use stale version v0 (add already bumped it).
        HttpResponse<String> resp = deletePunchline(http, jokeId, punchlineId, v0);

        assertProblemDetail(resp, 409);
        // Punchline must still be there.
        HttpResponse<String> detail = http.get("/api/jokes/" + jokeId);
        List<Object> punchlines = JsonPath.read(detail.body(), "$.punchlines");
        assertThat(punchlines).as("stale delete must not remove the punchline").hasSize(1);
    }

    @Test
    void deleteNonExistentPunchlineGets404() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart");
        long v0 = getJokeVersion(http, jokeId);

        HttpResponse<String> resp = deletePunchline(http, jokeId, 999999L, v0);

        assertProblemDetail(resp, 404);
    }

    @Test
    void deletePunchlineFromAnotherJokeGets404() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long joke1 = createJoke(http, "Zart jeden");
        long joke2 = createJoke(http, "Zart dwa");
        long v2 = getJokeVersion(http, joke2);
        HttpResponse<String> add2 = addPunchline(http, joke2, "Puenta drugiego", v2);
        long punchlineOfJoke2 = ((Number) JsonPath.read(add2.body(), "$.punchlines[0].id")).longValue();
        long v1 = getJokeVersion(http, joke1);

        // Try to delete joke2's punchline via joke1's endpoint.
        HttpResponse<String> resp = deletePunchline(http, joke1, punchlineOfJoke2, v1);

        assertProblemDetail(resp, 404);
    }

    @Test
    void deletingSelectedPunchlineLeavesNoneSelected() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart");
        long v0 = getJokeVersion(http, jokeId);
        // Add two punchlines; first is selected automatically.
        HttpResponse<String> afterFirst = addPunchline(http, jokeId, "Pierwsza", v0);
        long firstId = ((Number) JsonPath.read(afterFirst.body(), "$.punchlines[0].id")).longValue();
        long v1 = ((Number) JsonPath.read(afterFirst.body(), "$.version")).longValue();
        addPunchline(http, jokeId, "Druga", v1);
        long v2 = getJokeVersion(http, jokeId);

        // Delete the selected (first) punchline.
        HttpResponse<String> deleteResp = deletePunchline(http, jokeId, firstId, v2);

        assertThat(deleteResp.statusCode()).isEqualTo(200);
        List<Object> remaining = JsonPath.read(deleteResp.body(), "$.punchlines");
        assertThat(remaining).as("one punchline remains").hasSize(1);
        // No auto-select: the remaining punchline must not be selected.
        assertThat((Boolean) JsonPath.read(deleteResp.body(), "$.punchlines[0].selected"))
                .as("remaining punchline is not auto-selected after deletion of the selected one")
                .isFalse();
    }

    @Test
    void deleteRequiresSession() throws Exception {
        JokeHttpClient owner = authenticatedClient();
        long jokeId = createJoke(owner, "Prywatny");
        long v0 = getJokeVersion(owner, jokeId);
        HttpResponse<String> addResp = addPunchline(owner, jokeId, "Puenta", v0);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long vAfterAdd = ((Number) JsonPath.read(addResp.body(), "$.version")).longValue();

        JokeHttpClient anonymous = new JokeHttpClient(port);
        // Bootstrap the CSRF cookie so the request is CSRF-valid but unauthenticated.
        anonymous.get("/api/auth/session");
        assertThat(anonymous.delete("/api/jokes/" + jokeId + "/punchlines/" + punchlineId,
                String.valueOf(vAfterAdd)).statusCode()).isEqualTo(401);
    }

    @Test
    void addAndSelectRequireSession() throws Exception {
        JokeHttpClient owner = authenticatedClient();
        long jokeId = createJoke(owner, "Prywatny");
        long v0 = getJokeVersion(owner, jokeId);
        addPunchline(owner, jokeId, "Puenta", v0);
        long v1 = getJokeVersion(owner, jokeId);
        long punchlineId = ((Number) JsonPath.read(
                owner.get("/api/jokes/" + jokeId).body(), "$.punchlines[0].id")).longValue();

        JokeHttpClient anonymous = new JokeHttpClient(port);
        // Bootstrap the CSRF cookie so the request is CSRF-valid but unauthenticated.
        // Without this the server rejects with 403 (CSRF) before checking authentication.
        anonymous.get("/api/auth/session");
        assertThat(anonymous.postJson("/api/jokes/" + jokeId + "/punchlines",
                "{\"content\":\"Wlam\",\"version\":" + v1 + "}").statusCode()).isEqualTo(401);
        assertThat(anonymous.postJson("/api/jokes/" + jokeId + "/punchlines/" + punchlineId + "/select",
                "{\"version\":" + v1 + "}").statusCode()).isEqualTo(401);
    }

    // ─── Bulk add punchlines (T-120) ─────────────────────────────────────────

    private HttpResponse<String> bulkAddPunchlines(JokeHttpClient http, long jokeId,
            List<String> contents, long version) throws Exception {
        StringBuilder sb = new StringBuilder("{\"contents\":[");
        for (int i = 0; i < contents.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(contents.get(i).replace("\"", "\\\"")).append("\"");
        }
        sb.append("],\"version\":").append(version).append("}");
        return http.postJson("/api/jokes/" + jokeId + "/punchlines/bulk", sb.toString());
    }

    @Test
    void bulkAddCreatesAllPunchlinesInOneTransaction() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart bulk");
        long v0 = getJokeVersion(http, jokeId);

        HttpResponse<String> resp = bulkAddPunchlines(http, jokeId,
                List.of("Puenta A", "Puenta B", "Puenta C"), v0);

        assertThat(resp.statusCode()).isEqualTo(201);
        List<Object> punchlines = JsonPath.read(resp.body(), "$.punchlines");
        assertThat(punchlines).hasSize(3);
        assertThat(punchlineRepository.countByJokeId(jokeId)).isEqualTo(3);
    }

    @Test
    void bulkAddFirstPunchlineIsSelectedWhenJokeHadNone() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart bez puent");
        long v0 = getJokeVersion(http, jokeId);

        HttpResponse<String> resp = bulkAddPunchlines(http, jokeId,
                List.of("Pierwsza", "Druga"), v0);

        assertThat(resp.statusCode()).isEqualTo(201);
        assertThat((Boolean) JsonPath.read(resp.body(), "$.punchlines[0].selected"))
                .as("first in batch is selected when joke had no punchlines")
                .isTrue();
        assertThat((Boolean) JsonPath.read(resp.body(), "$.punchlines[1].selected"))
                .as("second in batch is not selected")
                .isFalse();
    }

    @Test
    void bulkAddDoesNotChangeSelectionWhenJokeAlreadyHadPunchlines() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart z istniejaca puenta");
        long v0 = getJokeVersion(http, jokeId);
        addPunchline(http, jokeId, "Istniejaca", v0);
        long v1 = getJokeVersion(http, jokeId);

        HttpResponse<String> resp = bulkAddPunchlines(http, jokeId,
                List.of("Nowa A", "Nowa B"), v1);

        assertThat(resp.statusCode()).isEqualTo(201);
        List<Object> punchlines = JsonPath.read(resp.body(), "$.punchlines");
        assertThat(punchlines).hasSize(3);
        // first (existing) is selected; bulk additions are not
        assertThat((Boolean) JsonPath.read(resp.body(), "$.punchlines[0].selected"))
                .as("original punchline remains selected")
                .isTrue();
        assertThat((Boolean) JsonPath.read(resp.body(), "$.punchlines[1].selected")).isFalse();
        assertThat((Boolean) JsonPath.read(resp.body(), "$.punchlines[2].selected")).isFalse();
    }

    @Test
    void bulkAddStaleVersionGets409AndNoRowsSaved() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart");
        long v0 = getJokeVersion(http, jokeId);
        // consume v0
        addPunchline(http, jokeId, "Istniejaca", v0);

        long countBefore = punchlineRepository.countByJokeId(jokeId);

        // send v0 which is now stale
        HttpResponse<String> resp = bulkAddPunchlines(http, jokeId,
                List.of("Nowa A", "Nowa B"), v0);

        assertProblemDetail(resp, 409);
        assertThat(punchlineRepository.countByJokeId(jokeId))
                .as("stale bulk add must not write any rows")
                .isEqualTo(countBefore);
    }

    @Test
    void bulkAddBlankContentInBatchRejectsAllAndSavesNone() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart");
        long v0 = getJokeVersion(http, jokeId);

        long countBefore = punchlineRepository.countByJokeId(jokeId);

        // second content is blank after normalization
        HttpResponse<String> resp = bulkAddPunchlines(http, jokeId,
                List.of("Dobra puenta", "   ", "Kolejna dobra"), v0);

        assertProblemDetail(resp, 400);
        assertThat(punchlineRepository.countByJokeId(jokeId))
                .as("blank content in batch must reject the whole batch — no rows saved")
                .isEqualTo(countBefore);
    }

    @Test
    void bulkAddEmptyListIsNoOpAndReturns201() throws Exception {
        JokeHttpClient http = authenticatedClient();
        long jokeId = createJoke(http, "Zart");
        long v0 = getJokeVersion(http, jokeId);
        addPunchline(http, jokeId, "Istniejaca", v0);
        long v1 = getJokeVersion(http, jokeId);
        long countBefore = punchlineRepository.countByJokeId(jokeId);

        HttpResponse<String> resp = bulkAddPunchlines(http, jokeId, List.of(), v1);

        assertThat(resp.statusCode()).isEqualTo(201);
        assertThat(punchlineRepository.countByJokeId(jokeId))
                .as("empty bulk add must not change punchline count")
                .isEqualTo(countBefore);
    }
}
