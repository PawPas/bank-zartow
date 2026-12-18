package pl.bankzartow.arena;

import java.time.Clock;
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
 * <p>Persists an {@link ArenaDuel} row on each successful pair selection so that the
 * mode is authoritatively recorded and can be retrieved at vote time (T-058).
 * This prevents ARENA_JOKES duels from being misclassified as ARENA_PUNCHLINES when
 * two candidates happen to share a setupGroupId (a valid ARENA_JOKES pairing).
 */
@Service
public class DuelPairingService {

    private final JokeCandidateRepository candidateRepository;
    private final ArenaDuelRepository arenaDuelRepository;
    private final Clock clock;

    public DuelPairingService(JokeCandidateRepository candidateRepository,
                              ArenaDuelRepository arenaDuelRepository,
                              Clock clock) {
        this.candidateRepository = candidateRepository;
        this.arenaDuelRepository = arenaDuelRepository;
        this.clock = clock;
    }

    CreateDuelResponse selectPair(ArenaMode mode, String ownerUserId) {
        List<JokeCandidate> candidates =
                candidateRepository.findByOwnerUserIdAndLanguage(ownerUserId, "pl").stream()
                        .filter(c -> c.getStatus() != CandidateStatus.ARCHIVED)
                        .toList();

        JokeCandidate first;
        JokeCandidate second;
        if (mode == ArenaMode.ARENA_JOKES) {
            JokeCandidate[] pair = selectJokesPair(candidates);
            first = pair[0];
            second = pair[1];
        } else if (mode == ArenaMode.ARENA_PUNCHLINES) {
            JokeCandidate[] pair = selectPunchlinesPair(candidates);
            first = pair[0];
            second = pair[1];
        } else {
            throw new UnsupportedArenaModeException(mode);
        }

        UUID duelId = UUID.randomUUID();
        arenaDuelRepository.save(new ArenaDuel(duelId, ownerUserId, mode,
                first.getId(), second.getId(), clock.instant()));
        return randomizeAndWrap(duelId, mode, first, second);
    }

    private static JokeCandidate[] selectJokesPair(List<JokeCandidate> candidates) {
        if (candidates.size() < 2) {
            throw new NoPairsAvailableException();
        }

        List<JokeCandidate> shuffled = new ArrayList<>(candidates);
        Collections.shuffle(shuffled, ThreadLocalRandom.current());

        for (int i = 0; i < shuffled.size() - 1; i++) {
            for (int j = i + 1; j < shuffled.size(); j++) {
                if (!sameContent(shuffled.get(i), shuffled.get(j))) {
                    return new JokeCandidate[]{shuffled.get(i), shuffled.get(j)};
                }
            }
        }

        throw new NoPairsAvailableException();
    }

    private static JokeCandidate[] selectPunchlinesPair(List<JokeCandidate> candidates) {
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

        for (int i = 0; i < shuffled.size() - 1; i++) {
            for (int j = i + 1; j < shuffled.size(); j++) {
                if (!shuffled.get(i).getPunchline().equals(shuffled.get(j).getPunchline())) {
                    return new JokeCandidate[]{shuffled.get(i), shuffled.get(j)};
                }
            }
        }

        throw new NoPairsAvailableException();
    }

    private static CreateDuelResponse randomizeAndWrap(UUID duelId, ArenaMode mode,
                                                       JokeCandidate first, JokeCandidate second) {
        if (ThreadLocalRandom.current().nextBoolean()) {
            JokeCandidate tmp = first;
            first = second;
            second = tmp;
        }
        return new CreateDuelResponse(duelId, mode, toSlot(first), toSlot(second));
    }

    private static boolean sameContent(JokeCandidate a, JokeCandidate b) {
        return a.getSetup().equals(b.getSetup()) && a.getPunchline().equals(b.getPunchline());
    }

    private static CandidateSlot toSlot(JokeCandidate c) {
        return new CandidateSlot(c.getId(), c.getSetup(), c.getPunchline());
    }
}
