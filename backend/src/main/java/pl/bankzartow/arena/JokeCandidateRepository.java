package pl.bankzartow.arena;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JokeCandidateRepository extends JpaRepository<JokeCandidate, Long> {

    List<JokeCandidate> findByOwnerUserId(String ownerUserId);

    List<JokeCandidate> findByOwnerUserIdAndLanguage(String ownerUserId, String language);

    Optional<JokeCandidate> findByOwnerUserIdAndContentHash(String ownerUserId, String contentHash);
}
