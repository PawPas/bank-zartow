package pl.bankzartow.post;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GenerationJobRepository extends JpaRepository<GenerationJob, String> {

    List<GenerationJob> findByJokeId(Long jokeId);

    Optional<GenerationJob> findFirstByJokeIdAndOwnerUserIdAndInputVersionHashAndStatus(
            Long jokeId, String ownerUserId, String inputVersionHash, GenerationJobStatus status);

    Optional<GenerationJob> findFirstByJokeIdAndOwnerUserIdAndStatusOrderByStartedAtDesc(
            Long jokeId, String ownerUserId, GenerationJobStatus status);

    @Modifying
    @Query("UPDATE GenerationJob j SET j.status = :failed, j.errorType = :errorType, j.finishedAt = :finishedAt WHERE j.status = :running")
    int markAllRunningAsFailed(@Param("failed") GenerationJobStatus failed,
                               @Param("running") GenerationJobStatus running,
                               @Param("errorType") String errorType,
                               @Param("finishedAt") Instant finishedAt);
}
