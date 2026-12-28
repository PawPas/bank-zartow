package pl.bankzartow.schedule;

import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.bankzartow.joke.JokeNotFoundException;
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.joke.JokeVersionRepository;
import pl.bankzartow.joke.Punchline;
import pl.bankzartow.joke.PunchlineRepository;

/**
 * Application logic for publication drafts (T-141, Epik 2/C1). Knows nothing
 * about HTTP (CONVENTIONS.md). Depends on the {@code joke} module to read the
 * current joke content and version history; it never writes back to it.
 */
@Service
class PublicationDraftService {

    private final PublicationDraftRepository draftRepository;
    private final JokeRepository jokeRepository;
    private final PunchlineRepository punchlineRepository;
    private final JokeVersionRepository jokeVersionRepository;

    PublicationDraftService(PublicationDraftRepository draftRepository,
                            JokeRepository jokeRepository,
                            PunchlineRepository punchlineRepository,
                            JokeVersionRepository jokeVersionRepository) {
        this.draftRepository = draftRepository;
        this.jokeRepository = jokeRepository;
        this.punchlineRepository = punchlineRepository;
        this.jokeVersionRepository = jokeVersionRepository;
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
     * This operation never touches the source joke, punchline or version tables.
     *
     * @throws PublicationDraftNotFoundException if no draft with {@code draftId} exists
     */
    @Transactional
    PublicationDraftResponse patch(long draftId, PatchPublicationDraftRequest request) {
        PublicationDraft draft = draftRepository.findById(draftId)
                .orElseThrow(() -> new PublicationDraftNotFoundException(draftId));

        String templateName = request.template() != null ? request.template().name() : null;
        draft.patch(request.slideText(), request.caption(), templateName, Instant.now());

        return PublicationDraftResponse.from(draftRepository.save(draft));
    }

    /**
     * Deletes a draft. Only drafts in status {@code DRAFT} may be deleted.
     *
     * <p>TODO T-145: once published status is introduced, this guard will block
     * deletion of published drafts. Currently only {@code DRAFT} status exists so
     * the check always passes.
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
}
