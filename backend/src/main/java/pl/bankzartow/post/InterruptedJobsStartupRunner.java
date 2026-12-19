package pl.bankzartow.post;

import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Marks any RUNNING generation jobs left over from a previous JVM run as FAILED on startup.
 * A RUNNING job without a live background thread cannot make progress, so marking it FAILED
 * immediately lets clients know the generation was interrupted rather than hanging forever.
 */
@Component
class InterruptedJobsStartupRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(InterruptedJobsStartupRunner.class);
    static final String ERROR_TYPE = "INTERRUPTED_BY_RESTART";

    private final GenerationJobService generationJobService;

    InterruptedJobsStartupRunner(GenerationJobService generationJobService) {
        this.generationJobService = generationJobService;
    }

    @Override
    public void run(ApplicationArguments args) {
        int count = generationJobService.markAllRunningAsFailed(ERROR_TYPE, Instant.now());
        if (count > 0) {
            log.warn("Marked {} interrupted RUNNING generation job(s) as FAILED on startup", count);
        }
    }
}
