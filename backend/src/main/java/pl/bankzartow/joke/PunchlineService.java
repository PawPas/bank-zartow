package pl.bankzartow.joke;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.bankzartow.arena.CandidateWriteService;
import pl.bankzartow.common.GenerationCandidateLookup;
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
    private final JokeVersionService jokeVersionService;
    private final GenerationCandidateLookup generationCandidateLookup;

    PunchlineService(JokeRepository jokeRepository, PunchlineRepository punchlineRepository,
                     TagRepository tagRepository, CandidateWriteService candidateWriteService,
                     JokeVersionService jokeVersionService,
                     GenerationCandidateLookup generationCandidateLookup) {
        this.jokeRepository = jokeRepository;
        this.punchlineRepository = punchlineRepository;
        this.tagRepository = tagRepository;
        this.candidateWriteService = candidateWriteService;
        this.jokeVersionService = jokeVersionService;
        this.generationCandidateLookup = generationCandidateLookup;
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
        return addPunchline(jokeId, rawContent, jokeVersion, ownerUserId, null);
    }

    @Transactional
    JokeDetail addPunchline(long jokeId, String rawContent, long jokeVersion, String ownerUserId,
                            Long candidateId) {
        Joke joke = jokeRepository.findById(jokeId).orElseThrow(() -> new JokeNotFoundException(jokeId));
        if (joke.getVersion() != jokeVersion) {
            throw new JokeVersionConflictException(jokeId, jokeVersion, joke.getVersion());
        }
        String content = TextNormalizer.normalize(rawContent);
        if (content.isEmpty()) {
            throw new BlankPunchlineContentException();
        }
        String origin;
        Long sourceCandidateId = null;
        if (candidateId != null) {
            sourceCandidateId = candidateId;
            Optional<String> sourceContent = generationCandidateLookup.findPunchlineContent(candidateId);
            if (sourceContent.isPresent()) {
                String normalizedSource = TextNormalizer.normalize(sourceContent.get());
                origin = normalizedSource.equals(content) ? "AI" : "AI_EDITED";
            } else {
                // Source candidate no longer exists (retention cleaned it up);
                // set origin=AI optimistically since the client supplied a candidateId.
                origin = "AI";
            }
        } else {
            origin = "USER";
        }
        long count = punchlineRepository.countByJokeId(jokeId);
        boolean isFirst = count == 0;
        punchlineRepository.save(new Punchline(jokeId, content, isFirst, Instant.now(), origin, sourceCandidateId));
        joke.touch(Instant.now());
        // Flush all dirty entities (new punchline INSERT, joke UPDATE) so that
        // joke.getVersion() reflects the bumped value and the SELECT below sees the
        // new punchline row.
        punchlineRepository.flush();
        candidateWriteService.saveOrFindForBankEntry(ownerUserId, jokeId, extractSetup(joke), content);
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

        // Compute new content = intro (from current split) + newly selected punchline.
        // Mirrors frontend joinIntroAndPunchline: insert one space when neither side
        // already carries trailing/leading whitespace to avoid run-on joins.
        String currentContent = joke.getContent();
        Integer ps = joke.getPunchlineStart();
        String intro;
        if (ps == null) {
            intro = currentContent;
        } else {
            int utf16Offset = currentContent.offsetByCodePoints(0, ps);
            intro = currentContent.substring(0, utf16Offset);
        }
        String punchlineContent = target.getContent();
        String newContent;
        if (intro.isEmpty() || punchlineContent.isEmpty()) {
            newContent = intro + punchlineContent;
        } else {
            boolean needsSpace = !Character.isWhitespace(intro.charAt(intro.length() - 1))
                    && !Character.isWhitespace(punchlineContent.charAt(0));
            newContent = needsSpace ? intro + " " + punchlineContent : intro + punchlineContent;
        }
        // punchlineStart = code-point offset where punchlineContent starts in newContent.
        // Computed by subtracting the UTF-16 length of punchlineContent from the total,
        // then counting code points up to that position — handles supplementary chars correctly.
        int punchlineUtf16Start = newContent.length() - punchlineContent.length();
        int newPunchlineStart = newContent.codePointCount(0, punchlineUtf16Start);
        Instant now = Instant.now();
        // Snapshot the old state before overwriting, but only when content actually changes.
        // Re-selecting the same punchline when nothing differs must not leave a redundant row.
        if (!newContent.equals(currentContent) || !Objects.equals(newPunchlineStart, ps)) {
            jokeVersionService.snapshot(joke, "BEFORE_SELECT");
        }
        joke.setEditorContent(newContent, newPunchlineStart, now);
        // Flush all dirty entities (B.selected=true, joke UPDATE) so that
        // joke.getVersion() reflects the bumped value and the SELECT below sees the
        // correct selected flags via the L1 cache and the committed DB state.
        punchlineRepository.flush();
        List<Punchline> punchlines = punchlineRepository.findAllByJokeIdOrderByCreatedAtAscIdAsc(jokeId);
        return JokeDetail.from(joke, punchlines, tagRepository.findNormalizedNamesByJokeId(jokeId));
    }
}
