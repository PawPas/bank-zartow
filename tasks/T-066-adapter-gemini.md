---
id: T-066
epic: E-MP
title: Adapter LLM dla API Google Gemini
status: todo
depends_on: [T-062, T-064]
manual_review: true
---

## Cel
Trzeci głos w panelu sędziów, niezależny od Anthropic i OpenAI.

## Zakres
- Start dopiero po rekomendacji `go` dla tego dostawcy w T-064 i zgodzie właściciela; przy `no-go` task dostaje `status: blocked`.
- Adapter `LlmPort` dla API Gemini na `WebClient`.
- Klucz wyłącznie ze zmiennej środowiskowej; `.env.example` zaktualizowany.
- Tokeny i powód zakończenia mapowane do `llm_call`.

## Poza zakresem
- Automatyczny fallback na innego dostawcę.
- Embeddingi.
- Strumieniowanie tokenów.

## Kryteria akceptacji
- [ ] adapter jest wyłączony domyślnie; włączony bez klucza zatrzymuje start aplikacji
- [ ] adapter zgłasza błąd wywołania lub przekroczenie czasu bez automatycznej zmiany dostawcy; o wyniku etapu decyduje orkiestrator zgodnie z D-TP-9
- [ ] komunikaty błędów nie zawierają klucza, promptu ani treści odpowiedzi
- [ ] każde wywołanie trafia do `llm_call` z poprawnym dostawcą i modelem

## Testy
Testy na MockWebServer: sukces, błąd HTTP, timeout, niepełna odpowiedź; test startu bez klucza.

## Blokada
