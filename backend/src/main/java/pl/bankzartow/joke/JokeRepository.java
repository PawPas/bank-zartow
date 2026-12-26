package pl.bankzartow.joke;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JokeRepository extends JpaRepository<Joke, Long> {

    /**
     * All jokes, newest first. {@code id} breaks ties so jokes created within the
     * same instant keep a stable, deterministic order (matching the supporting
     * index in {@code V2__joke.sql}).
     */
    List<Joke> findAllByOrderByCreatedAtDescIdDesc();

    /**
     * Filtered and paginated joke list. Both {@code status} and {@code tagName} are
     * optional (pass {@code null} to skip that filter). The sort order is applied via
     * the {@link Pageable} argument — callers must pass {@code createdAt DESC, id DESC}.
     */
    @Query(value = "SELECT j FROM Joke j WHERE (:status IS NULL OR j.status = :status) " +
                   "AND (:tagName IS NULL OR EXISTS (" +
                   "  SELECT jt FROM JokeTag jt WHERE jt.jokeId = j.id AND jt.tagId IN (" +
                   "    SELECT t.id FROM Tag t WHERE t.name = :tagName)))",
           countQuery = "SELECT COUNT(j) FROM Joke j WHERE (:status IS NULL OR j.status = :status) " +
                        "AND (:tagName IS NULL OR EXISTS (" +
                        "  SELECT jt FROM JokeTag jt WHERE jt.jokeId = j.id AND jt.tagId IN (" +
                        "    SELECT t.id FROM Tag t WHERE t.name = :tagName)))")
    Page<Joke> findFiltered(@Param("status") String status,
                            @Param("tagName") String tagName,
                            Pageable pageable);
}
