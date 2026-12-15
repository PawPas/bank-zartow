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
import pl.bankzartow.arena.CandidateOrigin;
import pl.bankzartow.arena.CandidateWriteService;
import pl.bankzartow.arena.JokeCandidate;
import pl.bankzartow.arena.JokeCandidateRepository;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;

/**
 * Integration tests for T-039: saving a punchline/joke to the bank links to the
 * correct JokeCandidate without creating duplicates.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class BankSaveCandidateLinkIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private PunchlineRepository punchlineRepository;

    @Autowired
    private JokeCandidateRepository candidateRepository;

    @Autowired
    private CandidateWriteService candidateWriteService;

    @Autowired
    private LoginTokenService tokenService;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        AuthTestFixtures.registerMagicLinkProperties(registry);
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @BeforeEach
    void clearData() {
        punchlineRepository.deleteAll();
        candidateRepository.deleteAll();
        jokeRepository.deleteAll();
    }

    private JokeHttpClient authenticatedClient() throws Exception {
        JokeHttpClient http = new JokeHttpClient(port);
        http.loginViaMagicLink(tokenService.issue().token());
        return http;
    }

    private long getJokeVersion(JokeHttpClient http, long jokeId) throws Exception {
        HttpResponse<String> resp = http.get("/api/jokes/" + jokeId);
        assertThat(resp.statusCode()).isEqualTo(200);
        return ((Number) JsonPath.read(resp.body(), "$.version")).longValue();
    }

    private HttpResponse<String> addPunchline(JokeHttpClient http, long jokeId,
                                               String content, long version) throws Exception {
        String body = "{\"content\":\"" + content + "\",\"version\":" + version + "}";
        return http.postJson("/api/jokes/" + jokeId + "/punchlines", body);
    }

    @Test
    void aiProposalSavedToBankReusesCandidateFromSse() throws Exception {
        // Simulate SSE: pre-persist an AI_GENERATED candidate as the SSE controller would.
        // CandidatePersistenceIT covers the real SSE→candidate chain; here we test
        // the bank-save→candidate-reuse path using the same saveOrFind call.
        String jokeContent = "Zart do puent bez podzialu";
        String punchlineText = "Wariant puenty z SSE";
        Joke joke = jokeRepository.save(new Joke(jokeContent, Instant.now()));
        JokeCandidate aiCandidate = candidateWriteService.saveOrFind(
                AuthTestFixtures.EMAIL, joke.getId(), jokeContent, punchlineText, null, null);
        long preSavedCandidateId = aiCandidate.getId();

        // Save that same proposal text as a punchline to the bank.
        JokeHttpClient http = authenticatedClient();
        long v0 = getJokeVersion(http, joke.getId());
        HttpResponse<String> addResp = addPunchline(http, joke.getId(), punchlineText, v0);
        assertThat(addResp.statusCode()).isEqualTo(201);

        // No duplicate candidate must have been created.
        List<JokeCandidate> candidates = candidateRepository.findByOwnerUserId(AuthTestFixtures.EMAIL);
        assertThat(candidates)
                .as("saving an AI proposal to the bank must not create a second candidate")
                .hasSize(1);
        assertThat(candidates.get(0).getId())
                .as("the existing AI_GENERATED candidate must be reused (candidateId from SSE)")
                .isEqualTo(preSavedCandidateId);
    }

    @Test
    void manualPunchlineCreatesCandidateUserCreated() throws Exception {
        Joke joke = jokeRepository.save(new Joke("Zart do recznej puenty", Instant.now()));
        JokeHttpClient http = authenticatedClient();
        long v0 = getJokeVersion(http, joke.getId());

        HttpResponse<String> addResp = addPunchline(http, joke.getId(), "Reczna puenta", v0);

        assertThat(addResp.statusCode()).isEqualTo(201);
        List<JokeCandidate> candidates = candidateRepository.findByOwnerUserId(AuthTestFixtures.EMAIL);
        assertThat(candidates)
                .as("manual punchline must create exactly one new candidate")
                .hasSize(1);
        assertThat(candidates.get(0).getOrigin())
                .as("manually added punchline creates a USER_CREATED candidate")
                .isEqualTo(CandidateOrigin.USER_CREATED);
        assertThat(candidates.get(0).getContentHash())
                .as("USER_CREATED candidate has no content hash (not deduplication-eligible)")
                .isNull();
    }

    @Test
    void manualJokeCreateCreatesCandidateUserCreated() throws Exception {
        JokeHttpClient http = authenticatedClient();

        HttpResponse<String> resp = http.postJson("/api/jokes", "{\"content\":\"Reczny zart\"}");

        assertThat(resp.statusCode()).isEqualTo(201);
        List<JokeCandidate> candidates = candidateRepository.findByOwnerUserId(AuthTestFixtures.EMAIL);
        assertThat(candidates)
                .as("manual joke creation must create exactly one candidate")
                .hasSize(1);
        assertThat(candidates.get(0).getOrigin())
                .as("manually created joke produces a USER_CREATED candidate")
                .isEqualTo(CandidateOrigin.USER_CREATED);
    }

    @Test
    void editingJokeContentDoesNotChangeExistingCandidates() throws Exception {
        Joke joke = jokeRepository.save(new Joke("Oryginalny zart", Instant.now()));
        JokeHttpClient http = authenticatedClient();
        long v0 = getJokeVersion(http, joke.getId());
        addPunchline(http, joke.getId(), "Puenta przed edycja", v0);
        JokeCandidate candidateBefore = candidateRepository.findByOwnerUserId(AuthTestFixtures.EMAIL).get(0);

        // Edit the joke content.
        long v1 = getJokeVersion(http, joke.getId());
        HttpResponse<String> editResp = http.putJson("/api/jokes/" + joke.getId(),
                "{\"content\":\"Nowa tresc zartua\",\"version\":" + v1 + "}");
        assertThat(editResp.statusCode()).isEqualTo(200);

        // The candidate created for the punchline must remain unchanged (snapshot frozen).
        List<JokeCandidate> candidates = candidateRepository.findByOwnerUserId(AuthTestFixtures.EMAIL);
        assertThat(candidates).as("candidate count must not change after joke edit").hasSize(1);
        JokeCandidate candidateAfter = candidates.get(0);
        assertThat(candidateAfter.getId()).isEqualTo(candidateBefore.getId());
        assertThat(candidateAfter.getSetup())
                .as("existing candidate setup is frozen at creation time")
                .isEqualTo(candidateBefore.getSetup());
        assertThat(candidateAfter.getPunchline())
                .as("existing candidate punchline is frozen at creation time")
                .isEqualTo(candidateBefore.getPunchline());
    }

    @Test
    void deletingPunchlineDoesNotDeleteCandidate() throws Exception {
        Joke joke = jokeRepository.save(new Joke("Zart z puenta do usuniecia", Instant.now()));
        JokeHttpClient http = authenticatedClient();
        long v0 = getJokeVersion(http, joke.getId());
        HttpResponse<String> addResp = addPunchline(http, joke.getId(), "Puenta ktora zostanie usunieta", v0);
        assertThat(addResp.statusCode()).isEqualTo(201);
        long punchlineId = ((Number) JsonPath.read(addResp.body(), "$.punchlines[0].id")).longValue();
        long candidateId = candidateRepository.findByOwnerUserId(AuthTestFixtures.EMAIL).get(0).getId();

        // Delete the punchline.
        long v1 = ((Number) JsonPath.read(addResp.body(), "$.version")).longValue();
        HttpResponse<String> deleteResp = http.delete(
                "/api/jokes/" + joke.getId() + "/punchlines/" + punchlineId, String.valueOf(v1));
        assertThat(deleteResp.statusCode()).isEqualTo(200);
        assertThat((List<?>) JsonPath.read(deleteResp.body(), "$.punchlines")).isEmpty();

        // The JokeCandidate must survive — Arena history is independent of the bank.
        assertThat(candidateRepository.findById(candidateId))
                .as("JokeCandidate must not be deleted when punchline is removed from bank")
                .isPresent();
        assertThat(candidateRepository.findByOwnerUserId(AuthTestFixtures.EMAIL))
                .as("candidate count must not change after punchline deletion")
                .hasSize(1);
    }
}
