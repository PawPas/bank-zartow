package pl.bankzartow.post;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface JokeCandidateRatingRepository extends JpaRepository<JokeCandidateRating, UUID> {

    List<JokeCandidateRating> findByOwnerUserIdOrderByCreatedAtDesc(String ownerUserId);
}
