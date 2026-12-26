package pl.bankzartow.joke;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface JokeTagRepository extends JpaRepository<JokeTag, Long> {

    Optional<JokeTag> findByJokeIdAndTagId(long jokeId, long tagId);

    List<JokeTag> findAllByJokeId(long jokeId);
}
