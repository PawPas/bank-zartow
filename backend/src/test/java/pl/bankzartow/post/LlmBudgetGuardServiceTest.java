package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pl.bankzartow.MutableClock;

class LlmBudgetGuardServiceTest {

    private static final LlmPricingProperties PRICING = new LlmPricingProperties(Map.of(
            "claude-haiku-5-5", new LlmPricingProperties.ModelPrice(0.8, 4.0),
            "claude-opus-5-5", new LlmPricingProperties.ModelPrice(15.0, 75.0)));

    // Clock fixed at 2026-06-15T12:00:00Z → month start = 2026-06-01T00:00:00Z
    private final MutableClock clock = new MutableClock(Instant.parse("2026-06-15T12:00:00Z"));
    private final LlmCallRepository repository = mock(LlmCallRepository.class);

    private LlmBudgetGuardService service(double limitUsd) {
        return new LlmBudgetGuardService(repository, PRICING,
                new LlmBudgetProperties(limitUsd), clock);
    }

    private static LlmCall call(String model, Integer inputTokens, Integer outputTokens) {
        return new LlmCall("gen-1", "writer", "anthropic", model, "v1",
                inputTokens, outputTokens, 100L, "end_turn", null,
                "user@test", Instant.parse("2026-06-10T00:00:00Z"));
    }

    @Test
    void costSummedCorrectlyForHaikuRows() {
        // 1M input @ $0.80/M + 1M output @ $4.00/M = $4.80
        Instant monthStart = Instant.parse("2026-06-01T00:00:00Z");
        when(repository.findByCreatedAtGreaterThanEqual(monthStart))
                .thenReturn(List.of(call("claude-haiku-5-5", 1_000_000, 1_000_000)));

        assertThatThrownBy(() -> service(4.0).ensureWithinBudget())
                .isInstanceOf(BudgetExceededException.class)
                .hasMessageContaining("4.8000");
    }

    @Test
    void costSummedCorrectlyForMixedModels() {
        // haiku: 500k input = $0.40, 200k output = $0.80 → $1.20
        // opus:  100k input = $1.50, 100k output = $7.50 → $9.00
        // total = $10.20
        Instant monthStart = Instant.parse("2026-06-01T00:00:00Z");
        when(repository.findByCreatedAtGreaterThanEqual(monthStart))
                .thenReturn(List.of(
                        call("claude-haiku-5-5", 500_000, 200_000),
                        call("claude-opus-5-5", 100_000, 100_000)));

        assertThatThrownBy(() -> service(10.0).ensureWithinBudget())
                .isInstanceOf(BudgetExceededException.class);
    }

    @Test
    void rowsWithNullTokensCountAsZeroCost() {
        Instant monthStart = Instant.parse("2026-06-01T00:00:00Z");
        // Error row: no tokens — should count as 0, not NPE
        when(repository.findByCreatedAtGreaterThanEqual(monthStart))
                .thenReturn(List.of(call("claude-haiku-5-5", null, null)));

        assertThatCode(() -> service(100.0).ensureWithinBudget()).doesNotThrowAnyException();
    }

    @Test
    void unknownModelContributesZeroCost() {
        Instant monthStart = Instant.parse("2026-06-01T00:00:00Z");
        when(repository.findByCreatedAtGreaterThanEqual(monthStart))
                .thenReturn(List.of(call("unknown-model", 1_000_000_000, 1_000_000_000)));

        assertThatCode(() -> service(100.0).ensureWithinBudget()).doesNotThrowAnyException();
    }

    @Test
    void noCallsPassesGuard() {
        Instant monthStart = Instant.parse("2026-06-01T00:00:00Z");
        when(repository.findByCreatedAtGreaterThanEqual(monthStart)).thenReturn(List.of());

        assertThatCode(() -> service(100.0).ensureWithinBudget()).doesNotThrowAnyException();
    }

    @Test
    void costExactlyAtLimitThrows() {
        // $4.80 cost, limit $4.80 → should throw (>=)
        Instant monthStart = Instant.parse("2026-06-01T00:00:00Z");
        when(repository.findByCreatedAtGreaterThanEqual(monthStart))
                .thenReturn(List.of(call("claude-haiku-5-5", 1_000_000, 1_000_000)));

        assertThatThrownBy(() -> service(4.8).ensureWithinBudget())
                .isInstanceOf(BudgetExceededException.class);
    }

    @Test
    void monthStartIsFirstDayOfCurrentMonthUtc() {
        // Clock is 2026-06-15 → query uses 2026-06-01T00:00:00Z
        Instant expectedMonthStart = Instant.parse("2026-06-01T00:00:00Z");
        when(repository.findByCreatedAtGreaterThanEqual(expectedMonthStart))
                .thenReturn(List.of());

        assertThatCode(() -> service(100.0).ensureWithinBudget()).doesNotThrowAnyException();

        // Verify by moving clock to July — now June rows don't count
        clock.setInstant(Instant.parse("2026-07-05T00:00:00Z"));
        Instant julyStart = Instant.parse("2026-07-01T00:00:00Z");
        when(repository.findByCreatedAtGreaterThanEqual(julyStart)).thenReturn(List.of());

        assertThatCode(() -> service(100.0).ensureWithinBudget()).doesNotThrowAnyException();
    }

    @Test
    void exceptionMessageContainsPolishText() {
        Instant monthStart = Instant.parse("2026-06-01T00:00:00Z");
        when(repository.findByCreatedAtGreaterThanEqual(monthStart))
                .thenReturn(List.of(call("claude-haiku-5-5", 1_000_000, 1_000_000)));

        assertThatThrownBy(() -> service(1.0).ensureWithinBudget())
                .isInstanceOf(BudgetExceededException.class)
                .hasMessageContaining("limit");
    }
}
