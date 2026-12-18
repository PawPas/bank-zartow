package pl.bankzartow.arena;

import java.time.Instant;
import java.util.UUID;

public record EvaluationPair(
        UUID duelId,
        String aSetup,
        String aPunchline,
        String bSetup,
        String bPunchline,
        ComparisonResult result,
        ArenaMode arenaMode,
        String rankingScope,
        Instant createdAt) {
}
