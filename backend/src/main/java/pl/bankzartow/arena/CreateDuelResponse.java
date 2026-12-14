package pl.bankzartow.arena;

import java.util.UUID;

record CreateDuelResponse(UUID duelId, CandidateSlot candidateA, CandidateSlot candidateB) {}
