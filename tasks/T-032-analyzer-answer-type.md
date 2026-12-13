---
id: T-032
epic: E3
title: Dodaj pole expectedAnswerType do modelu JokeAnalysis
status: done
depends_on: [T-030]
manual_review: false
---

## Cel

Rozszerzyć model `JokeAnalysis` (JokeAnalyzerRole) o pole `expectedAnswerType`, które określa jakiego rodzaju odpowiedzi oczekuje konstrukcja pytająca wstępu. Pole będzie wykorzystane w T-033 przez CriticRole.

## Zakres

- Nowe pole `String expectedAnswerType` (nullable) w rekordzie `JokeAnalysis`
- Nowy etap ETAP 4b w SYSTEM_PROMPT z listą wartości i przykładami
- Aktualizacja schematu JSON w FORMAT ODPOWIEDZI (pole opcjonalne)
- Odczyt `expectedAnswerType` w `parseResponse` fail-soft: brak/pusty string → null
- Nowe testy: pole obecne i niepuste, brakujące → null, puste → null, prompt zawiera wartości

## Poza zakresem

- Zmiany w CriticRole, DoctorRole, WriterRole (osobny T-033)
- Zmiany w publicznym API/SSE kontrakcie

## Kryteria akceptacji

- [x] Rekord `JokeAnalysis` ma pole `expectedAnswerType` (String, nullable)
- [x] SYSTEM_PROMPT zawiera ETAP 4b z listą wartości enuma (NAME_OR_LABEL, REASON, DIFFERENCE, DIALOGUE_REPLY, DEFINITION, QUANTITY, LOCATION, ACTION, NARRATIVE_CONTINUATION, FREE_FORM, UNKNOWN) i przykładami
- [x] FORMAT ODPOWIEDZI w prompcie zawiera opcjonalne pole `expectedAnswerType`
- [x] `parseResponse` odczytuje pole fail-soft: brak/pusty string → null
- [x] Test: pole obecne i niepuste → odczytane poprawnie
- [x] Test: pole brakujące → null
- [x] Test: pole puste string → null
- [x] Test: SYSTEM_PROMPT zawiera kilka wartości enuma (string-contains)
- [x] `make test` przechodzi

## Testy

- `parseResponse_expectedAnswerTypePresent_returnedCorrectly`
- `parseResponse_expectedAnswerTypeMissing_returnsNull`
- `parseResponse_expectedAnswerTypeEmpty_returnsNull`
- `systemPromptContainsExpectedAnswerTypeValues`

## Blokada

