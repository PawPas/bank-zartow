package pl.bankzartow.arena;

import java.util.UUID;

record CreateDuelResponse(UUID duelId, ArenaMode mode, CandidateSlot candidateA, CandidateSlot candidateB) {}
