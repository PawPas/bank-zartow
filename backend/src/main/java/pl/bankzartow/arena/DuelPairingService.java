package pl.bankzartow.arena;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Service;

/**
 * Selects a random pair of candidates for an arena duel (task T-044).
 *
 * <p>Only ARENA_JOKES mode is supported in MVP (D-AR-2). Candidates are filtered
 * to the requesting owner and language 'pl'. Pairs with identical setup+punchline
 * are rejected. A/B slot assignment is randomised on each call.
 *
 * <p>This call does NOT persist a JokeComparison — the duelId returned is a
 * session token for the frontend to pass to POST /vote (T-042).
 */
@Service
public class DuelPairingService {

    private final JokeCandidateRepository candidateRepository;

    public DuelPairingService(JokeCandidateRepository candidateRepository) {
        this.candidateRepository = candidateRepository;
    }

    CreateDuelResponse selectPair(ArenaMode mode, String ownerUserId) {
        if (mode != ArenaMode.ARENA_JOKES) {
            throw new UnsupportedArenaModeException(mode);
        }

        List<JokeCandidate> candidates =
                candidateRepository.findByOwnerUserIdAndLanguage(ownerUserId, "pl").stream()
                        .filter(c -> c.getStatus() != CandidateStatus.ARCHIVED)
                        .toList();

        if (candidates.size() < 2) {
            throw new NoPairsAvailableException();
        }

        List<JokeCandidate> shuffled = new ArrayList<>(candidates);
        Collections.shuffle(shuffled, ThreadLocalRandom.current());

        JokeCandidate first = null;
        JokeCandidate second = null;
        outer:
        for (int i = 0; i < shuffled.size() - 1; i++) {
            for (int j = i + 1; j < shuffled.size(); j++) {
                if (!sameContent(shuffled.get(i), shuffled.get(j))) {
                    first = shuffled.get(i);
                    second = shuffled.get(j);
                    break outer;
                }
            }
        }

        if (first == null) {
            throw new NoPairsAvailableException();
        }

        if (ThreadLocalRandom.current().nextBoolean()) {
            JokeCandidate tmp = first;
            first = second;
            second = tmp;
        }

        return new CreateDuelResponse(UUID.randomUUID(), toSlot(first), toSlot(second));
    }

    private static boolean sameContent(JokeCandidate a, JokeCandidate b) {
        return a.getSetup().equals(b.getSetup()) && a.getPunchline().equals(b.getPunchline());
    }

    private static CandidateSlot toSlot(JokeCandidate c) {
        return new CandidateSlot(c.getId(), c.getSetup(), c.getPunchline());
    }
}
