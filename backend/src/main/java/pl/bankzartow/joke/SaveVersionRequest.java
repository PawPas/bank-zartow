package pl.bankzartow.joke;

import jakarta.validation.constraints.NotNull;

record SaveVersionRequest(@NotNull Long version) {
}
