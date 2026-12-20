package pl.bankzartow.post;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "app.post.filter")
record FilterProperties(
        @DefaultValue("200") int maxLength,
        // Cosine similarity threshold for semantic deduplication (bag-of-words TF).
        // Initial value 0.6 is a first estimate — requires calibration on real generation data.
        @DefaultValue("0.6") double semanticSimilarityThreshold) {

    FilterProperties {
        if (maxLength <= 0) {
            throw new IllegalArgumentException(
                    "app.post.filter.max-length must be positive, was " + maxLength);
        }
        if (semanticSimilarityThreshold < 0.0 || semanticSimilarityThreshold > 1.0) {
            throw new IllegalArgumentException(
                    "app.post.filter.semantic-similarity-threshold must be in [0.0, 1.0], was "
                            + semanticSimilarityThreshold);
        }
    }
}
