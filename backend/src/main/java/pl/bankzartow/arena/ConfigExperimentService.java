package pl.bankzartow.arena;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records and compares blind configuration experiment trials (T-061).
 *
 * <p>Flow: call {@link #startTrial} BEFORE the model call; call {@link #recordOccurrences}
 * AFTER each result is received; call {@link #markTrialError} if the generation fails.
 * When both config A and config B trials are ready, call {@link #compareTrials}.
 */
@Service
public class ConfigExperimentService {

    private final ConfigExperimentTrialRepository trialRepository;
    private final ConfigExperimentOccurrenceRepository occurrenceRepository;
    private final ConfigExperimentResultRepository resultRepository;
    private final ArenaDuelRepository duelRepository;
    private final JokeCandidateRepository candidateRepository;

    public ConfigExperimentService(
            ConfigExperimentTrialRepository trialRepository,
            ConfigExperimentOccurrenceRepository occurrenceRepository,
            ConfigExperimentResultRepository resultRepository,
            ArenaDuelRepository duelRepository,
            JokeCandidateRepository candidateRepository) {
        this.trialRepository = trialRepository;
        this.occurrenceRepository = occurrenceRepository;
        this.resultRepository = resultRepository;
        this.duelRepository = duelRepository;
        this.candidateRepository = candidateRepository;
    }

    /**
     * Writes the trial record BEFORE calling the model. Must be called even if the
     * generation later fails — {@link #markTrialError} will update the status.
     */
    @Transactional
    public ConfigExperimentTrial startTrial(String ownerUserId, String setup,
                                             String originalPunchline, String configLabel) {
        ConfigExperimentTrial trial = new ConfigExperimentTrial();
        trial.setTrialId(UUID.randomUUID());
        trial.setOwnerUserId(ownerUserId);
        trial.setIntroHash(hashInput(normalize(setup)));
        trial.setOriginalPunchlineHash(hashInput(normalize(originalPunchline)));
        trial.setConfigLabel(configLabel);
        trial.setStatus(ConfigExperimentTrialStatus.PENDING);
        trial.setCreatedAt(Instant.now());
        return trialRepository.save(trial);
    }

    /**
     * Writes one occurrence per candidate AFTER the generation returns results.
     * Updates the trial status to COMPLETED.
     * When candidates is empty this sets COMPLETED with zero occurrences — callers
     * that treat an empty result as an error should call {@link #markTrialError} instead.
     */
    @Transactional
    public void recordOccurrences(ConfigExperimentTrial trial, String generationId,
                                   List<JokeCandidate> candidates) {
        Instant now = Instant.now();
        for (int i = 0; i < candidates.size(); i++) {
            ConfigExperimentOccurrence occ = new ConfigExperimentOccurrence();
            occ.setTrialId(trial.getTrialId());
            occ.setGenerationId(generationId);
            occ.setPosition(i);
            occ.setCandidateId(candidates.get(i).getId());
            occ.setConfigLabel(trial.getConfigLabel());
            occ.setOwnerUserId(trial.getOwnerUserId());
            occ.setCreatedAt(now);
            occurrenceRepository.save(occ);
        }
        trial.setStatus(ConfigExperimentTrialStatus.COMPLETED);
        trialRepository.save(trial);
    }

    /**
     * Marks the trial as ERROR when the generation produced no punchline (timeout/failure).
     * No occurrences will be written for this trial.
     */
    @Transactional
    public void markTrialError(ConfigExperimentTrial trial) {
        trial.setStatus(ConfigExperimentTrialStatus.ERROR);
        trialRepository.save(trial);
    }

    /**
     * Compares the first occurrence of two trials for the same input version.
     *
     * <p>Returns empty when:
     * <ul>
     *   <li>either trial's input hashes (intro + original punchline) differ,
     *   <li>either trial has ERROR status or no occurrences, or
     *   <li>a result for this pair already exists.
     * </ul>
     *
     * <p>When first occurrences are the SAME candidate (saveOrFind deduplicated):
     * stores IDENTICAL status and returns empty — no duel, no vote, no Elo change.
     *
     * <p>When first occurrences are DIFFERENT candidates: creates an {@link ArenaDuel}
     * with randomly assigned A/B slots and returns the duel info so the caller can
     * present it to the user for a standard vote via POST /api/arena/duels/{duelId}/vote.
     */
    @Transactional
    public Optional<CreateDuelResponse> compareTrials(UUID trialAId, UUID trialBId,
                                                       String ownerUserId) {
        return compareTrials(trialAId, trialBId, ownerUserId, ThreadLocalRandom.current());
    }

    // package-private overload accepting an explicit Random for deterministic tests
    @Transactional
    Optional<CreateDuelResponse> compareTrials(UUID trialAId, UUID trialBId,
                                                String ownerUserId, Random random) {
        if (resultRepository.existsByTrialAIdAndTrialBId(trialAId, trialBId)) {
            return Optional.empty();
        }

        ConfigExperimentTrial trialA = trialRepository.findByTrialId(trialAId)
                .orElseThrow(() -> new IllegalArgumentException("Trial not found: " + trialAId));
        ConfigExperimentTrial trialB = trialRepository.findByTrialId(trialBId)
                .orElseThrow(() -> new IllegalArgumentException("Trial not found: " + trialBId));

        // Trials must represent the same input version (same intro + same original punchline).
        if (!trialA.getIntroHash().equals(trialB.getIntroHash())
                || !trialA.getOriginalPunchlineHash().equals(trialB.getOriginalPunchlineHash())) {
            return Optional.empty();
        }

        if (trialA.getStatus() == ConfigExperimentTrialStatus.ERROR
                || trialB.getStatus() == ConfigExperimentTrialStatus.ERROR) {
            return Optional.empty();
        }

        Optional<ConfigExperimentOccurrence> firstA =
                occurrenceRepository.findFirstByTrialIdOrderByPositionAsc(trialA.getTrialId());
        Optional<ConfigExperimentOccurrence> firstB =
                occurrenceRepository.findFirstByTrialIdOrderByPositionAsc(trialB.getTrialId());

        if (firstA.isEmpty() || firstB.isEmpty()) {
            return Optional.empty();
        }

        ConfigExperimentResult result = new ConfigExperimentResult();
        result.setTrialAId(trialAId);
        result.setTrialBId(trialBId);
        result.setOwnerUserId(ownerUserId);
        result.setCreatedAt(Instant.now());

        if (firstA.get().getCandidateId().equals(firstB.get().getCandidateId())) {
            // Same punchline deduplicated by saveOrFind — no duel.
            result.setStatus(ConfigExperimentResultStatus.IDENTICAL);
            resultRepository.save(result);
            return Optional.empty();
        }

        // Different candidates: create ArenaDuel with randomly tossed A/B slots.
        boolean configAInSlotA = random.nextBoolean();
        Long slotACandidateId = configAInSlotA
                ? firstA.get().getCandidateId()
                : firstB.get().getCandidateId();
        Long slotBCandidateId = configAInSlotA
                ? firstB.get().getCandidateId()
                : firstA.get().getCandidateId();

        ArenaDuel duel = new ArenaDuel(
                UUID.randomUUID(), ownerUserId, ArenaMode.ARENA_PUNCHLINES,
                slotACandidateId, slotBCandidateId, Instant.now());
        duelRepository.save(duel);

        result.setStatus(ConfigExperimentResultStatus.PENDING_VOTE);
        result.setDuelId(duel.getDuelId());
        result.setConfigAInDuelSlotA(configAInSlotA);
        resultRepository.save(result);

        JokeCandidate candidateA = candidateRepository.findById(slotACandidateId).orElseThrow();
        JokeCandidate candidateB = candidateRepository.findById(slotBCandidateId).orElseThrow();

        return Optional.of(new CreateDuelResponse(
                duel.getDuelId(),
                ArenaMode.ARENA_PUNCHLINES,
                new CandidateSlot(candidateA.getId(), candidateA.getSetup(), candidateA.getPunchline()),
                new CandidateSlot(candidateB.getId(), candidateB.getSetup(), candidateB.getPunchline())));
    }

    static String hashInput(String normalizedText) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(normalizedText.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }

    private static String normalize(String text) {
        return text.trim().toLowerCase().replaceAll("\\s+", " ");
    }
}
