package pl.bankzartow.arena;

import jakarta.validation.constraints.NotNull;

record CreateDuelRequest(@NotNull ArenaMode mode) {}
