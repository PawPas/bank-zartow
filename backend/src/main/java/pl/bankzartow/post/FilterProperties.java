package pl.bankzartow.post;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "app.post.filter")
record FilterProperties(
        @DefaultValue("200") int maxLength,
        @DefaultValue("2") int prefixWords,
        @DefaultValue("2") int maxPerPrefix) {

    FilterProperties {
        if (maxLength <= 0) {
            throw new IllegalArgumentException(
                    "app.post.filter.max-length must be positive, was " + maxLength);
        }
        if (prefixWords <= 0) {
            throw new IllegalArgumentException(
                    "app.post.filter.prefix-words must be positive, was " + prefixWords);
        }
        if (maxPerPrefix <= 0) {
            throw new IllegalArgumentException(
                    "app.post.filter.max-per-prefix must be positive, was " + maxPerPrefix);
        }
    }
}
