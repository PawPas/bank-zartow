package pl.bankzartow.post;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "app.post.llm-budget")
public record LlmBudgetProperties(@DefaultValue("100.0") double monthlyLimitUsd) {}
