package pl.bankzartow.arena;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RankingReadService {

    private final int provisionalThreshold;
    private final UserJokeRatingRepository ratingRepository;
    private final JokeCandidateRepository candidateRepository;

    public RankingReadService(
            @Value("${app.arena.provisional-comparison-threshold:5}") int provisionalThreshold,
            UserJokeRatingRepository ratingRepository,
            JokeCandidateRepository candidateRepository) {
        this.provisionalThreshold = provisionalThreshold;
        this.ratingRepository = ratingRepository;
        this.candidateRepository = candidateRepository;
    }

    @Transactional(readOnly = true)
    public Page<RankingEntry> getRankingForOwner(String ownerUserId, String rankingScope, Pageable pageable) {
        Page<UserJokeRating> ratingsPage = ratingRepository
                .findByOwnerUserIdAndRankingScopeOrderByEloDescIdDesc(ownerUserId, rankingScope, pageable);

        List<Long> candidateIds = ratingsPage.stream()
                .map(UserJokeRating::getCandidateId)
                .toList();
        Map<Long, JokeCandidate> candidatesById = candidateRepository.findAllById(candidateIds)
                .stream()
                .collect(Collectors.toMap(JokeCandidate::getId, Function.identity()));

        return ratingsPage.map(rating -> toEntry(rating, candidatesById.get(rating.getCandidateId())));
    }

    private RankingEntry toEntry(UserJokeRating rating, JokeCandidate candidate) {
        return new RankingEntry(
                rating.getCandidateId(),
                candidate != null ? candidate.getSetup() : null,
                candidate != null ? candidate.getPunchline() : null,
                rating.getElo(),
                rating.getWins(),
                rating.getLosses(),
                rating.getDraws(),
                rating.getComparisonCount(),
                rating.getNegativeCount(),
                rating.getComparisonCount() < provisionalThreshold);
    }
}
