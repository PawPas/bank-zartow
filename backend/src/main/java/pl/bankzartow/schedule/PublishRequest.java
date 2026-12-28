package pl.bankzartow.schedule;

import jakarta.validation.constraints.NotBlank;

record PublishRequest(@NotBlank String link) {
}
