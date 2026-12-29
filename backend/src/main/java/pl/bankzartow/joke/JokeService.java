package pl.bankzartow.joke;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.bankzartow.arena.CandidateWriteService;
import pl.bankzartow.common.JokeDeletedEvent;
import pl.bankzartow.common.TextNormalizer;

/**
 * Application logic for the joke bank. Knows nothing about HTTP (CONVENTIONS.md):
 * it takes raw text, normalizes and validates it, and returns persisted entities.
 */
@Service
public class JokeService {

    private final JokeRepository repository;
    private final CandidateWriteService candidateWriteService;
    private final JokeTagRepository jokeTagRepository;
    private final TagRepository tagRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final JokeVersionService jokeVersionService;
    private final Clock clock;

    public JokeService(JokeRepository repository, CandidateWriteService candidateWriteService,
                       JokeTagRepository jokeTagRepository, TagRepository tagRepository,
                       ApplicationEventPublisher eventPublisher,
                       JokeVersionService jokeVersionService, Clock clock) {
        this.repository = repository;
        this.candidateWriteService = candidateWriteService;
        this.jokeTagRepository = jokeTagRepository;
        this.tagRepository = tagRepository;
        this.eventPublisher = eventPublisher;
        this.jokeVersionService = jokeVersionService;
        this.clock = clock;
    }

    /**
     * Creates a joke from raw user input. The content is normalized first; if it is
     * blank afterwards the joke is rejected and nothing is written.
     *
     * @throws BlankJokeContentException if the content is blank after normalization
     */
    @Transactional
    public Joke create(String rawContent, String ownerUserId) {
        String content = TextNormalizer.normalize(rawContent);
        if (content.isEmpty()) {
            throw new BlankJokeContentException();
        }
        Joke joke = repository.save(new Joke(content, Instant.now()));
        candidateWriteService.saveOrFindForBankEntry(ownerUserId, joke.getId(), content, "");
        return joke;
    }

    /**
     * Filtered and paginated list of jokes, newest first. Both {@code status} and
     * {@code tagName} are optional (blank / null = no filter). The tag name is
     * normalised before querying. The page size is capped at 100.
     */
    @Transactional(readOnly = true)
    public Page<Joke> listJokes(String status, String tagName, int page, int size) {
        String statusFilter = (status != null && !status.isBlank()) ? status : null;
        String tagFilter = (tagName != null && !tagName.isBlank())
                ? TextNormalizer.normalizeTagName(tagName)
                : null;
        if (tagFilter != null && tagFilter.isEmpty()) {
            tagFilter = null;
        }
        int capped = Math.min(size, 100);
        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt", "id");
        return repository.findFiltered(statusFilter, tagFilter, PageRequest.of(page, capped, sort));
    }

    /**
     * Single joke by id.
     *
     * @throws JokeNotFoundException if no joke with this id exists
     */
    @Transactional(readOnly = true)
    public Joke get(long id) {
        return repository.findById(id).orElseThrow(() -> new JokeNotFoundException(id));
    }

    /**
     * Replaces the content of a joke, guarded by its optimistic-lock version. Only
     * the content (and the modification timestamp) changes; the version is bumped
     * by Hibernate at flush. A thrown exception rolls the transaction back, so a
     * rejected edit never changes data.
     *
     * <p>The explicit version check below catches a client whose data is already
     * stale when the request arrives. Two transactions racing past it are caught
     * by the {@code @Version} check at flush, which surfaces as Spring's
     * {@code OptimisticLockingFailureException} — both end up as 409.
     *
     * @throws JokeNotFoundException if no joke with this id exists
     * @throws JokeVersionConflictException if {@code expectedVersion} is stale
     * @throws BlankJokeContentException if the content is blank after normalization
     */
    @Transactional
    public Joke updateContent(long id, String rawContent, long expectedVersion) {
        Joke joke = repository.findById(id).orElseThrow(() -> new JokeNotFoundException(id));
        if (joke.getVersion() != expectedVersion) {
            throw new JokeVersionConflictException(id, expectedVersion, joke.getVersion());
        }
        String content = TextNormalizer.normalize(rawContent);
        if (content.isEmpty()) {
            throw new BlankJokeContentException();
        }
        joke.updateContent(content, Instant.now());
        return joke;
    }

    /**
     * Deletes a joke, guarded by its optimistic-lock version like
     * {@link #updateContent}. Hibernate additionally deletes with a
     * {@code WHERE version = ?} clause, so a racing concurrent change still
     * surfaces as an optimistic-lock failure instead of silently deleting.
     *
     * @throws JokeNotFoundException if no joke with this id exists
     * @throws JokeVersionConflictException if {@code expectedVersion} is stale
     */
    @Transactional
    public void delete(long id, long expectedVersion) {
        Joke joke = repository.findById(id).orElseThrow(() -> new JokeNotFoundException(id));
        if (joke.getVersion() != expectedVersion) {
            throw new JokeVersionConflictException(id, expectedVersion, joke.getVersion());
        }
        repository.delete(joke);
        eventPublisher.publishEvent(new JokeDeletedEvent(id));
    }

    /**
     * Atomically saves the intro and ending from the two-field editor. No text
     * normalization is applied — the caller owns the exact bytes. The combined
     * {@code content = intro + ending}; when {@code ending} is empty,
     * {@code punchlineStart} is cleared to {@code null}.
     *
     * @throws JokeNotFoundException if no joke with this id exists
     * @throws JokeVersionConflictException if {@code expectedVersion} is stale
     * @throws BlankJokeContentException if {@code intro} is blank
     */
    @Transactional
    public Joke updateEditorFields(long id, String intro, String ending, long expectedVersion) {
        Joke joke = repository.findById(id).orElseThrow(() -> new JokeNotFoundException(id));
        if (joke.getVersion() != expectedVersion) {
            throw new JokeVersionConflictException(id, expectedVersion, joke.getVersion());
        }
        if (intro.isBlank()) {
            throw new BlankJokeContentException();
        }
        jokeVersionService.snapshotIfEditSessionStart(joke);
        String content = intro + ending;
        Integer newPunchlineStart = ending.isEmpty()
                ? null
                : intro.codePointCount(0, intro.length());
        joke.setEditorContent(content, newPunchlineStart, clock.instant());
        return joke;
    }

    /**
     * Sets or updates the split boundary for a joke. The offset is in Unicode code
     * points (D-27-3) and must satisfy {@code 1 ≤ punchlineStart < codePointCount(content)}
     * so both intro and original ending are non-empty.
     *
     * @throws JokeNotFoundException if no joke with this id exists
     * @throws JokeVersionConflictException if {@code expectedVersion} is stale
     * @throws InvalidSplitOffsetException if the offset is out of range
     */
    @Transactional
    public Joke setSplit(long id, int punchlineStart, long expectedVersion) {
        Joke joke = repository.findById(id).orElseThrow(() -> new JokeNotFoundException(id));
        if (joke.getVersion() != expectedVersion) {
            throw new JokeVersionConflictException(id, expectedVersion, joke.getVersion());
        }
        String content = joke.getContent();
        int codePointLength = content.codePointCount(0, content.length());
        if (punchlineStart < 1 || punchlineStart >= codePointLength) {
            throw new InvalidSplitOffsetException(punchlineStart, codePointLength);
        }
        joke.setPunchlineStart(punchlineStart, Instant.now());
        return joke;
    }

    /**
     * Changes the status of a joke, guarded by its optimistic-lock version.
     * The domain object validates the status value; an unknown value throws
     * {@link InvalidJokeStatusException} before any change is persisted.
     *
     * @throws JokeNotFoundException if no joke with this id exists
     * @throws JokeVersionConflictException if {@code expectedVersion} is stale
     * @throws InvalidJokeStatusException if {@code status} is not a known value
     */
    @Transactional
    public Joke changeStatus(long id, String status, long expectedVersion) {
        Joke joke = repository.findById(id).orElseThrow(() -> new JokeNotFoundException(id));
        if (joke.getVersion() != expectedVersion) {
            throw new JokeVersionConflictException(id, expectedVersion, joke.getVersion());
        }
        joke.changeStatus(status);
        return joke;
    }

    /**
     * Returns the normalized tag names for a joke, alphabetically ordered.
     * Returns an empty list when the joke has no tags. Used by the {@code schedule}
     * module to snapshot tags at publish time without direct access to tag internals.
     *
     * @throws JokeNotFoundException if no joke with this id exists
     */
    @Transactional(readOnly = true)
    public List<String> getTagNames(long jokeId) {
        if (!repository.existsById(jokeId)) {
            throw new JokeNotFoundException(jokeId);
        }
        return tagRepository.findNormalizedNamesByJokeId(jokeId);
    }

    /**
     * Changes joke status without an optimistic-lock version guard.
     * Intended for callers within the same application transaction (e.g. the
     * {@code schedule} module's publish operation) where version consistency is
     * guaranteed by the enclosing transaction boundary.
     *
     * @throws JokeNotFoundException if no joke with this id exists
     * @throws InvalidJokeStatusException if {@code status} is not a known value
     */
    @Transactional
    public void changeStatusInternal(long id, String status) {
        Joke joke = repository.findById(id).orElseThrow(() -> new JokeNotFoundException(id));
        joke.changeStatus(status);
    }

    /**
     * Creates a copy of the given joke with the same content and tags, status
     * {@code pomysl}, a fresh id and timestamps, and no punchlines or Arena history.
     * The copy is atomic: a single transaction writes the new Joke row and all
     * JokeTag rows for the duplicate.
     *
     * @throws JokeNotFoundException if no joke with this sourceId exists
     */
    @Transactional
    public JokeDetail duplicateJoke(long sourceId) {
        Joke source = repository.findById(sourceId)
                .orElseThrow(() -> new JokeNotFoundException(sourceId));
        Joke duplicate = repository.save(new Joke(source.getContent(), Instant.now()));
        List<JokeTag> sourceTags = jokeTagRepository.findAllByJokeId(sourceId);
        for (JokeTag t : sourceTags) {
            jokeTagRepository.save(new JokeTag(duplicate.getId(), t.getTagId()));
        }
        List<String> tags = tagRepository.findNormalizedNamesByJokeId(duplicate.getId());
        return JokeDetail.from(duplicate, List.of(), tags);
    }

    /**
     * Removes the split boundary. Returns the updated joke with a bumped version.
     *
     * @throws JokeNotFoundException if no joke with this id exists
     * @throws JokeVersionConflictException if {@code expectedVersion} is stale
     */
    @Transactional
    public Joke clearSplit(long id, long expectedVersion) {
        Joke joke = repository.findById(id).orElseThrow(() -> new JokeNotFoundException(id));
        if (joke.getVersion() != expectedVersion) {
            throw new JokeVersionConflictException(id, expectedVersion, joke.getVersion());
        }
        joke.clearPunchlineStart(Instant.now());
        return joke;
    }
}
