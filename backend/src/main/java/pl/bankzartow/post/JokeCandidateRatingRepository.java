package pl.bankzartow.post;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface JokeCandidateRatingRepository extends JpaRepository<JokeCandidateRating, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM JokeCandidateRating r WHERE r.ownerUserId = :owner AND r.candidateId = :candidateId")
    Optional<JokeCandidateRating> lockByOwnerAndCandidate(@Param("owner") String ownerUserId,
                                                           @Param("candidateId") long candidateId);

    List<JokeCandidateRating> findByOwnerUserIdOrderByCreatedAtDesc(String ownerUserId);
}
