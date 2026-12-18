package pl.bankzartow.post;

import org.springframework.core.io.ClassPathResource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

class PromptLoader {

    record PromptText(String content, String version) {}

    PromptText load(String role) {
        for (int v = 99; v >= 1; v--) {
            String path = "prompts/" + role + "/v" + v + ".txt";
            ClassPathResource resource = new ClassPathResource(path);
            if (resource.exists()) {
                try {
                    String content = resource.getContentAsString(StandardCharsets.UTF_8);
                    return new PromptText(content, role + "/v" + v);
                } catch (IOException e) {
                    throw new IllegalStateException("Failed to load prompt: " + path, e);
                }
            }
        }
        throw new IllegalStateException("No prompt found for role: " + role);
    }
}
