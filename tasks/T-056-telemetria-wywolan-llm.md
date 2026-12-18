---
id: T-056
epic: E-EV
title: Telemetria pojedynczych wywołań LLM (bez treści)
status: done
depends_on: [T-055]
manual_review: true
---

## Cel
Koszt i czas każdego wywołania modelu mają być mierzalne; dziś `generation_telemetry` ma jeden wiersz na generację i nie zna tokenów.

## Zakres
- Migracja Flyway: tabela `llm_call` (generation_id, rola, dostawca, model, wersja promptu, tokeny wejścia, tokeny wyjścia, czas trwania, `stop_reason`, typ błędu, owner_user_id, created_at).
- Zapis wiersza po każdym wywołaniu z `LlmClient`, także nieudanym.
- Odczyt liczby tokenów z odpowiedzi dostawcy.

## Poza zakresem
- Zapis treści promptów, odpowiedzi lub żartów (decyzja właściciela: telemetria bez treści).
- Zewnętrzne narzędzia obserwowalności.
- Zmiany w `generation_telemetry`.

## Kryteria akceptacji
- [ ] każde wywołanie LLM, także zakończone błędem lub timeoutem, daje dokładnie jeden wiersz
- [ ] wiersz zawiera generację, rolę, dostawcę, model, wersję promptu, tokeny wejścia i wyjścia, czas, `stop_reason` i typ błędu
- [ ] żadna kolumna nie zawiera treści promptu, odpowiedzi ani żartu
- [ ] błąd zapisu telemetrii nie przerywa generacji

## Testy
IT z MockWebServer: wywołanie udane, błąd HTTP i timeout; IT degradacji przy błędzie zapisu; test migracji.

## Blokada
