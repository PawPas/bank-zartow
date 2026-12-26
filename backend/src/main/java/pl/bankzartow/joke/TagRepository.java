package pl.bankzartow.joke;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface TagRepository extends JpaRepository<Tag, Long> {

    Optional<Tag> findByName(String name);

    @Query("SELECT t.name FROM Tag t WHERE t.id IN " +
           "(SELECT jt.tagId FROM JokeTag jt WHERE jt.jokeId = :jokeId) " +
           "ORDER BY t.name")
    List<String> findNormalizedNamesByJokeId(@Param("jokeId") long jokeId);
}
