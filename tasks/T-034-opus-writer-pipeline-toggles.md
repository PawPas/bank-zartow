---
id: T-034
epic: E-RX
title: Writer na Opus 5.5 i wyłączanie ról pipeline przez konfigurację
status: done
depends_on: [T-031]
manual_review: false
---

## Cel

Dwie powiązane zmiany jakości pipeline'u: Writer dostaje mocniejszy model (Opus 5.5 zamiast Haiku) dla lepszych propozycji puent, a wszystkie pozostałe role (Analyzer, Critic, Doctor) mogą być wyłączane przez konfigurację bez zmiany kodu — przydatne do testów i kontroli kosztów.

## Zakres

### Część A: Writer na modelu Claude Opus 5.5

- `AnthropicProperties`: nowe pole `writerModel` (default: `claude-opus-5-5`) obok istniejącego `model` (Haiku, default bez zmian).
- `PostConfiguration.jokeOrchestrator`: trzecia instancja `LlmClient` — `writerClient` z `properties.writerModel()` i per-call timeout **60 s** (Opus z thinking=highEffort bywa wolniejszy niż Haiku). `mainClient` (Haiku, 45 s) nadal obsługuje Critic+Doctor; `analyzerClient` (Haiku, 15 s) nadal obsługuje Analyzer.
- `JokeOrchestrator`: konstruktor przyjmuje `writerClient` jako pierwszy argument; Writer dostaje `writerClient`, reszta bez zmian.
- `AlternateEndingsProperties.timeout`: podniesiony z 210 s do **225 s** — nowy worst case (15+60+45+45+45=210 s) przekraczał poprzedni limit bez zapasu; 225 s przywraca 15 s margines zgodnie z ustalonym wzorcem.

### Część B: Wyłączanie ról przez konfigurację

- Nowy rekord `PipelineProperties` (`app.post.pipeline.*`) z trzema flagami boolean (wszystkie domyślnie `true`): `analyzerEnabled`, `criticEnabled`, `doctorEnabled`. Separacja od `AlternateEndingsProperties` (limity/timeouty) — czytelniejszy podział odpowiedzialności.
- `JokeOrchestrator.generate()` respektuje flagi:
  - `analyzerEnabled=false`: Analyzer całkowicie pominięty (zero kosztu/czasu), `analysis=null`.
  - `criticEnabled=false`: tylko Writer wywołany; propozycje zwrócone bezpośrednio w kolejności Writera bez scoringu; Doctor i Critic nigdy nie wywołane.
  - `doctorEnabled=false` (Critic włączony): Writer+Critic normalnie; REVISE odrzucane (nie trafiają do finalnej listy, jak REJECT); tylko ACCEPT z pierwszej recenzji Critic, posortowane po composite; Doctor i re-review Critic nigdy nie wywołane.
- `PostConfiguration`: `PipelineProperties` dodane do `@EnableConfigurationProperties` i przekazane do `JokeOrchestrator`.

## Poza zakresem

- Writer nie może być wyłączony.
- Zmiany w publicznym API/SSE (`AlternateEndingsRequest`, `AlternateEnding`, kontrakt SSE).
- Automatyczne przełączanie na inny model przy błędzie.
- Konfiguracja Railway, sekrety, prawdziwe wywołania Anthropic.

## Kryteria akceptacji

- [x] `AnthropicProperties.writerModel` domyślnie `"claude-opus-5-5"`, `model` nadal `"claude-haiku-5-5"`.
- [x] `AlternateEndingsProperties.timeout` domyślnie `225s`.
- [x] `PostConfiguration` tworzy trzy oddzielne `LlmClient`: writerClient (60 s), mainClient (45 s), analyzerClient (15 s).
- [x] `JokeOrchestrator` przyjmuje `writerClient` jako pierwszy argument; Writer używa `writerClient`, Critic+Doctor używają `mainClient`.
- [x] `PipelineProperties` z prefiksem `app.post.pipeline`, trzy flagi, wszystkie domyślnie `true`.
- [x] `analyzerEnabled=false` → Analyzer nigdy nie wywołany, `analysis=null`, pipeline działa normalnie.
- [x] `criticEnabled=false` → tylko Writer wywołany, raw propozycje bez scoringu, Critic i Doctor nigdy nie wywołane.
- [x] `doctorEnabled=false` z ACCEPT+REVISE → tylko ACCEPT w finalnej liście, Doctor i re-review Critic nigdy nie wywołane.
- [x] Wszystkie flagi `true` → zachowanie identyczne jak przed T-034 (regresja happy-path).
- [x] `make test` przechodzi na zielono.

## Testy

- `JokeOrchestratorTest`: zaktualizowany konstruktor (3×`mockClient` + 3×`true`), nowe testy:
  - `analyzerDisabledSkipsAnalyzerCall`
  - `criticDisabledReturnsRawWriterProposals`
  - `criticDisabledPreservesWriterProposalOrder`
  - `doctorDisabledDiscardsReviseKeepsOnlyAccept`
  - `doctorDisabledAllReviseProducesError`
  - `allFlagsEnabledSameAsBefore`
- `PostConfigurationTest`: zaktualizowane wywołania `jokeOrchestrator` (nowe sygnatury), nowe testy:
  - `writerModelDefaultsToOpus55AndModelDefaultsToHaiku55`
  - `alternateEndingsTimeoutDefaultsTo225s`

## Blokada

(pusta)
