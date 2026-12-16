package pl.bankzartow.arena;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Runs after deployment; the cron can be overridden or disabled with "-". */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class RetentionJob {

    private final RetentionService retentionService;

    RetentionJob(RetentionService retentionService) {
        this.retentionService = retentionService;
    }

    @Scheduled(cron = "${app.arena.retention-cron:0 10 * * * *}", zone = "UTC")
    void run() {
        retentionService.applyRetention();
    }
}
