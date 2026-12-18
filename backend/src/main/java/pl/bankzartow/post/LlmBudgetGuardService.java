package pl.bankzartow.post;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class LlmBudgetGuardService {

    private final LlmCallRepository llmCallRepository;
    private final LlmPricingProperties pricingProperties;
    private final LlmBudgetProperties budgetProperties;
    private final Clock clock;

    public LlmBudgetGuardService(LlmCallRepository llmCallRepository,
                                  LlmPricingProperties pricingProperties,
                                  LlmBudgetProperties budgetProperties,
                                  Clock clock) {
        this.llmCallRepository = llmCallRepository;
        this.pricingProperties = pricingProperties;
        this.budgetProperties = budgetProperties;
        this.clock = clock;
    }

    /**
     * Throws {@link BudgetExceededException} when total cost of LLM calls this calendar month
     * (UTC) meets or exceeds the configured monthly limit. Unknown models contribute zero cost.
     */
    public void ensureWithinBudget() {
        Instant monthStart = YearMonth.now(clock)
                .atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        List<LlmCall> calls = llmCallRepository.findByCreatedAtGreaterThanEqual(monthStart);
        double total = calls.stream().mapToDouble(this::costOf).sum();
        if (total >= budgetProperties.monthlyLimitUsd()) {
            throw new BudgetExceededException(
                    "Przekroczono miesięczny limit budżetu na wywołania AI: "
                            + String.format("%.4f", total) + " USD >= "
                            + budgetProperties.monthlyLimitUsd() + " USD");
        }
    }

    private double costOf(LlmCall call) {
        LlmPricingProperties.ModelPrice price = pricingProperties.prices().get(call.getModel());
        if (price == null) return 0.0;
        double inputCost = call.getInputTokens() != null
                ? call.getInputTokens() / 1_000_000.0 * price.inputPerMillionUsd() : 0.0;
        double outputCost = call.getOutputTokens() != null
                ? call.getOutputTokens() / 1_000_000.0 * price.outputPerMillionUsd() : 0.0;
        return inputCost + outputCost;
    }
}
