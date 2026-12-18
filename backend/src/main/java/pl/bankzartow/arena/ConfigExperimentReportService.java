package pl.bankzartow.arena;

import static java.util.stream.Collectors.toMap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Aggregates blind configuration experiment results into a report (T-061).
 *
 * <p>Win rates are computed only over resolved comparisons (A_WINS or B_WINS).
 * IDENTICAL results, pending votes, draws, "obie słabe", and missing results
 * are counted separately and excluded from the denominator.
 *
 * <p>The winning config label for each PENDING_VOTE result is derived lazily by
 * looking up the JokeComparison for the duel. No separate update of
 * ConfigExperimentResult.winnerLabel is performed — the report re-computes it on
 * every call.
 */
@Service
public class ConfigExperimentReportService {

    private final ConfigExperimentResultRepository resultRepository;
    private final ConfigExperimentTrialRepository trialRepository;
    private final JokeComparisonRepository comparisonRepository;

    public ConfigExperimentReportService(
            ConfigExperimentResultRepository resultRepository,
            ConfigExperimentTrialRepository trialRepository,
            JokeComparisonRepository comparisonRepository) {
        this.resultRepository = resultRepository;
        this.trialRepository = trialRepository;
        this.comparisonRepository = comparisonRepository;
    }

    @Transactional(readOnly = true)
    public ConfigExperimentReportDto getReport(String ownerUserId) {
        List<ConfigExperimentResult> results = resultRepository.findByOwnerUserId(ownerUserId);

        // Load all referenced trials in one query.
        Set<UUID> trialIds = new HashSet<>();
        for (ConfigExperimentResult r : results) {
            trialIds.add(r.getTrialAId());
            trialIds.add(r.getTrialBId());
        }
        Map<UUID, ConfigExperimentTrial> trialMap = trialRepository
                .findByTrialIdIn(new ArrayList<>(trialIds))
                .stream()
                .collect(toMap(ConfigExperimentTrial::getTrialId, Function.identity()));

        // Load JokeComparisons for PENDING_VOTE results in one query.
        List<UUID> pendingDuelIds = new ArrayList<>();
        for (ConfigExperimentResult r : results) {
            if (r.getStatus() == ConfigExperimentResultStatus.PENDING_VOTE
                    && r.getDuelId() != null) {
                pendingDuelIds.add(r.getDuelId());
            }
        }
        Map<UUID, JokeComparison> compByDuel = comparisonRepository
                .findByDuelIdIn(pendingDuelIds)
                .stream()
                .collect(toMap(JokeComparison::getDuelId, Function.identity()));

        Map<String, Integer> winsPerLabel = new HashMap<>();
        int decided = 0;
        int identical = 0;
        int pending = 0;
        int draw = 0;
        int bothUnfunny = 0;
        int missing = 0;

        for (ConfigExperimentResult r : results) {
            if (r.getStatus() == ConfigExperimentResultStatus.IDENTICAL) {
                identical++;
                continue;
            }
            JokeComparison comp = compByDuel.get(r.getDuelId());
            if (comp == null) {
                pending++;
                continue;
            }
            switch (comp.getResult()) {
                case A_WINS -> {
                    String label = resolveWinnerLabel(r, true, trialMap);
                    winsPerLabel.merge(label, 1, Integer::sum);
                    decided++;
                }
                case B_WINS -> {
                    String label = resolveWinnerLabel(r, false, trialMap);
                    winsPerLabel.merge(label, 1, Integer::sum);
                    decided++;
                }
                case EQUALLY_FUNNY -> draw++;
                case BOTH_UNFUNNY -> bothUnfunny++;
                case SKIPPED -> missing++;
            }
        }

        Map<String, Double> winRatePerLabel = new HashMap<>();
        if (decided > 0) {
            for (Map.Entry<String, Integer> e : winsPerLabel.entrySet()) {
                winRatePerLabel.put(e.getKey(), (double) e.getValue() / decided);
            }
        }

        return new ConfigExperimentReportDto(
                winsPerLabel, decided, identical, pending, draw, bothUnfunny, missing,
                winRatePerLabel);
    }

    /**
     * Derives the winning config label from the duel slot outcome.
     * {@code configAInDuelSlotA == slotAWon} iff config A's candidate took the winning slot.
     */
    private static String resolveWinnerLabel(ConfigExperimentResult result, boolean slotAWon,
                                              Map<UUID, ConfigExperimentTrial> trialMap) {
        boolean configAWon = result.getConfigAInDuelSlotA() == slotAWon;
        UUID winnerTrialId = configAWon ? result.getTrialAId() : result.getTrialBId();
        return trialMap.get(winnerTrialId).getConfigLabel();
    }
}
