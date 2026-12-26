package pl.bankzartow.joke;

import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.bankzartow.common.TextNormalizer;

/**
 * Application logic for joke tags (epic E1, task T-016). Knows nothing about HTTP.
 * Both mutating operations bump the joke's optimistic-lock version so concurrent
 * edits conflict with 409 instead of overwriting silently.
 */
@Service
class TagService {

    private final JokeRepository jokeRepository;
    private final TagRepository tagRepository;
    private final JokeTagRepository jokeTagRepository;
    private final PunchlineRepository punchlineRepository;

    TagService(JokeRepository jokeRepository, TagRepository tagRepository,
               JokeTagRepository jokeTagRepository, PunchlineRepository punchlineRepository) {
        this.jokeRepository = jokeRepository;
        this.tagRepository = tagRepository;
        this.jokeTagRepository = jokeTagRepository;
        this.punchlineRepository = punchlineRepository;
    }

    /**
     * Adds a tag to a joke, creating the global tag entry if it does not exist yet.
     * Re-adding the same tag is idempotent: no duplicate is created and no error is
     * thrown, but the version is still checked first. Bumps the joke version only when
     * a new association is actually inserted.
     *
     * @throws JokeNotFoundException if no joke with this id exists
     * @throws JokeVersionConflictException if jokeVersion is stale
     * @throws BlankTagNameException if rawName is blank after normalisation
     */
    @Transactional
    JokeDetail addTag(long jokeId, String rawName, long jokeVersion) {
        Joke joke = jokeRepository.findById(jokeId).orElseThrow(() -> new JokeNotFoundException(jokeId));
        if (joke.getVersion() != jokeVersion) {
            throw new JokeVersionConflictException(jokeId, jokeVersion, joke.getVersion());
        }
        String name = TextNormalizer.normalizeTagName(rawName);
        if (name.isEmpty()) {
            throw new BlankTagNameException();
        }
        Tag tag = tagRepository.findByName(name)
                .orElseGet(() -> tagRepository.save(new Tag(name)));
        if (jokeTagRepository.findByJokeIdAndTagId(jokeId, tag.getId()).isEmpty()) {
            jokeTagRepository.save(new JokeTag(jokeId, tag.getId()));
            joke.touch(Instant.now());
            jokeTagRepository.flush();
        }
        List<String> tags = tagRepository.findNormalizedNamesByJokeId(jokeId);
        List<Punchline> punchlines = punchlineRepository.findAllByJokeIdOrderByCreatedAtAscIdAsc(jokeId);
        return JokeDetail.from(joke, punchlines, tags);
    }

    /**
     * Removes a tag from a joke. Removing a tag that is not associated with the joke
     * is a no-op (idempotent). The version is still checked first; a stale version
     * returns 409 without any change. The global Tag entry is never deleted even when
     * it becomes orphaned (out of scope for E1).
     *
     * @throws JokeNotFoundException if no joke with this id exists
     * @throws JokeVersionConflictException if jokeVersion is stale
     */
    @Transactional
    JokeDetail removeTag(long jokeId, String rawName, long jokeVersion) {
        Joke joke = jokeRepository.findById(jokeId).orElseThrow(() -> new JokeNotFoundException(jokeId));
        if (joke.getVersion() != jokeVersion) {
            throw new JokeVersionConflictException(jokeId, jokeVersion, joke.getVersion());
        }
        String name = TextNormalizer.normalizeTagName(rawName);
        tagRepository.findByName(name).ifPresent(tag ->
            jokeTagRepository.findByJokeIdAndTagId(jokeId, tag.getId()).ifPresent(jt -> {
                jokeTagRepository.delete(jt);
                joke.touch(Instant.now());
            })
        );
        jokeTagRepository.flush();
        List<String> tags = tagRepository.findNormalizedNamesByJokeId(jokeId);
        List<Punchline> punchlines = punchlineRepository.findAllByJokeIdOrderByCreatedAtAscIdAsc(jokeId);
        return JokeDetail.from(joke, punchlines, tags);
    }
}
