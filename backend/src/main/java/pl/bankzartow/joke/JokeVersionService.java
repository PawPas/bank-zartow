package pl.bankzartow.joke;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records immutable snapshots of joke content before mutating operations (T-123)
 * and provides history retrieval and version restore (T-124).
 * Made public in T-128 so the {@code post} module can call snapshot before generation.
 */
@Service
public class JokeVersionService {

    static final Duration SESSION_WINDOW = Duration.ofMinutes(10);

    private final JokeVersionRepository repository;
    private final JokeRepository jokeRepository;
    private final PunchlineRepository punchlineRepository;
    private final TagRepository tagRepository;
    private final Clock clock;

    JokeVersionService(JokeVersionRepository repository, JokeRepository jokeRepository,
                       PunchlineRepository punchlineRepository, TagRepository tagRepository,
                       Clock clock) {
        this.repository = repository;
        this.jokeRepository = jokeRepository;
        this.punchlineRepository = punchlineRepository;
        this.tagRepository = tagRepository;
        this.clock = clock;
    }

    @Transactional
    public JokeVersion snapshot(Joke joke, String reason) {
        return repository.save(new JokeVersion(joke.getId(), joke.getContent(), joke.getPunchlineStart(), reason, clock.instant()));
    }

    /**
     * Snapshots the joke's current state with reason {@code BEFORE_EDIT_SESSION} only when
     * a new edit session starts: no prior snapshot exists for this joke, or the most recent
     * snapshot was created more than {@link #SESSION_WINDOW} ago. Subsequent autosaves within
     * the same window are no-ops (the session is already captured).
     */
    @Transactional
    void snapshotIfEditSessionStart(Joke joke) {
        Optional<Instant> lastVersionTime = repository.findMostRecentCreatedAt(joke.getId());
        if (lastVersionTime.isEmpty() || clock.instant().isAfter(lastVersionTime.get().plus(SESSION_WINDOW))) {
            snapshot(joke, "BEFORE_EDIT_SESSION");
        }
    }

    /**
     * Saves a manual snapshot for the given joke, guarded by optimistic lock.
     * Always creates a new version regardless of the edit-session window.
     *
     * @throws JokeNotFoundException if no joke with this id exists
     * @throws JokeVersionConflictException if {@code expectedJokeVersion} is stale
     */
    @Transactional
    JokeVersionSummary manualSave(long jokeId, long expectedJokeVersion) {
        Joke joke = jokeRepository.findById(jokeId).orElseThrow(() -> new JokeNotFoundException(jokeId));
        if (joke.getVersion() != expectedJokeVersion) {
            throw new JokeVersionConflictException(jokeId, expectedJokeVersion, joke.getVersion());
        }
        JokeVersion version = snapshot(joke, "MANUAL_SAVE");
        return JokeVersionSummary.from(version);
    }

    /**
     * Returns a page of version snapshots for a joke, newest first. Page size is capped at 100.
     */
    @Transactional(readOnly = true)
    JokeVersionPageResponse listVersions(long jokeId, int page, int size) {
        int capped = Math.min(size, 100);
        Page<JokeVersion> versionPage = repository.findByJokeIdOrderByCreatedAtDescIdDesc(
                jokeId, PageRequest.of(page, capped));
        List<JokeVersionSummary> items = versionPage.getContent().stream()
                .map(JokeVersionSummary::from)
                .toList();
        return new JokeVersionPageResponse(items, versionPage.getNumber(), versionPage.getSize(),
                versionPage.getTotalElements());
    }

    /**
     * Restores a joke to the state captured in the given version snapshot. The
     * operation is a no-op when the target version is identical to the current
     * state; otherwise it snapshots the current state with reason {@code BEFORE_RESTORE},
     * applies the target content and boundary, and reconciles the punchline selection:
     * the punchline whose content equals the restored ending is selected (or none if
     * no match). The deselect is flushed before the new selection to satisfy the
     * partial unique index on {@code selected=true}.
     *
     * @throws JokeNotFoundException if no joke with this id exists
     * @throws JokeVersionConflictException if jokeVersion is stale
     * @throws JokeVersionNotFoundException if versionId does not exist under this joke
     */
    @Transactional
    JokeDetail restoreVersion(long jokeId, long versionId, long jokeVersion) {
        Joke joke = jokeRepository.findById(jokeId).orElseThrow(() -> new JokeNotFoundException(jokeId));
        if (joke.getVersion() != jokeVersion) {
            throw new JokeVersionConflictException(jokeId, jokeVersion, joke.getVersion());
        }
        JokeVersion target = repository.findById(versionId)
                .filter(v -> v.getJokeId().equals(jokeId))
                .orElseThrow(() -> new JokeVersionNotFoundException(versionId));

        // No-op: content and boundary already match the target version
        if (target.getContent().equals(joke.getContent())
                && Objects.equals(target.getPunchlineStart(), joke.getPunchlineStart())) {
            List<Punchline> punchlines = punchlineRepository.findAllByJokeIdOrderByCreatedAtAscIdAsc(jokeId);
            return JokeDetail.from(joke, punchlines, tagRepository.findNormalizedNamesByJokeId(jokeId));
        }

        snapshot(joke, "BEFORE_RESTORE");

        Instant now = Instant.now();
        joke.setEditorContent(target.getContent(), target.getPunchlineStart(), now);

        // Derive the ending from the restored content (mirrors frontend endingFromDetail).
        // punchlineStart is a Unicode code-point offset; convert to UTF-16 index to substring.
        String restoredContent = target.getContent();
        Integer restoredPs = target.getPunchlineStart();
        String ending;
        if (restoredPs == null) {
            ending = "";
        } else {
            int utf16Offset = restoredContent.offsetByCodePoints(0, restoredPs);
            ending = restoredContent.substring(utf16Offset);
        }

        Optional<Punchline> matchedPunchline = ending.isEmpty()
                ? Optional.empty()
                : punchlineRepository.findByJokeIdAndContent(jokeId, ending);

        Optional<Punchline> currentlySelected = punchlineRepository.findByJokeIdAndSelectedTrue(jokeId);

        if (matchedPunchline.isPresent()) {
            Punchline matched = matchedPunchline.get();
            // Deselect the currently selected punchline when it differs from the match, then
            // flush so the unique-index slot is free before we set the new selected=true.
            currentlySelected
                    .filter(p -> !p.getId().equals(matched.getId()))
                    .ifPresent(p -> p.setSelected(false));
            punchlineRepository.flush();
            matched.setSelected(true);
        } else {
            currentlySelected.ifPresent(p -> p.setSelected(false));
            punchlineRepository.flush();
        }

        punchlineRepository.flush();
        List<Punchline> punchlines = punchlineRepository.findAllByJokeIdOrderByCreatedAtAscIdAsc(jokeId);
        return JokeDetail.from(joke, punchlines, tagRepository.findNormalizedNamesByJokeId(jokeId));
    }
}
