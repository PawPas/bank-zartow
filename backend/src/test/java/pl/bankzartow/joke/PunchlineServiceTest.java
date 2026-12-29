package pl.bankzartow.joke;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import pl.bankzartow.arena.CandidateWriteService;
import pl.bankzartow.common.GenerationCandidateLookup;

/**
 * Unit coverage for {@link PunchlineService#deletePunchline}. No Spring context
 * and no database — repositories are mocked so each rule is tested in isolation.
 */
@ExtendWith(MockitoExtension.class)
class PunchlineServiceTest {

    @Mock
    private JokeRepository jokeRepository;

    @Mock
    private PunchlineRepository punchlineRepository;

    @Mock
    private TagRepository tagRepository;

    @Mock
    private CandidateWriteService candidateWriteService;

    @Mock
    private JokeVersionService jokeVersionService;

    @Mock
    private GenerationCandidateLookup generationCandidateLookup;

    private static Joke persistedJoke(long version) {
        Joke joke = new Joke("content", Instant.parse("2026-11-20T10:00:00Z"));
        ReflectionTestUtils.setField(joke, "id", 1L);
        ReflectionTestUtils.setField(joke, "version", version);
        return joke;
    }

    private static Punchline persistedPunchline(long id, long jokeId, boolean selected) {
        Punchline p = new Punchline(jokeId, "puenta", selected, Instant.parse("2026-11-20T10:00:00Z"));
        ReflectionTestUtils.setField(p, "id", id);
        return p;
    }

    @Test
    void deletePunchlineRemovesItAndReturnsUpdatedDetail() {
        PunchlineService service = new PunchlineService(jokeRepository, punchlineRepository, tagRepository, candidateWriteService, jokeVersionService, generationCandidateLookup);
        Joke joke = persistedJoke(2L);
        Punchline punchline = persistedPunchline(10L, 1L, false);
        when(jokeRepository.findById(1L)).thenReturn(Optional.of(joke));
        when(punchlineRepository.findById(10L)).thenReturn(Optional.of(punchline));
        when(punchlineRepository.findAllByJokeIdOrderByCreatedAtAscIdAsc(1L)).thenReturn(List.of());
        when(tagRepository.findNormalizedNamesByJokeId(1L)).thenReturn(List.of());

        JokeDetail result = service.deletePunchline(1L, 10L, 2L);

        verify(punchlineRepository).delete(punchline);
        assertThat(result.punchlines()).isEmpty();
    }

    @Test
    void deletePunchlineRejectsStaleJokeVersionWithoutDeleting() {
        PunchlineService service = new PunchlineService(jokeRepository, punchlineRepository, tagRepository, candidateWriteService, jokeVersionService, generationCandidateLookup);
        Joke joke = persistedJoke(3L);
        when(jokeRepository.findById(1L)).thenReturn(Optional.of(joke));

        assertThatThrownBy(() -> service.deletePunchline(1L, 10L, 2L))
                .isInstanceOf(JokeVersionConflictException.class);

        verify(punchlineRepository, never()).delete(any());
    }

    @Test
    void deletePunchlineThrowsNotFoundForMissingJoke() {
        PunchlineService service = new PunchlineService(jokeRepository, punchlineRepository, tagRepository, candidateWriteService, jokeVersionService, generationCandidateLookup);
        when(jokeRepository.findById(42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.deletePunchline(42L, 10L, 0L))
                .isInstanceOf(JokeNotFoundException.class);

        verify(punchlineRepository, never()).delete(any());
    }

    @Test
    void deletePunchlineThrowsNotFoundForNonExistentPunchline() {
        PunchlineService service = new PunchlineService(jokeRepository, punchlineRepository, tagRepository, candidateWriteService, jokeVersionService, generationCandidateLookup);
        Joke joke = persistedJoke(2L);
        when(jokeRepository.findById(1L)).thenReturn(Optional.of(joke));
        when(punchlineRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.deletePunchline(1L, 99L, 2L))
                .isInstanceOf(PunchlineNotFoundException.class);

        verify(punchlineRepository, never()).delete(any());
    }

    @Test
    void deletePunchlineThrowsNotFoundForPunchlineOfAnotherJoke() {
        PunchlineService service = new PunchlineService(jokeRepository, punchlineRepository, tagRepository, candidateWriteService, jokeVersionService, generationCandidateLookup);
        Joke joke = persistedJoke(2L);
        // Punchline belongs to joke 99, not joke 1.
        Punchline foreign = persistedPunchline(10L, 99L, false);
        when(jokeRepository.findById(1L)).thenReturn(Optional.of(joke));
        when(punchlineRepository.findById(10L)).thenReturn(Optional.of(foreign));

        assertThatThrownBy(() -> service.deletePunchline(1L, 10L, 2L))
                .isInstanceOf(PunchlineNotFoundException.class);

        verify(punchlineRepository, never()).delete(any());
    }

    @Test
    void deletingSelectedPunchlineLeavesRemainingPunchlinesUnselected() {
        PunchlineService service = new PunchlineService(jokeRepository, punchlineRepository, tagRepository, candidateWriteService, jokeVersionService, generationCandidateLookup);
        Joke joke = persistedJoke(2L);
        Punchline selected = persistedPunchline(10L, 1L, true);
        Punchline other = persistedPunchline(11L, 1L, false);
        when(jokeRepository.findById(1L)).thenReturn(Optional.of(joke));
        when(punchlineRepository.findById(10L)).thenReturn(Optional.of(selected));
        // After deletion the selected punchline is gone; only the other remains, unselected.
        when(punchlineRepository.findAllByJokeIdOrderByCreatedAtAscIdAsc(1L)).thenReturn(List.of(other));
        when(tagRepository.findNormalizedNamesByJokeId(1L)).thenReturn(List.of());

        JokeDetail result = service.deletePunchline(1L, 10L, 2L);

        verify(punchlineRepository).delete(selected);
        assertThat(result.punchlines()).hasSize(1);
        assertThat(result.punchlines().get(0).selected())
                .as("remaining punchline is not auto-selected after deletion of the selected one")
                .isFalse();
    }

    @Test
    void deletingLastPunchlineLeavesEmptyList() {
        PunchlineService service = new PunchlineService(jokeRepository, punchlineRepository, tagRepository, candidateWriteService, jokeVersionService, generationCandidateLookup);
        Joke joke = persistedJoke(2L);
        Punchline only = persistedPunchline(10L, 1L, true);
        when(jokeRepository.findById(1L)).thenReturn(Optional.of(joke));
        when(punchlineRepository.findById(10L)).thenReturn(Optional.of(only));
        when(punchlineRepository.findAllByJokeIdOrderByCreatedAtAscIdAsc(1L)).thenReturn(List.of());
        when(tagRepository.findNormalizedNamesByJokeId(1L)).thenReturn(List.of());

        JokeDetail result = service.deletePunchline(1L, 10L, 2L);

        verify(punchlineRepository).delete(only);
        assertThat(result.punchlines()).isEmpty();
    }
}
