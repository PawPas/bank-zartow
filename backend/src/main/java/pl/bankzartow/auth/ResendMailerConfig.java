package pl.bankzartow.auth;

import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Production configuration for the Resend mail adapter (task T-025). Creates
 * {@link ResendMagicLinkMailer} and declares {@link MagicLinkCapability#DELIVERY}
 * only when both {@code APP_MAIL_RESEND_API_KEY} and {@code APP_MAIL_RESEND_SENDER}
 * are non-blank. Missing or blank values result in no beans and no crash — the gate
 * stays closed, both magic-link endpoints remain inactive (fail-closed).
 *
 * <p>The Resend {@code resend.dev} sender ({@code onboarding@resend.dev}) may only
 * send to the email address registered with the Resend account; a verified domain
 * is required to reach external recipients (see {@code docs/DEPLOY.md}).
 *
 * <p>No mock, no dev-preview bean is registered here; those live exclusively in
 * {@link MagicLinkDevConfig} (invariant I8, guard-tested).
 */
@Configuration
public class ResendMailerConfig {

    @Bean
    @ConditionalOnExpression(
            "!'${app.mail.resend.api-key:}'.trim().isEmpty() "
                    + "and !'${app.mail.resend.sender:}'.trim().isEmpty()")
    ResendMagicLinkMailer resendMagicLinkMailer(Environment env) {
        String apiKey = env.getProperty("app.mail.resend.api-key", "").strip();
        String sender = env.getProperty("app.mail.resend.sender", "").strip();

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(30));

        RestClient restClient = RestClient.builder()
                .requestFactory(factory)
                .build();
        return new ResendMagicLinkMailer(restClient, apiKey, sender);
    }

    /**
     * Contributes the DELIVERY capability to {@link MagicLinkGate} only when
     * the real adapter is present — never when it falls back to a mock (I8).
     */
    @Bean
    @ConditionalOnBean(ResendMagicLinkMailer.class)
    MagicLinkCapability resendDeliveryCapability() {
        return MagicLinkCapability.DELIVERY;
    }
}
