package pl.bankzartow.schedule;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP endpoints for publication drafts (T-141). The controller only maps
 * between HTTP and the service; it holds no logic (CONVENTIONS.md).
 * All {@code /api/**} paths require a session. Modifying methods are CSRF-protected.
 */
@RestController
class PublicationDraftController {

    private final PublicationDraftService service;

    PublicationDraftController(PublicationDraftService service) {
        this.service = service;
    }

    @PostMapping("/api/jokes/{jokeId}/publications")
    @ResponseStatus(HttpStatus.CREATED)
    PublicationDraftResponse create(@PathVariable long jokeId,
            @Valid @RequestBody CreatePublicationDraftRequest request) {
        return service.create(jokeId, request);
    }

    @GetMapping("/api/jokes/{jokeId}/publications")
    List<PublicationDraftResponse> listByJoke(@PathVariable long jokeId) {
        return service.listByJoke(jokeId);
    }

    @PatchMapping("/api/publications/{id}")
    PublicationDraftResponse patch(@PathVariable long id,
            @RequestBody PatchPublicationDraftRequest request) {
        return service.patch(id, request);
    }

    @DeleteMapping("/api/publications/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long id) {
        service.delete(id);
    }

    @PutMapping("/api/publications/{id}/schedule")
    PublicationDraftResponse schedule(@PathVariable long id,
            @RequestBody ScheduleDateRequest request) {
        return service.schedule(id, request.scheduledDate());
    }

    @GetMapping("/api/publications/schedule")
    List<PublicationDraftResponse> listScheduled(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.listScheduled(from, to);
    }

    @PostMapping("/api/publications/{id}/publish")
    @ResponseStatus(HttpStatus.CREATED)
    PublishedSnapshotResponse publish(@PathVariable long id,
            @Valid @RequestBody PublishRequest request) {
        return service.publish(id, request.link());
    }

    @GetMapping("/api/publications/{id}/snapshot")
    PublishedSnapshotResponse getSnapshot(@PathVariable long id) {
        return service.getSnapshot(id);
    }

    @PutMapping("/api/publications/{id}/metrics")
    PublishedSnapshotResponse recordMetrics(@PathVariable long id,
            @Valid @RequestBody MetricsRequest request) {
        return service.recordMetrics(id, request);
    }

    @GetMapping("/api/publications/ranking/jokes")
    List<JokeRankingEntry> rankingByJoke() {
        return service.getRankingByJoke();
    }

    @GetMapping("/api/publications/ranking/tags")
    List<TagRankingEntry> rankingByTag() {
        return service.getRankingByTag();
    }
}
