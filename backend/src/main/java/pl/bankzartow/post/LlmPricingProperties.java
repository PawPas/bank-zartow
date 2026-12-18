package pl.bankzartow.post;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.post.llm-pricing")
public record LlmPricingProperties(Map<String, ModelPrice> prices) {

    public LlmPricingProperties {
        prices = prices != null ? prices : Map.of();
    }

    public record ModelPrice(double inputPerMillionUsd, double outputPerMillionUsd) {}
}
