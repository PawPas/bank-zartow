---
id: T-065
epic: E-MP
title: Adapter LLM dla API OpenAI
status: todo
depends_on: [T-062, T-064]
manual_review: true
---

## Cel
Pierwszy dostawca spoza Anthropic, potrzebny do niezależnego panelu sędziów i do embeddingów.

## Zakres
- Start dopiero po rekomendacji `go` dla tego dostawcy w T-064 i zgodzie właściciela; przy `no-go` task dostaje `status: blocked`.
- Adapter `LlmPort` dla API OpenAI na `WebClient`.
- Klucz wyłącznie ze zmiennej środowiskowej; `.env.example` zaktualizowany.
- Tokeny i `stop_reason` mapowane do `llm_call`.

## Poza zakresem
- Automatyczny fallback na innego dostawcę.
- Embeddingi (T-075).
- Strumieniowanie tokenów.

## Kryteria akceptacji
- [ ] adapter jest wyłączony domyślnie; włączony bez klucza zatrzymuje start aplikacji
- [ ] adapter zgłasza błąd wywołania lub przekroczenie czasu bez automatycznej zmiany dostawcy; o wyniku etapu decyduje orkiestrator zgodnie z D-TP-9
- [ ] komunikaty błędów nie zawierają klucza, promptu ani treści odpowiedzi
- [ ] każde wywołanie trafia do `llm_call` z poprawnym dostawcą i modelem

## Testy
Testy na MockWebServer: sukces, błąd HTTP, timeout, niepełna odpowiedź; test startu bez klucza.

## Blokada
