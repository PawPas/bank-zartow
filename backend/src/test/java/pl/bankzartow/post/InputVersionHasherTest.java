package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class InputVersionHasherTest {

    @Test
    void sha256HexOfHelloMatchesKnownValue() {
        // well-known SHA-256 of "hello" in UTF-8
        assertThat(InputVersionHasher.sha256Hex("hello"))
                .isEqualTo("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824");
    }

    @Test
    void sha256HexIsLowercase64HexChars() {
        String result = InputVersionHasher.sha256Hex("test");
        assertThat(result).matches("^[0-9a-f]{64}$");
    }

    @Test
    void sha256HexWithPolishCharsAndEmojiMatchesReferenceMessageDigest() throws Exception {
        String input = "żółw pływa w stawie 🐢";

        // reference: MessageDigest computed inline — not the same code path as sha256Hex
        byte[] refBytes = MessageDigest.getInstance("SHA-256")
                .digest(input.getBytes(StandardCharsets.UTF_8));
        String referenceHex = HexFormat.of().formatHex(refBytes);

        assertThat(InputVersionHasher.sha256Hex(input))
                .as("Java sha256Hex must match reference MessageDigest for Polish chars + emoji")
                .isEqualTo(referenceHex)
                .matches("^[0-9a-f]{64}$");
    }

    @Test
    void sha256HexIsDeterministic() {
        String input = "setuppuenta";
        assertThat(InputVersionHasher.sha256Hex(input))
                .isEqualTo(InputVersionHasher.sha256Hex(input));
    }
}
