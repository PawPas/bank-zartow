package pl.bankzartow.schedule;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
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
 * Application logic for publication drafts (T-141, Epik 2/C1) and scheduling
 * and publishing (T-145, Epik 3/C5). Knows nothing about HTTP (CONVENTIONS.md).
 */
@Service
class PublicationDraftService {

    private final PublicationDraftRepository draftRepository;
    private final PublishedSnapshotRepository snapshotRepository;
    private final JokeRepository jokeRepository;
    private final PunchlineRepository punchlineRepository;
    private final JokeVersionRepository jokeVersionRepository;
    private final JokeService jokeService;

    PublicationDraftService(PublicationDraftRepository draftRepository,
                            PublishedSnapshotRepository snapshotRepository,
                            JokeRepository jokeRepository,
                            PunchlineRepository punchlineRepository,
                            JokeVersionRepository jokeVersionRepository,
                            JokeService jokeService) {
        this.draftRepository = draftRepository;
        this.snapshotRepository = snapshotRepository;
        this.jokeRepository = jokeRepository;
        this.punchlineRepository = punchlineRepository;
        this.jokeVersionRepository = jokeVersionRepository;
        this.jokeService = jokeService;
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
                Instant.now());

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
     * This operation never touches the source joke, punchline or version tables.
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
        draft.patch(request.slideText(), request.caption(), templateName, Instant.now());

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
     * date for a draft. The source joke must be in status {@code gotowy} — if not,
     * a 409 is returned.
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
     *       and the joke's current tags. {@code mechanism} is always {@code UNKNOWN}
     *       in this release (see {@link PublishedSnapshot} javadoc).</li>
     *   <li>Changes the joke status to {@code opublikowany} via JokeService.</li>
     *   <li>Marks the draft as {@code PUBLISHED}, blocking further content edits.</li>
     * </ol>
     * Any failure in steps 1–5 rolls back the entire transaction: no snapshot is
     * persisted, the joke status is unchanged, and the draft remains DRAFT.
     *
     * @throws PublicationDraftNotFoundException if no draft with {@code draftId} exists
     * @throws PublicationDraftAlreadyPublishedException if the draft is already published
     * @throws JokeNotFoundException if the referenced joke no longer exists
     */
    @Transactional
    PublishedSnapshotResponse publish(long draftId, String link) {
        // (a) Load draft, verify DRAFT status
        PublicationDraft draft = draftRepository.findById(draftId)
                .orElseThrow(() -> new PublicationDraftNotFoundException(draftId));
        if (!draft.isDraft()) {
            throw new PublicationDraftAlreadyPublishedException(draftId);
        }

        // (b) Load current joke to get tags — content snapshot comes from the draft, not the joke
        List<String> tags = jokeService.getTagNames(draft.getJokeId());

        // (c) Create immutable snapshot from draft content + current joke tags
        Instant now = Instant.now();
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

        // (d) Change joke status to "opublikowany"
        jokeService.changeStatusInternal(draft.getJokeId(), "opublikowany");

        // (e) Mark draft as PUBLISHED — blocks further content edits
        draft.publish();
        draftRepository.save(draft);

        return PublishedSnapshotResponse.from(snapshot);
    }
}
