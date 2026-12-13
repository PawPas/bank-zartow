---
id: T-033
epic: E-RX
title: CriticRole — ANSWER TYPE VALIDATION i COMEDIC COMPRESSION w system promptcie
status: done
depends_on: [T-029]
manual_review: false
---

## Cel
Dodać do system promptu `CriticRole` dwie nowe sekcje oceny: `ANSWER TYPE VALIDATION` (sprawdzenie gramatyczno-konstrukcyjnego dopasowania puenty do pytania) oraz `COMEDIC COMPRESSION` (wymóg zwięzłości komediowej). Obie sekcje to instrukcje oceny dla modelu; schemat JSON wejścia/wyjścia Critic pozostaje bez zmian.

## Zakres
- Dwie nowe sekcje w `CriticRole.SYSTEM_PROMPT` (po „nie akceptuj jej niezależnie od pozostałych ocen", przed „Nie zakładaj, że każda puenta musi być możliwa do uratowania").
- Nowy plik `CriticRoleTest.java` z asercjami dla kluczowych fraz obu sekcji oraz testami `parseResponse`, `clampScore`, `computeComposite`.
- Zero zmian w schemacie JSON Critic, publicznym API, SSE kontrakcie, `WriterRole`, `DoctorRole`, `JokeOrchestrator`.

## Poza zakresem
- Pole `expectedAnswerType` w `JokeAnalysis` (T-032, niezależny task).
- Nowe pola w odpowiedzi Critic.
- Zmiany w `WriterRole`, `DoctorRole`, `JokeOrchestrator`.

## Kryteria akceptacji
- [x] `CriticRole.SYSTEM_PROMPT` zawiera sekcję `ANSWER TYPE VALIDATION` z instrukcjami dopasowania gramatyczno-konstrukcyjnego puenty.
- [x] `CriticRole.SYSTEM_PROMPT` zawiera sekcję `COMEDIC COMPRESSION` z instrukcją oznaczania nadmiernie rozbudowanych puent jako REVISE.
- [x] Schemat JSON wejścia/wyjścia Critic (decision, scores, justification, strengths, weaknesses, suggestions) bez zmian.
- [x] `CriticRoleTest` zawiera asercje dla fraz „ANSWER TYPE VALIDATION", „COMEDIC COMPRESSION" i kluczowego zdania o REVISE.
- [x] `make test` przechodzi na zielono.

## Testy
- `CriticRoleTest.systemPromptContainsAnswerTypeValidationSection`
- `CriticRoleTest.systemPromptContainsComedicCompressionSection`
- `CriticRoleTest.systemPromptContainsReviseForShorterPunchline`
- Testy `parseResponse`, `clampScore`, `computeComposite`.

## Blokada
