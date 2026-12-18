package pl.bankzartow.post;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import pl.bankzartow.arena.ArenaMode;
import pl.bankzartow.arena.ComparisonResult;
import pl.bankzartow.arena.EvaluationPair;
import pl.bankzartow.arena.EvaluationSetService;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

@Component
@Profile("eval")
class EvalHarnessRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(EvalHarnessRunner.class);

    private final EvaluationSetService evaluationSetService;
    private final AnthropicProperties anthropicProperties;
    private final LlmCallTelemetryService telemetryService;
    private final LlmCallRepository llmCallRepository;

    EvalHarnessRunner(EvaluationSetService evaluationSetService,
                      AnthropicProperties anthropicProperties,
                      LlmCallTelemetryService telemetryService,
                      LlmCallRepository llmCallRepository) {
        this.evaluationSetService = evaluationSetService;
        this.anthropicProperties = anthropicProperties;
        this.telemetryService = telemetryService;
        this.llmCallRepository = llmCallRepository;
    }

    @Override
    public void run(String... args) {
        String apiKey = System.getenv("ANTHROPIC_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            System.err.println("ERROR: ANTHROPIC_API_KEY nie jest ustawiony.");
            System.exit(1);
        }

        String owner = requireEnv("EVAL_OWNER");
        String modeStr = requireEnv("EVAL_MODE");
        String scope = requireEnv("EVAL_SCOPE");

        ArenaMode arenaMode;
        try {
            arenaMode = ArenaMode.valueOf(modeStr);
        } catch (IllegalArgumentException e) {
            System.err.println("ERROR: Nieznany EVAL_MODE: '" + modeStr
                    + "'. Użyj ARENA_JOKES lub ARENA_PUNCHLINES.");
            System.exit(1);
            return;
        }

        WebClient webClient = WebClient.builder()
                .baseUrl(anthropicProperties.baseUrl())
                .build();
        LlmClient llmClient = new LlmClient(webClient, apiKey, anthropicProperties.model(),
                anthropicProperties.apiVersion(), telemetryService);
        CriticRole critic = new CriticRole(llmClient, new PromptLoader());

        List<EvaluationPair> pairs =
                evaluationSetService.readResolvedComparisons(owner, arenaMode, scope);
        if (pairs.isEmpty()) {
            System.out.println("Brak par do ewaluacji dla: owner=" + owner
                    + " mode=" + modeStr + " scope=" + scope);
            return;
        }

        System.out.printf("Znaleziono %d par. Uruchamiam ocenę...%n", pairs.size());

        Instant before = Instant.now();
        Random rng = new Random();

        int total = 0;
        int agreed = 0;
        int errors = 0;

        for (EvaluationPair pair : pairs) {
            try {
                ComparisonResult criticResult = evaluatePair(critic, pair, arenaMode, rng);
                total++;
                if (criticResult == pair.result()) {
                    agreed++;
                }
                log.debug("Para {}: właściciel={} critic={} zgodność={}",
                        pair.duelId(), pair.result(), criticResult,
                        criticResult == pair.result() ? "TAK" : "NIE");
            } catch (Exception e) {
                errors++;
                log.warn("Błąd dla pary {}: {}", pair.duelId(), e.getMessage());
            }
        }

        Instant after = Instant.now();

        List<LlmCall> calls =
                llmCallRepository.findByRoleAndCreatedAtBetween("critic", before, after);
        long totalInput = calls.stream()
                .mapToLong(c -> c.getInputTokens() == null ? 0 : c.getInputTokens())
                .sum();
        long totalOutput = calls.stream()
                .mapToLong(c -> c.getOutputTokens() == null ? 0 : c.getOutputTokens())
                .sum();

        double agreementRate = computeAgreementRate(total, agreed);

        System.out.println();
        System.out.println("=== Raport zgodności sędziego ===");
        System.out.printf("Właściciel:      %s%n", owner);
        System.out.printf("Tryb:            %s%n", arenaMode);
        System.out.printf("Zakres:          %s%n", scope);
        System.out.printf("Model:           %s%n", anthropicProperties.model());
        System.out.printf("Par ocenionych:  %d%n", total);
        if (errors > 0) {
            System.out.printf("Par z błędem:    %d (pominięte w liczniku zgodności)%n", errors);
        }
        System.out.printf("Zgodność:        %.1f%%%n", agreementRate * 100);
        System.out.printf("Zgodnych par:    %d / %d%n", agreed, total);
        System.out.printf("Tokeny wejście:  %d%n", totalInput);
        System.out.printf("Tokeny wyjście:  %d%n", totalOutput);
        System.out.printf("Tokeny łącznie:  %d%n", totalInput + totalOutput);
    }

    private static String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            System.err.println("ERROR: " + name + " nie jest ustawiony.");
            System.exit(1);
        }
        return value;
    }

    static ComparisonResult evaluatePair(CriticRole critic, EvaluationPair pair,
                                          ArenaMode arenaMode, Random rng) {
        if (arenaMode == ArenaMode.ARENA_PUNCHLINES) {
            return evaluatePunchlines(critic, pair, rng);
        } else {
            return evaluateJokes(critic, pair, rng);
        }
    }

    private static ComparisonResult evaluatePunchlines(CriticRole critic, EvaluationPair pair,
                                                        Random rng) {
        // Randomly decide which punchline occupies slot P1 to avoid position bias
        boolean originalAIsFirst = rng.nextBoolean();
        String punchP1 = originalAIsFirst ? pair.aPunchline() : pair.bPunchline();
        String punchP2 = originalAIsFirst ? pair.bPunchline() : pair.aPunchline();

        List<WriterRole.WriterProposal> proposals = List.of(
                new WriterRole.WriterProposal("P1", punchP1, "n/a", 5),
                new WriterRole.WriterProposal("P2", punchP2, "n/a", 5));

        // Both punchlines share the same setup in PUNCHLINES mode
        CriticRole.CriticResponse response = critic.evaluate(
                new AlternateEndingsRequest(pair.aSetup(), ""), proposals, null).block();

        boolean slotP1Wins = findWinnerId(response).equals("P1");
        return mapSlotResult(slotP1Wins, originalAIsFirst);
    }

    private static ComparisonResult evaluateJokes(CriticRole critic, EvaluationPair pair,
                                                   Random rng) {
        // Each joke has its own setup — evaluate each independently
        boolean originalAEvaluatedFirst = rng.nextBoolean();
        String setupFirst  = originalAEvaluatedFirst ? pair.aSetup()    : pair.bSetup();
        String punchFirst  = originalAEvaluatedFirst ? pair.aPunchline() : pair.bPunchline();
        String setupSecond = originalAEvaluatedFirst ? pair.bSetup()    : pair.aSetup();
        String punchSecond = originalAEvaluatedFirst ? pair.bPunchline() : pair.aPunchline();

        double compositeFirst  = singleProposalComposite(critic, setupFirst, punchFirst);
        double compositeSecond = singleProposalComposite(critic, setupSecond, punchSecond);

        boolean firstWins = compositeFirst >= compositeSecond;
        return mapSlotResult(firstWins, originalAEvaluatedFirst);
    }

    private static double singleProposalComposite(CriticRole critic, String setup,
                                                   String punchline) {
        CriticRole.CriticResponse response = critic.evaluate(
                new AlternateEndingsRequest(setup, ""),
                List.of(new WriterRole.WriterProposal("P1", punchline, "n/a", 5)),
                null).block();
        return response.reviews().stream()
                .filter(r -> r.id().equals("P1"))
                .mapToDouble(CriticRole.CriticReview::composite)
                .findFirst()
                .orElse(0.0);
    }

    private static String findWinnerId(CriticRole.CriticResponse response) {
        return response.reviews().stream()
                .max(Comparator.comparingDouble(CriticRole.CriticReview::composite))
                .map(CriticRole.CriticReview::id)
                .orElseThrow(() -> new IllegalStateException("Pusta odpowiedź Critica"));
    }

    /**
     * Maps slot-level result back to original A/B ordering.
     * slotAWins — true when the first-slot candidate scored higher
     * originalAIsFirst — true when original candidate A was placed in the first slot
     */
    static ComparisonResult mapSlotResult(boolean slotAWins, boolean originalAIsFirst) {
        boolean originalAWins = (slotAWins == originalAIsFirst);
        return originalAWins ? ComparisonResult.A_WINS : ComparisonResult.B_WINS;
    }

    static double computeAgreementRate(int total, int agreed) {
        if (total == 0) return 0.0;
        return (double) agreed / total;
    }
}
