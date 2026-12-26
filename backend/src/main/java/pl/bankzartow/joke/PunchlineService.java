package pl.bankzartow.joke;

import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.bankzartow.arena.CandidateWriteService;
import pl.bankzartow.common.TextNormalizer;

/**
 * Application logic for alternate punchlines (epic E1, task T-018). Knows nothing
 * about HTTP (CONVENTIONS.md). Both mutating operations bump the joke's optimistic-lock
 * version so concurrent edits conflict with 409 instead of overwriting silently.
 */
@Service
class PunchlineService {

    private final JokeRepository jokeRepository;
    private final PunchlineRepository punchlineRepository;
    private final TagRepository tagRepository;
    private final CandidateWriteService candidateWriteService;

    PunchlineService(JokeRepository jokeRepository, PunchlineRepository punchlineRepository,
                     TagRepository tagRepository, CandidateWriteService candidateWriteService) {
        this.jokeRepository = jokeRepository;
        this.punchlineRepository = punchlineRepository;
        this.tagRepository = tagRepository;
        this.candidateWriteService = candidateWriteService;
    }

    @Transactional(readOnly = true)
    List<Punchline> findByJokeId(long jokeId) {
        return punchlineRepository.findAllByJokeIdOrderByCreatedAtAscIdAsc(jokeId);
    }

    /**
     * Adds an alternate punchline to a joke. The first punchline added to a joke
     * becomes selected automatically; subsequent ones are not selected. Bumps the
     * joke's version so a concurrent edit to the same joke conflicts with 409.
     * Returns the full {@link JokeDetail} with the updated punchline list and the
     * bumped version, all read within the same transaction for consistency.
     *
     * @throws JokeNotFoundException if no joke with this id exists
     * @throws JokeVersionConflictException if jokeVersion is stale
     * @throws BlankPunchlineContentException if content is blank after normalization
     */
    @Transactional
    JokeDetail addPunchline(long jokeId, String rawContent, long jokeVersion, String ownerUserId) {
        Joke joke = jokeRepository.findById(jokeId).orElseThrow(() -> new JokeNotFoundException(jokeId));
        if (joke.getVersion() != jokeVersion) {
            throw new JokeVersionConflictException(jokeId, jokeVersion, joke.getVersion());
        }
        String content = TextNormalizer.normalize(rawContent);
        if (content.isEmpty()) {
            throw new BlankPunchlineContentException();
        }
        long count = punchlineRepository.countByJokeId(jokeId);
        boolean isFirst = count == 0;
        punchlineRepository.save(new Punchline(jokeId, content, isFirst, Instant.now()));
        joke.touch(Instant.now());
        // Flush all dirty entities (new punchline INSERT, joke UPDATE) so that
        // joke.getVersion() reflects the bumped value and the SELECT below sees the
        // new punchline row.
        punchlineRepository.flush();
        candidateWriteService.saveOrFindForBankEntry(ownerUserId, jokeId, extractSetup(joke), content);
        List<Punchline> punchlines = punchlineRepository.findAllByJokeIdOrderByCreatedAtAscIdAsc(jokeId);
        return JokeDetail.from(joke, punchlines, tagRepository.findNormalizedNamesByJokeId(jokeId));
    }

    /**
     * Adds multiple alternate punchlines to a joke in a single atomic transaction.
     * The version is checked once up front; a stale version rejects the entire batch
     * with 409 and no rows are written. All contents are normalised and validated
     * before any INSERT — a blank content in the batch rejects all with 400.
     *
     * <p>The first punchline in the batch becomes selected automatically only when
     * the joke had no punchlines at all before this call; subsequent items in the
     * batch, and all items when existing punchlines are present, are not selected.
     *
     * <p>An empty {@code rawContents} list is a no-op: returns the current
     * {@link JokeDetail} unchanged (no version bump, no writes).
     *
     * @throws JokeNotFoundException if no joke with this id exists
     * @throws JokeVersionConflictException if jokeVersion is stale
     * @throws BlankPunchlineContentException if any content is blank after normalization
     */
    @Transactional
    JokeDetail addPunchlinesBulk(long jokeId, List<String> rawContents, long jokeVersion,
                                 String ownerUserId) {
        Joke joke = jokeRepository.findById(jokeId).orElseThrow(() -> new JokeNotFoundException(jokeId));

        if (rawContents.isEmpty()) {
            List<Punchline> punchlines = punchlineRepository.findAllByJokeIdOrderByCreatedAtAscIdAsc(jokeId);
            return JokeDetail.from(joke, punchlines, tagRepository.findNormalizedNamesByJokeId(jokeId));
        }

        if (joke.getVersion() != jokeVersion) {
            throw new JokeVersionConflictException(jokeId, jokeVersion, joke.getVersion());
        }

        List<String> contents = rawContents.stream()
                .map(TextNormalizer::normalize)
                .toList();

        if (contents.stream().anyMatch(String::isEmpty)) {
            throw new BlankPunchlineContentException();
        }

        long existingCount = punchlineRepository.countByJokeId(jokeId);
        for (int i = 0; i < contents.size(); i++) {
            boolean isFirst = (i == 0) && (existingCount == 0);
            punchlineRepository.save(new Punchline(jokeId, contents.get(i), isFirst, Instant.now()));
        }

        joke.touch(Instant.now());
        punchlineRepository.flush();

        String setup = extractSetup(joke);
        for (String content : contents) {
            candidateWriteService.saveOrFindForBankEntry(ownerUserId, jokeId, setup, content);
        }

        List<Punchline> punchlines = punchlineRepository.findAllByJokeIdOrderByCreatedAtAscIdAsc(jokeId);
        return JokeDetail.from(joke, punchlines, tagRepository.findNormalizedNamesByJokeId(jokeId));
    }

    private static String extractSetup(Joke joke) {
        Integer splitStart = joke.getPunchlineStart();
        if (splitStart == null) {
            return joke.getContent();
        }
        String content = joke.getContent();
        int utf16Offset = content.offsetByCodePoints(0, splitStart);
        return content.substring(0, utf16Offset);
    }

    /**
     * Deletes an alternate punchline from a joke. If the deleted punchline was
     * selected, no other punchline is selected automatically — the user must
     * explicitly choose a replacement. Bumps the joke's version so concurrent
     * edits conflict deterministically with 409. Returns the full
     * {@link JokeDetail} with the remaining punchlines and the bumped version.
     *
     * @throws JokeNotFoundException if no joke with this id exists
     * @throws PunchlineNotFoundException if the punchline does not exist under this joke
     * @throws JokeVersionConflictException if jokeVersion is stale
     */
    @Transactional
    JokeDetail deletePunchline(long jokeId, long punchlineId, long jokeVersion) {
        Joke joke = jokeRepository.findById(jokeId).orElseThrow(() -> new JokeNotFoundException(jokeId));
        if (joke.getVersion() != jokeVersion) {
            throw new JokeVersionConflictException(jokeId, jokeVersion, joke.getVersion());
        }
        Punchline target = punchlineRepository.findById(punchlineId)
                .filter(p -> p.getJokeId().equals(jokeId))
                .orElseThrow(() -> new PunchlineNotFoundException(punchlineId));

        punchlineRepository.delete(target);
        joke.touch(Instant.now());
        punchlineRepository.flush();
        List<Punchline> punchlines = punchlineRepository.findAllByJokeIdOrderByCreatedAtAscIdAsc(jokeId);
        return JokeDetail.from(joke, punchlines, tagRepository.findNormalizedNamesByJokeId(jokeId));
    }

    /**
     * Sets the given punchline as the selected one for its joke, deselecting the
     * previous one first. The punchline must belong to the joke. The joke version
     * is checked and bumped so concurrent edits conflict deterministically with 409.
     * Returns the full {@link JokeDetail} with the updated selected flags and bumped
     * version, all read within the same transaction for consistency.
     *
     * <p>The previous selection is deselected and flushed before the new selection
     * is written, so the partial unique index (one selected per joke) is never
     * violated within the transaction.
     *
     * @throws JokeNotFoundException if no joke with this id exists
     * @throws PunchlineNotFoundException if the punchline does not exist under this joke
     * @throws JokeVersionConflictException if jokeVersion is stale
     */
    @Transactional
    JokeDetail selectPunchline(long jokeId, long punchlineId, long jokeVersion) {
        Joke joke = jokeRepository.findById(jokeId).orElseThrow(() -> new JokeNotFoundException(jokeId));
        if (joke.getVersion() != jokeVersion) {
            throw new JokeVersionConflictException(jokeId, jokeVersion, joke.getVersion());
        }
        Punchline target = punchlineRepository.findById(punchlineId)
                .filter(p -> p.getJokeId().equals(jokeId))
                .orElseThrow(() -> new PunchlineNotFoundException(punchlineId));

        // Deselect the currently selected punchline (if it differs from target),
        // then flush immediately so the unique index slot is free before we set the
        // new selected=true in the same transaction.
        punchlineRepository.findByJokeIdAndSelectedTrue(jokeId)
                .filter(p -> !p.getId().equals(punchlineId))
                .ifPresent(p -> p.setSelected(false));
        punchlineRepository.flush();

        target.setSelected(true);
        joke.touch(Instant.now());
        // Flush all dirty entities (B.selected=true, joke UPDATE) so that
        // joke.getVersion() reflects the bumped value and the SELECT below sees the
        // correct selected flags via the L1 cache and the committed DB state.
        punchlineRepository.flush();
        List<Punchline> punchlines = punchlineRepository.findAllByJokeIdOrderByCreatedAtAscIdAsc(jokeId);
        return JokeDetail.from(joke, punchlines, tagRepository.findNormalizedNamesByJokeId(jokeId));
    }
}
