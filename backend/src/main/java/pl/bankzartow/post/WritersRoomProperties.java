package pl.bankzartow.post;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

@ConfigurationProperties(prefix = "app.post.writers-room")
record WritersRoomProperties(
        List<WriterConfig> writers,
        int minAuthors,
        int concurrency,
        Duration stageTimeout
) {
    record WriterConfig(
            WriterRole.ComedyMechanism mechanism,
            String provider,
            String model,
            Duration timeout,
            int count
    ) {}
}
