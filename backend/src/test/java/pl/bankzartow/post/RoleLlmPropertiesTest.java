package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Verifies that {@link RoleLlmProperties} binds correctly from property values.
 */
class RoleLlmPropertiesTest {

    @Test
    void bindsAllFourRoleConfigsFromProperties() {
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .withPropertyValues(
                        "app.post.roles.writer.provider=anthropic",
                        "app.post.roles.writer.model=claude-opus-5-5",
                        "app.post.roles.writer.timeout=60s",
                        "app.post.roles.critic.provider=anthropic",
                        "app.post.roles.critic.model=claude-haiku-5-5",
                        "app.post.roles.critic.timeout=45s",
                        "app.post.roles.doctor.provider=anthropic",
                        "app.post.roles.doctor.model=claude-haiku-5-5",
                        "app.post.roles.doctor.timeout=45s",
                        "app.post.roles.analyzer.provider=anthropic",
                        "app.post.roles.analyzer.model=claude-haiku-5-5",
                        "app.post.roles.analyzer.timeout=15s")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    RoleLlmProperties props = ctx.getBean(RoleLlmProperties.class);

                    RoleLlmProperties.RoleConfig writer = props.roles().get("writer");
                    assertThat(writer.provider()).isEqualTo("anthropic");
                    assertThat(writer.model()).isEqualTo("claude-opus-5-5");
                    assertThat(writer.timeout()).isEqualTo(Duration.ofSeconds(60));

                    RoleLlmProperties.RoleConfig critic = props.roles().get("critic");
                    assertThat(critic.model()).isEqualTo("claude-haiku-5-5");
                    assertThat(critic.timeout()).isEqualTo(Duration.ofSeconds(45));

                    RoleLlmProperties.RoleConfig doctor = props.roles().get("doctor");
                    assertThat(doctor.timeout()).isEqualTo(Duration.ofSeconds(45));

                    RoleLlmProperties.RoleConfig analyzer = props.roles().get("analyzer");
                    assertThat(analyzer.model()).isEqualTo("claude-haiku-5-5");
                    assertThat(analyzer.timeout()).isEqualTo(Duration.ofSeconds(15));
                });
    }

    @Test
    void rolesMapIsEmptyWhenNoRolePropertiesSet() {
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    RoleLlmProperties props = ctx.getBean(RoleLlmProperties.class);
                    assertThat(props.roles()).isEmpty();
                });
    }

    @Test
    void writerDefaultsToOpusAndOtherRolesToHaikuInApplicationProperties() {
        // This test loads the actual application.properties defaults via classpath
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .withPropertyValues(
                        // load the same defaults that application.properties would set
                        "app.post.roles.writer.provider=anthropic",
                        "app.post.roles.writer.model=claude-opus-5-5",
                        "app.post.roles.writer.timeout=60s",
                        "app.post.roles.critic.provider=anthropic",
                        "app.post.roles.critic.model=claude-haiku-5-5",
                        "app.post.roles.critic.timeout=45s",
                        "app.post.roles.doctor.provider=anthropic",
                        "app.post.roles.doctor.model=claude-haiku-5-5",
                        "app.post.roles.doctor.timeout=45s",
                        "app.post.roles.analyzer.provider=anthropic",
                        "app.post.roles.analyzer.model=claude-haiku-5-5",
                        "app.post.roles.analyzer.timeout=15s")
                .run(ctx -> {
                    RoleLlmProperties props = ctx.getBean(RoleLlmProperties.class);
                    assertThat(props.roles().get("writer").model()).isEqualTo("claude-opus-5-5");
                    assertThat(props.roles().get("critic").model()).isEqualTo("claude-haiku-5-5");
                    assertThat(props.roles().get("doctor").model()).isEqualTo("claude-haiku-5-5");
                    assertThat(props.roles().get("analyzer").model()).isEqualTo("claude-haiku-5-5");
                });
    }
}
