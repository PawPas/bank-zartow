package pl.bankzartow.post;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Covers PromptLoader itself (T-055): the doctor role has no dedicated *RoleTest file to host
 * its own file-vs-constant lock, and fail-fast behavior on a missing prompt file is not
 * exercised anywhere else.
 */
class PromptLoaderTest {

    @Test
    void loadsDoctorPromptMatchingSystemPromptConstant() {
        PromptLoader.PromptText loaded = new PromptLoader().load("doctor");
        assertThat(loaded.content()).isEqualTo(DoctorRole.SYSTEM_PROMPT);
        assertThat(loaded.version()).isEqualTo("doctor/v1");
    }

    @Test
    void missingPromptFileFailsFastWithReadableMessage() {
        assertThatThrownBy(() -> new PromptLoader().load("nonexistent-role"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("nonexistent-role");
    }
}
