package pl.bankzartow.joke;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface JokeVersionRepository extends JpaRepository<JokeVersion, Long> {

    long countByJokeId(long jokeId);

    List<JokeVersion> findAllByJokeIdOrderByCreatedAtDescIdDesc(long jokeId);

    Page<JokeVersion> findByJokeIdOrderByCreatedAtDescIdDesc(long jokeId, Pageable pageable);
}
