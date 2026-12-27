package pl.bankzartow.joke;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PunchlineRepository extends JpaRepository<Punchline, Long> {

    List<Punchline> findAllByJokeIdOrderByCreatedAtAscIdAsc(long jokeId);

    Optional<Punchline> findByJokeIdAndSelectedTrue(long jokeId);

    Optional<Punchline> findByJokeIdAndContent(long jokeId, String content);

    long countByJokeId(long jokeId);
}
