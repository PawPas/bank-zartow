package pl.bankzartow.arena;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserJokeRatingRepository extends JpaRepository<UserJokeRating, Long> {

    Optional<UserJokeRating> findByOwnerUserIdAndRankingScopeAndCandidateId(
            String ownerUserId, String rankingScope, Long candidateId);

    List<UserJokeRating> findByOwnerUserIdAndRankingScope(String ownerUserId, String rankingScope);

    Page<UserJokeRating> findByOwnerUserIdAndRankingScopeOrderByEloDescIdDesc(
            String ownerUserId, String rankingScope, Pageable pageable);
}
