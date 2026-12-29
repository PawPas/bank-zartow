package pl.bankzartow.joke;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JokeVersionRepository extends JpaRepository<JokeVersion, Long> {

    long countByJokeId(long jokeId);

    List<JokeVersion> findAllByJokeIdOrderByCreatedAtDescIdDesc(long jokeId);

    Page<JokeVersion> findByJokeIdOrderByCreatedAtDescIdDesc(long jokeId, Pageable pageable);

    /** Returns the id of the most recently created version snapshot for a joke, or empty if none. */
    @Query("SELECT MAX(v.id) FROM JokeVersion v WHERE v.jokeId = :jokeId")
    Optional<Long> findMaxIdByJokeId(@Param("jokeId") long jokeId);

    /** Returns the createdAt of the most recent version snapshot for a joke, or empty if none. */
    @Query("SELECT MAX(v.createdAt) FROM JokeVersion v WHERE v.jokeId = :jokeId")
    Optional<java.time.Instant> findMostRecentCreatedAt(@Param("jokeId") long jokeId);
}
