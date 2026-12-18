package pl.bankzartow.arena;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EvaluationSetService {

    private static final List<ComparisonResult> RESOLVED =
            List.of(ComparisonResult.A_WINS, ComparisonResult.B_WINS);

    private final JokeComparisonRepository comparisonRepository;
    private final JokeCandidateRepository candidateRepository;

    public EvaluationSetService(
            JokeComparisonRepository comparisonRepository,
            JokeCandidateRepository candidateRepository) {
        this.comparisonRepository = comparisonRepository;
        this.candidateRepository = candidateRepository;
    }

    @Transactional(readOnly = true)
    public List<EvaluationPair> readResolvedComparisons(
            String ownerUserId, ArenaMode mode, String rankingScope) {
        List<JokeComparison> comparisons = comparisonRepository
                .findByOwnerUserIdAndArenaModeAndRankingScopeAndResultIn(
                        ownerUserId, mode, rankingScope, RESOLVED);

        Set<Long> allIds = comparisons.stream()
                .flatMap(c -> Stream.of(c.getCandidateAId(), c.getCandidateBId()))
                .collect(Collectors.toSet());

        Map<Long, JokeCandidate> byId = candidateRepository.findAllById(allIds).stream()
                .collect(Collectors.toMap(JokeCandidate::getId, c -> c));

        return comparisons.stream()
                .filter(c -> isEligible(c.getCandidateAId(), byId) && isEligible(c.getCandidateBId(), byId))
                .map(c -> toEvaluationPair(c, byId))
                .toList();
    }

    private boolean isEligible(Long candidateId, Map<Long, JokeCandidate> byId) {
        JokeCandidate candidate = byId.get(candidateId);
        return candidate != null && candidate.getStatus() != CandidateStatus.ARCHIVED;
    }

    private EvaluationPair toEvaluationPair(JokeComparison c, Map<Long, JokeCandidate> byId) {
        JokeCandidate a = byId.get(c.getCandidateAId());
        JokeCandidate b = byId.get(c.getCandidateBId());
        return new EvaluationPair(
                c.getDuelId(),
                a.getSetup(), a.getPunchline(),
                b.getSetup(), b.getPunchline(),
                c.getResult(),
                c.getArenaMode(),
                c.getRankingScope(),
                c.getCreatedAt());
    }
}
