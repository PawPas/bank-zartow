---
id: T-030
epic: E-RX
title: JokeAnalyzer — etap analizy wstępu przed Writer
status: done
depends_on: [T-029]
manual_review: true
---

## Cel
Dodać nowy etap `JokeAnalyzerRole` na początku pipeline'u Writer→Critic→Doctor. Analyzer analizuje wstęp żartu (typ konstrukcji, język, słowa kluczowe, mechanizmy komediowe, skojarzenia semantyczne, ograniczenia konstrukcyjne) i przekazuje ustrukturyzowany kontekst (`JokeAnalysis`) do Writer, Critic i Doctor jako materiał pomocniczy. Analiza jest doradcza i fail-soft: błąd Analyzera nie przerywa generowania — pipeline kontynuuje z `analysis=null` bez zmian w zachowaniu.

## Zakres
- Nowa klasa `JokeAnalyzerRole` z zagnieżdżonymi rekordami `JokeAnalysis`/`Constraints`, promptem 1:1 z dokumentacji `04-joke-analyzer.txt`, `MAX_TOKENS=1500`, `thinking=disabled`.
- Zmiana sygnatur `WriterRole.generate`, `CriticRole.evaluate`, `DoctorRole.reviseAll` o dodatkowy parametr `JokeAnalyzerRole.JokeAnalysis` (nullable); blok JSON dołączany do user message tylko gdy `!= null`.
- `JokeOrchestrator`: wzorzec `Mono<Optional<JokeAnalysis>>` z `onErrorResume` → fallback do `Optional.empty()`; zero retry dla Analyzera; dedykowana instancja `LlmClient` z 15s timeout (`perCallTimeout`) dla Analyzera.
- Podniesienie `AlternateEndingsProperties.timeout` z 150s do 165s (przywraca 15s margines: 15s Analyzer + 135s W+C+D = 150s, +15s zapasu = 165s).
- Walidacja fail-soft/fail-hard w `JokeAnalyzerRole.parseResponse`: pusty/brak `jokeType` → `LlmCallException`; brak `language` → `LlmCallException`; `semanticAssociations` obcięte do 15, `preferredMechanisms` do 5; brak `preferredMaxWords` → default 20; brak `preserveSetup` → `true`; brak `preserveDialogue`/`avoidForeignLanguageWordplay` → `false`.
- Brak zmian w `AlternateEndingsRequest`, `AlternateEndingsService`, kontrolerze SSE, publicznym kontrakcie API.

## Poza zakresem
- Zmiana wag scoringu Critic (wagi 30/20/15/15/10/10 są zgodne z dokumentacją już dziś).
- Pole `fundamentalError` w `CriticReview` jako osobna dyskwalifikująca flaga.
- Ponowna recenzja przez Critic puent poprawionych przez Doctora (zidentyfikowany bug poprawności selekcji — kandydat na T-031).
- Batch review / dzielenie partii przy przekroczeniu limitów modelu.
- Limit max 2 iteracji Doctor→Critic.
- Telemetria (wersja promptu, zużycie tokenów, koszt per wywołanie).
- Nowe endpointy `/api/ai/review`, `/api/ai/improve`, `/api/ai/compare`.
- Temperature per-agent (wymaga rozszerzenia `LlmClient`).

## Kryteria akceptacji
- [x] `JokeAnalyzerRole` istnieje z `MAX_TOKENS=1500`, `thinking=disabled`, promptem z `04-joke-analyzer.txt` i parsowaniem JSON z walidacją fail-soft/fail-hard wg planu.
- [x] `WriterRole`, `CriticRole`, `DoctorRole` przyjmują `JokeAnalyzerRole.JokeAnalysis` (nullable) i dołączają blok analizy do user message tylko gdy `!= null`.
- [x] `JokeOrchestrator` wywołuje Analyzer jako pierwszy etap; błąd Analyzera nie przerywa pipeline'u — Writer/Critic/Doctor działają z `analysis=null`.
- [x] `AlternateEndingsProperties.timeout` podniesione z 150s do 165s.
- [x] Zero zmian w publicznym API (AlternateEndingsRequest, SSE kontrakt).
- [x] Pełny `make test` przechodzi na zielono.

## Testy
- `JokeAnalyzerRoleTest`: parseResponse happy path, truncation fail-soft (semanticAssociations 20→15, preferredMechanisms 8→5), defaulty constraints (missingPreferredMaxWords→20, missingPreserveSetup→true, missingPreserveDialogue→false), fail-hard (puste/brak jokeType), edge case UNKNOWN+empty lists, asercje SYSTEM_PROMPT i MAX_TOKENS.
- `JokeOrchestratorTest`: wszystkie istniejące testy zaktualizowane (analyzerJson jako 1. element sekwencji, verify counts +1); nowe testy: `analyzerFailureContinuesPipelineWithoutAnalysis`, `analyzerCalledExactlyOncePerGeneration`.
