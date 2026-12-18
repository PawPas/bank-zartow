package pl.bankzartow.arena;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Selects a random pair of candidates for an arena duel (task T-044).
 *
 * <p>Supports ARENA_JOKES (any two candidates with different content) and
 * ARENA_PUNCHLINES (two candidates from the same setup_group_id with different punchlines).
 * A/B slot assignment is randomised on each call.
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
        List<JokeCandidate> candidates =
                candidateRepository.findByOwnerUserIdAndLanguage(ownerUserId, "pl").stream()
                        .filter(c -> c.getStatus() != CandidateStatus.ARCHIVED)
                        .toList();

        if (mode == ArenaMode.ARENA_JOKES) {
            return selectJokesPair(candidates);
        } else if (mode == ArenaMode.ARENA_PUNCHLINES) {
            return selectPunchlinesPair(candidates);
        } else {
            throw new UnsupportedArenaModeException(mode);
        }
    }

    private static CreateDuelResponse selectJokesPair(List<JokeCandidate> candidates) {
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

        return randomizeAndWrap(first, second);
    }

    private static CreateDuelResponse selectPunchlinesPair(List<JokeCandidate> candidates) {
        Map<String, List<JokeCandidate>> byGroup = candidates.stream()
                .filter(c -> c.getSetupGroupId() != null)
                .collect(Collectors.groupingBy(JokeCandidate::getSetupGroupId));

        List<List<JokeCandidate>> qualifyingGroups = new ArrayList<>();
        for (List<JokeCandidate> group : byGroup.values()) {
            long distinct = group.stream().map(JokeCandidate::getPunchline).distinct().count();
            if (distinct >= 2) {
                qualifyingGroups.add(group);
            }
        }

        if (qualifyingGroups.isEmpty()) {
            throw new NoPairsAvailableException();
        }

        Collections.shuffle(qualifyingGroups, ThreadLocalRandom.current());
        List<JokeCandidate> group = qualifyingGroups.getFirst();

        List<JokeCandidate> shuffled = new ArrayList<>(group);
        Collections.shuffle(shuffled, ThreadLocalRandom.current());

        JokeCandidate first = null;
        JokeCandidate second = null;
        outer:
        for (int i = 0; i < shuffled.size() - 1; i++) {
            for (int j = i + 1; j < shuffled.size(); j++) {
                if (!shuffled.get(i).getPunchline().equals(shuffled.get(j).getPunchline())) {
                    first = shuffled.get(i);
                    second = shuffled.get(j);
                    break outer;
                }
            }
        }

        if (first == null) {
            throw new NoPairsAvailableException();
        }

        return randomizeAndWrap(first, second);
    }

    private static CreateDuelResponse randomizeAndWrap(JokeCandidate first, JokeCandidate second) {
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
