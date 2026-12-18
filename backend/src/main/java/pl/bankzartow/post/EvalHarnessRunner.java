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

import java.util.List;
import java.util.Random;
import java.util.UUID;

@Component
@Profile("eval")
class EvalHarnessRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(EvalHarnessRunner.class);

    /** Composites within this distance are treated as an exact tie, not a winner. */
    private static final double TIE_EPSILON = 1e-9;

    private final EvaluationSetService evaluationSetService;
    private final AnthropicProperties anthropicProperties;
    private final RoleLlmProperties roleLlmProperties;
    private final LlmCallTelemetryService telemetryService;
    private final LlmCallRepository llmCallRepository;
    private final LlmBudgetGuardService budgetGuardService;

    EvalHarnessRunner(EvaluationSetService evaluationSetService,
                      AnthropicProperties anthropicProperties,
                      RoleLlmProperties roleLlmProperties,
                      LlmCallTelemetryService telemetryService,
                      LlmCallRepository llmCallRepository,
                      LlmBudgetGuardService budgetGuardService) {
        this.evaluationSetService = evaluationSetService;
        this.anthropicProperties = anthropicProperties;
        this.roleLlmProperties = roleLlmProperties;
        this.telemetryService = telemetryService;
        this.llmCallRepository = llmCallRepository;
        this.budgetGuardService = budgetGuardService;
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

        // T-057: the harness shares the same monthly LLM budget as production generation.
        // Check it BEFORE spending a single token — a batch eval run is exactly the kind of
        // large, uncapped usage the budget guard exists to prevent.
        try {
            budgetGuardService.ensureWithinBudget();
        } catch (BudgetExceededException e) {
            System.err.println("ERROR: Przekroczono miesięczny limit budżetu na wywołania AI. "
                    + "Uruchomienie eval zostało zablokowane przed wywołaniem API.");
            System.exit(1);
            return;
        }

        RoleLlmProperties.RoleConfig criticConfig = roleLlmProperties.roles().get("critic");
        if (criticConfig == null) {
            System.err.println("ERROR: Brak konfiguracji app.post.roles.critic.* wymaganej przez harness.");
            System.exit(1);
            return;
        }
        WebClient webClient = WebClient.builder()
                .baseUrl(anthropicProperties.baseUrl())
                .build();
        LlmClient llmClient = new LlmClient(webClient, apiKey, criticConfig.model(),
                anthropicProperties.apiVersion(), criticConfig.timeout(), telemetryService);
        CriticRole critic = new CriticRole(llmClient, new PromptLoader());

        List<EvaluationPair> pairs =
                evaluationSetService.readResolvedComparisons(owner, arenaMode, scope);
        if (pairs.isEmpty()) {
            System.out.println("Brak par do ewaluacji dla: owner=" + owner
                    + " mode=" + modeStr + " scope=" + scope);
            return;
        }

        System.out.printf("Znaleziono %d par. Uruchamiam ocenę...%n", pairs.size());

        // Tag every LLM call made by this harness run with a dedicated generationId
        // (propagated via the same Reactor Context mechanism as production generation,
        // T-056) so token cost is attributed by run identity, not by a wall-clock window
        // that could double-count calls from an unrelated, concurrently running generation.
        String runId = "eval-" + UUID.randomUUID();
        Random rng = new Random();

        int total = 0;
        int agreed = 0;
        int ties = 0;
        int errors = 0;

        for (EvaluationPair pair : pairs) {
            try {
                ComparisonResult ownerResult = pair.result();
                CriticVerdict verdict = evaluatePair(critic, pair, arenaMode, rng, runId);
                if (verdict == CriticVerdict.TIE) {
                    ties++;
                    log.debug("Para {}: remis compositów — pominięta w liczniku zgodności",
                            pair.duelId());
                    continue;
                }
                total++;
                ComparisonResult criticResult =
                        verdict == CriticVerdict.A_WINS ? ComparisonResult.A_WINS : ComparisonResult.B_WINS;
                if (criticResult == ownerResult) {
                    agreed++;
                }
                log.debug("Para {}: właściciel={} critic={} zgodność={}",
                        pair.duelId(), ownerResult, criticResult,
                        criticResult == ownerResult ? "TAK" : "NIE");
            } catch (Exception e) {
                errors++;
                log.warn("Błąd dla pary {}: {}", pair.duelId(), e.getMessage());
            }
        }

        List<LlmCall> calls = llmCallRepository.findByGenerationId(runId);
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
        System.out.printf("Model:           %s%n", criticConfig.model());
        System.out.printf("Par ocenionych:  %d%n", total);
        if (ties > 0) {
            System.out.printf("Par z remisem:   %d (pominięte w liczniku zgodności)%n", ties);
        }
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

    /** Critic's verdict for a pair, including the exact-tie case (equal composites). */
    enum CriticVerdict { A_WINS, B_WINS, TIE }

    static CriticVerdict evaluatePair(CriticRole critic, EvaluationPair pair,
                                       ArenaMode arenaMode, Random rng, String generationId) {
        if (arenaMode == ArenaMode.ARENA_PUNCHLINES) {
            return evaluatePunchlines(critic, pair, rng, generationId);
        } else {
            return evaluateJokes(critic, pair, rng, generationId);
        }
    }

    private static CriticVerdict evaluatePunchlines(CriticRole critic, EvaluationPair pair,
                                                      Random rng, String generationId) {
        // Randomly decide which punchline occupies slot P1 to avoid position bias
        boolean originalAIsFirst = rng.nextBoolean();
        String punchP1 = originalAIsFirst ? pair.aPunchline() : pair.bPunchline();
        String punchP2 = originalAIsFirst ? pair.bPunchline() : pair.aPunchline();

        List<WriterRole.WriterProposal> proposals = List.of(
                new WriterRole.WriterProposal("P1", punchP1, "n/a", 5),
                new WriterRole.WriterProposal("P2", punchP2, "n/a", 5));

        // Both punchlines share the same setup in PUNCHLINES mode
        CriticRole.CriticResponse response = critic.evaluate(
                        new AlternateEndingsRequest(pair.aSetup(), ""), proposals, null)
                .contextWrite(ctx -> ctx.put("generationId", generationId))
                .block();

        double compositeP1 = compositeOf(response, "P1");
        double compositeP2 = compositeOf(response, "P2");
        return verdictFromComposites(compositeP1, compositeP2, originalAIsFirst);
    }

    private static CriticVerdict evaluateJokes(CriticRole critic, EvaluationPair pair,
                                                Random rng, String generationId) {
        // Each joke has its own setup — evaluate each independently
        boolean originalAEvaluatedFirst = rng.nextBoolean();
        String setupFirst  = originalAEvaluatedFirst ? pair.aSetup()    : pair.bSetup();
        String punchFirst  = originalAEvaluatedFirst ? pair.aPunchline() : pair.bPunchline();
        String setupSecond = originalAEvaluatedFirst ? pair.bSetup()    : pair.aSetup();
        String punchSecond = originalAEvaluatedFirst ? pair.bPunchline() : pair.aPunchline();

        double compositeFirst  = singleProposalComposite(critic, setupFirst, punchFirst, generationId);
        double compositeSecond = singleProposalComposite(critic, setupSecond, punchSecond, generationId);

        return verdictFromComposites(compositeFirst, compositeSecond, originalAEvaluatedFirst);
    }

    private static double singleProposalComposite(CriticRole critic, String setup,
                                                   String punchline, String generationId) {
        CriticRole.CriticResponse response = critic.evaluate(
                        new AlternateEndingsRequest(setup, ""),
                        List.of(new WriterRole.WriterProposal("P1", punchline, "n/a", 5)),
                        null)
                .contextWrite(ctx -> ctx.put("generationId", generationId))
                .block();
        return compositeOf(response, "P1");
    }

    private static double compositeOf(CriticRole.CriticResponse response, String id) {
        return response.reviews().stream()
                .filter(r -> r.id().equals(id))
                .mapToDouble(CriticRole.CriticReview::composite)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Brak recenzji '" + id + "' w odpowiedzi Critica"));
    }

    /**
     * Pure decision from two slot composites plus which original candidate occupied
     * the first slot. Exposed as a separate, no-CriticRole-needed function so the tie
     * threshold and the slot-to-original mapping are both unit-testable without mocking
     * an LLM call.
     */
    static CriticVerdict verdictFromComposites(double compositeFirstSlot,
                                                double compositeSecondSlot,
                                                boolean originalAIsFirst) {
        if (Math.abs(compositeFirstSlot - compositeSecondSlot) < TIE_EPSILON) {
            return CriticVerdict.TIE;
        }
        boolean firstSlotWins = compositeFirstSlot > compositeSecondSlot;
        return mapSlotResult(firstSlotWins, originalAIsFirst);
    }

    /**
     * Maps slot-level result back to original A/B ordering.
     * slotAWins — true when the first-slot candidate scored strictly higher
     * originalAIsFirst — true when original candidate A was placed in the first slot
     */
    static CriticVerdict mapSlotResult(boolean slotAWins, boolean originalAIsFirst) {
        boolean originalAWins = (slotAWins == originalAIsFirst);
        return originalAWins ? CriticVerdict.A_WINS : CriticVerdict.B_WINS;
    }

    static double computeAgreementRate(int total, int agreed) {
        if (total == 0) return 0.0;
        return (double) agreed / total;
    }
}
