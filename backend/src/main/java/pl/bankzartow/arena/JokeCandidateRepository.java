package pl.bankzartow.arena;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JokeCandidateRepository extends JpaRepository<JokeCandidate, Long> {

    List<JokeCandidate> findByOwnerUserId(String ownerUserId);
}
