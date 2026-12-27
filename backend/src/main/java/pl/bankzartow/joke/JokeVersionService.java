package pl.bankzartow.joke;

import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records immutable snapshots of joke content before mutating operations (T-123).
 * Each call joins the caller's existing transaction so the snapshot is atomically
 * rolled back if the outer operation fails (e.g. optimistic-lock conflict).
 */
@Service
class JokeVersionService {

    private final JokeVersionRepository repository;

    JokeVersionService(JokeVersionRepository repository) {
        this.repository = repository;
    }

    @Transactional
    void snapshot(Joke joke, String reason) {
        repository.save(new JokeVersion(joke.getId(), joke.getContent(), joke.getPunchlineStart(), reason, Instant.now()));
    }
}
