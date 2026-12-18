package pl.bankzartow.post;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "app.post.filter")
record FilterProperties(@DefaultValue("200") int maxLength) {

    FilterProperties {
        if (maxLength <= 0) {
            throw new IllegalArgumentException(
                    "app.post.filter.max-length must be positive, was " + maxLength);
        }
    }
}
