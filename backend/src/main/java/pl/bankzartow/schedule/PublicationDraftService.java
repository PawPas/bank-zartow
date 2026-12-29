package pl.bankzartow.schedule;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeNotFoundException;
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.joke.JokeService;
import pl.bankzartow.joke.JokeVersionRepository;
import pl.bankzartow.joke.Punchline;
import pl.bankzartow.joke.PunchlineRepository;

/**
 * Application logic for publication drafts (T-141, Epik 2/C1), scheduling and
 * publishing (T-145, Epik 3/C5), and metrics + ranking (T-146, Epik 3/C6).
 * Knows nothing about HTTP (CONVENTIONS.md).
 *
 * <p>All timestamps come from the injected {@link Clock} so tests can move time
 * deterministically instead of sleeping.
 */
@Service
class PublicationDraftService {

    private static final Duration AWAITING_MEASUREMENT_THRESHOLD = Duration.ofHours(48);

    private final PublicationDraftRepository draftRepository;
    private final PublishedSnapshotRepository snapshotRepository;
    private final JokeRepository jokeRepository;
    private final PunchlineRepository punchlineRepository;
    private final JokeVersionRepository jokeVersionRepository;
    private final JokeService jokeService;
    private final Clock clock;

    PublicationDraftService(PublicationDraftRepository draftRepository,
                            PublishedSnapshotRepository snapshotRepository,
                            JokeRepository jokeRepository,
                            PunchlineRepository punchlineRepository,
                            JokeVersionRepository jokeVersionRepository,
                            JokeService jokeService,
                            Clock clock) {
        this.draftRepository = draftRepository;
        this.snapshotRepository = snapshotRepository;
        this.jokeRepository = jokeRepository;
        this.punchlineRepository = punchlineRepository;
        this.jokeVersionRepository = jokeVersionRepository;
        this.jokeService = jokeService;
        this.clock = clock;
    }

    /**
     * Creates a publication draft from the joke's current content. The slide text
     * is an independent copy — later changes to the joke do not affect this draft.
     *
     * @throws JokeNotFoundException if no joke with {@code jokeId} exists
     */
    @Transactional
    PublicationDraftResponse create(long jokeId, CreatePublicationDraftRequest request) {
        var joke = jokeRepository.findById(jokeId)
                .orElseThrow(() -> new JokeNotFoundException(jokeId));

        Long selectedPunchlineId = punchlineRepository.findByJokeIdAndSelectedTrue(jokeId)
                .map(Punchline::getId)
                .orElse(null);

        Long sourceJokeVersionId = jokeVersionRepository.findMaxIdByJokeId(jokeId)
                .orElse(null);

        PublicationDraft draft = new PublicationDraft(
                jokeId,
                sourceJokeVersionId,
                joke.getContent(),
                request.caption(),
                request.template().name(),
                selectedPunchlineId,
                clock.instant());

        return PublicationDraftResponse.from(draftRepository.save(draft));
    }

    /**
     * Returns all drafts for a joke, newest first.
     */
    @Transactional(readOnly = true)
    List<PublicationDraftResponse> listByJoke(long jokeId) {
        return draftRepository.findAllByJokeIdOrderByCreatedAtDescIdDesc(jokeId)
                .stream()
                .map(PublicationDraftResponse::from)
                .toList();
    }

    /**
     * Applies partial edits to a draft. Only non-null fields are updated.
     * Published drafts cannot be edited — their content is immutable.
     *
     * @throws PublicationDraftNotFoundException if no draft with {@code draftId} exists
     * @throws PublicationDraftAlreadyPublishedException if the draft is already published
     */
    @Transactional
    PublicationDraftResponse patch(long draftId, PatchPublicationDraftRequest request) {
        PublicationDraft draft = draftRepository.findById(draftId)
                .orElseThrow(() -> new PublicationDraftNotFoundException(draftId));

        if (!draft.isDraft()) {
            throw new PublicationDraftAlreadyPublishedException(draftId);
        }

        String templateName = request.template() != null ? request.template().name() : null;
        draft.patch(request.slideText(), request.caption(), templateName, clock.instant());

        return PublicationDraftResponse.from(draftRepository.save(draft));
    }

    /**
     * Deletes a draft. Only drafts in status {@code DRAFT} may be deleted.
     *
     * @throws PublicationDraftNotFoundException if no draft with {@code draftId} exists
     * @throws PublicationDraftNotDeletableException if the draft is not in DRAFT status
     */
    @Transactional
    void delete(long draftId) {
        PublicationDraft draft = draftRepository.findById(draftId)
                .orElseThrow(() -> new PublicationDraftNotFoundException(draftId));

        if (!draft.isDraft()) {
            throw new PublicationDraftNotDeletableException(draftId, draft.getStatus());
        }

        draftRepository.delete(draft);
    }

    /**
     * Sets, changes, or removes (when {@code scheduledDate} is null) the publication
     * date for a draft. The source joke must be in status {@code gotowy}.
     *
     * @throws PublicationDraftNotFoundException if no draft with {@code draftId} exists
     * @throws JokeNotFoundException if the referenced joke no longer exists
     * @throws JokeNotReadyForPublicationException if the joke is not in status {@code gotowy}
     */
    @Transactional
    PublicationDraftResponse schedule(long draftId, LocalDate scheduledDate) {
        PublicationDraft draft = draftRepository.findById(draftId)
                .orElseThrow(() -> new PublicationDraftNotFoundException(draftId));

        Joke joke = jokeService.get(draft.getJokeId());
        if (!"gotowy".equals(joke.getStatus())) {
            throw new JokeNotReadyForPublicationException(draft.getJokeId(), joke.getStatus());
        }

        draft.setScheduledDate(scheduledDate);
        return PublicationDraftResponse.from(draftRepository.save(draft));
    }

    /**
     * Returns all drafts with a scheduled date in the given inclusive range, ordered
     * by scheduled date then id.
     */
    @Transactional(readOnly = true)
    List<PublicationDraftResponse> listScheduled(LocalDate from, LocalDate to) {
        return draftRepository
                .findAllByScheduledDateBetweenOrderByScheduledDateAscIdAsc(from, to)
                .stream()
                .map(PublicationDraftResponse::from)
                .toList();
    }

    /**
     * Records a publication in one atomic transaction:
     * <ol>
     *   <li>Loads the draft and verifies it is still in DRAFT status.</li>
     *   <li>Loads the current joke to obtain the latest tag names.</li>
     *   <li>Creates an immutable {@link PublishedSnapshot} from the draft content
     *       and the joke's current tags.</li>
     *   <li>Changes the joke status to {@code opublikowany} via JokeService.</li>
     *   <li>Marks the draft as {@code PUBLISHED}, blocking further content edits.</li>
     * </ol>
     *
     * @throws PublicationDraftNotFoundException if no draft with {@code draftId} exists
     * @throws PublicationDraftAlreadyPublishedException if the draft is already published
     * @throws JokeNotFoundException if the referenced joke no longer exists
     */
    @Transactional
    PublishedSnapshotResponse publish(long draftId, String link) {
        PublicationDraft draft = draftRepository.findById(draftId)
                .orElseThrow(() -> new PublicationDraftNotFoundException(draftId));
        if (!draft.isDraft()) {
            throw new PublicationDraftAlreadyPublishedException(draftId);
        }

        List<String> tags = jokeService.getTagNames(draft.getJokeId());

        var now = clock.instant();
        String tagsSnapshot = tags.isEmpty() ? null : String.join(",", tags);
        PublishedSnapshot snapshot = new PublishedSnapshot(
                draftId,
                now,
                link,
                draft.getSlideText(),
                draft.getCaption(),
                draft.getTemplate(),
                tagsSnapshot,
                now);
        snapshotRepository.save(snapshot);

        jokeService.changeStatusInternal(draft.getJokeId(), "opublikowany");

        draft.publish();
        draftRepository.save(draft);

        return PublishedSnapshotResponse.from(snapshot, isAwaitingMeasurement(snapshot));
    }

    /**
     * Returns the published snapshot for a draft.
     *
     * @throws PublicationDraftNotFoundException if no draft with {@code draftId} exists
     * @throws PublishedSnapshotNotFoundException if the draft has not been published yet
     */
    @Transactional(readOnly = true)
    PublishedSnapshotResponse getSnapshot(long draftId) {
        if (!draftRepository.existsById(draftId)) {
            throw new PublicationDraftNotFoundException(draftId);
        }
        PublishedSnapshot snapshot = snapshotRepository.findByPublicationDraftId(draftId)
                .orElseThrow(() -> new PublishedSnapshotNotFoundException(draftId));
        return PublishedSnapshotResponse.from(snapshot, isAwaitingMeasurement(snapshot));
    }

    /**
     * Records or overwrites Instagram metrics for a published post. The draft must
     * have an associated {@link PublishedSnapshot} (i.e. it must have been published).
     *
     * @throws PublicationDraftNotFoundException if no draft with {@code draftId} exists
     * @throws PublishedSnapshotNotFoundException if the draft has not been published yet
     */
    @Transactional
    PublishedSnapshotResponse recordMetrics(long draftId, MetricsRequest request) {
        if (!draftRepository.existsById(draftId)) {
            throw new PublicationDraftNotFoundException(draftId);
        }
        PublishedSnapshot snapshot = snapshotRepository.findByPublicationDraftId(draftId)
                .orElseThrow(() -> new PublishedSnapshotNotFoundException(draftId));
        snapshot.updateMetrics(request.measuredAt(), request.reach(), request.shares(), request.saves());
        snapshotRepository.save(snapshot);
        return PublishedSnapshotResponse.from(snapshot, isAwaitingMeasurement(snapshot));
    }

    /**
     * Returns publications ranked by {@code shares / reach * 1000}, sorted descending.
     * Publications with {@code reach IS NULL} or {@code reach = 0} are excluded.
     * null {@code shares} is treated as 0 for ranking purposes.
     *
     * <p>JOINs without FK: snapshots → drafts done in-memory (same pattern as T-127/T-121).
     */
    @Transactional(readOnly = true)
    List<JokeRankingEntry> getRankingByJoke() {
        List<PublishedSnapshot> snapshots = snapshotRepository.findAllByReachGreaterThan(0);
        if (snapshots.isEmpty()) {
            return List.of();
        }

        List<Long> draftIds = snapshots.stream()
                .map(PublishedSnapshot::getPublicationDraftId)
                .toList();
        Map<Long, Long> jokeIdByDraftId = draftRepository.findAllById(draftIds).stream()
                .collect(Collectors.toMap(PublicationDraft::getId, PublicationDraft::getJokeId));

        return snapshots.stream()
                .filter(s -> jokeIdByDraftId.containsKey(s.getPublicationDraftId()))
                .map(s -> {
                    int sharesValue = s.getShares() != null ? s.getShares() : 0;
                    double virality = sharesValue * 1000.0 / s.getReach();
                    return new JokeRankingEntry(
                            jokeIdByDraftId.get(s.getPublicationDraftId()),
                            s.getId(),
                            s.getPublicationDraftId(),
                            s.getReach(),
                            sharesValue,
                            virality);
                })
                .sorted(Comparator.comparingDouble(JokeRankingEntry::viralityScore).reversed())
                .toList();
    }

    /**
     * Returns tags ranked by {@code SUM(shares) / SUM(reach) * 1000}, sorted descending.
     * Tags without any publication with reach > 0 are excluded.
     *
     * <p>Aggregation strategy: SUM(shares) / SUM(reach) rather than average of per-publication
     * scores. The sum-over-sum approach is more robust against outliers — a single high-reach
     * post does not drown out a tag's overall performance.
     *
     * <p>Tags are read from {@code tags_snapshot} (comma-separated in the snapshot row),
     * which captures the joke's tags at publish time — no join to the joke table is needed.
     */
    @Transactional(readOnly = true)
    List<TagRankingEntry> getRankingByTag() {
        List<PublishedSnapshot> snapshots = snapshotRepository.findAllByReachGreaterThan(0);
        if (snapshots.isEmpty()) {
            return List.of();
        }

        // tag -> [totalShares, totalReach]
        Map<String, long[]> aggregates = new HashMap<>();
        for (PublishedSnapshot s : snapshots) {
            if (s.getTagsSnapshot() == null || s.getTagsSnapshot().isBlank()) {
                continue;
            }
            int sharesValue = s.getShares() != null ? s.getShares() : 0;
            for (String tag : s.getTagsSnapshot().split(",")) {
                String t = tag.strip();
                if (!t.isEmpty()) {
                    aggregates.computeIfAbsent(t, k -> new long[2]);
                    aggregates.get(t)[0] += sharesValue;
                    aggregates.get(t)[1] += s.getReach();
                }
            }
        }

        return aggregates.entrySet().stream()
                .map(e -> {
                    long totalShares = e.getValue()[0];
                    long totalReach = e.getValue()[1];
                    double virality = totalReach > 0 ? totalShares * 1000.0 / totalReach : 0.0;
                    return new TagRankingEntry(e.getKey(), totalShares, totalReach, virality);
                })
                .sorted(Comparator.comparingDouble(TagRankingEntry::viralityScore).reversed())
                .toList();
    }

    private boolean isAwaitingMeasurement(PublishedSnapshot snapshot) {
        return snapshot.getMeasuredAt() == null
                && snapshot.getPublishedAt().plus(AWAITING_MEASUREMENT_THRESHOLD)
                        .isBefore(clock.instant());
    }
}
