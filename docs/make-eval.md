# make eval — harness zgodności sędziego

Mierzy, jak często `CriticRole` (obecny sędzia AI) zgadza się z głosami właściciela z Areny.

## Wymagania wstępne

- Uruchomiona baza danych (te same zmienne środowiskowe co przy `make run`: `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`)
- Klucz Anthropic API: `export ANTHROPIC_API_KEY=sk-ant-...`
- Dane w bazie: co najmniej jeden rozstrzygnięty pojedynek (głos `A_WINS` lub `B_WINS`) dla danego właściciela, trybu i zakresu

## Uruchomienie

```sh
make eval OWNER=user@example.com MODE=ARENA_PUNCHLINES SCOPE=pl-punchlines-v1
```

### Parametry

| Parametr | Opis                                               | Przykład           |
|----------|----------------------------------------------------|--------------------|
| `OWNER`  | Email właściciela (użytkownika, który głosował)    | `user@example.com` |
| `MODE`   | Tryb areny: `ARENA_JOKES` lub `ARENA_PUNCHLINES`  | `ARENA_PUNCHLINES` |
| `SCOPE`  | Zakres rankingu (wartość pola `rankingScope`)      | `pl-punchlines-v1` |

**Uwaga o `SCOPE`:** Arena nie zapisuje głosów pod dowolną nazwą — zakres jest
wyliczany przez `RankingScopes` jako `{język}-jokes-v1` (tryb `ARENA_JOKES`) lub
`{język}-punchlines-v1` (tryb `ARENA_PUNCHLINES`). Dla jedynego obsługiwanego dziś
języka (`pl`, D-AR-3) oznacza to `pl-jokes-v1` lub `pl-punchlines-v1`. Podanie
innej wartości (np. `global`) zwróci zero par, nawet gdy w bazie są realne głosy.

## Przykładowy raport

```
Znaleziono 42 par. Uruchamiam ocenę...

=== Raport zgodności sędziego ===
Właściciel:      user@example.com
Tryb:            ARENA_PUNCHLINES
Zakres:          pl-punchlines-v1
Model:           claude-haiku-5-5
Par ocenionych:  42
Zgodność:        64.3%
Zgodnych par:    27 / 42
Tokeny wejście:  85320
Tokeny wyjście:  12480
Tokeny łącznie:  97800
```

## Jak działa

1. Przed pierwszym wywołaniem API sprawdza miesięczny budżet LLM (T-057) — jeśli
   przekroczony, kończy działanie błędem bez wysłania choćby jednego zapytania.
2. Pobiera wszystkie rozstrzygnięte porównania (`A_WINS`/`B_WINS`) z bazy dla podanego właściciela, trybu i zakresu.
3. Dla każdej pary:
   - **ARENA_PUNCHLINES**: jedno wywołanie `CriticRole.evaluate()` z obiema puentami (kolejność A/B losowana, aby uniknąć bias pozycyjny).
   - **ARENA_JOKES**: dwa niezależne wywołania — każda puenta oceniana w kontekście własnego wstępu; wygrywa ta z wyższym `composite`.
   - Gdy oba composite są identyczne (remis), para jest raportowana osobno jako remis i **nie** wlicza się do licznika zgodności (ani jako zgodna, ani jako niezgodna) — wymuszanie zwycięzcy przy remisie zafałszowałoby zmierzoną zgodność.
4. Porównuje wynik Critica z głosem właściciela.
5. Sumuje tokeny tylko z wywołań LLM oznaczonych identyfikatorem tego konkretnego przebiegu (nie z okna czasowego) — eliminuje ryzyko doliczenia tokenów z innej, równolegle działającej generacji.

## Ważne

- `make eval` **nie** jest uruchamiane przez `make test`, `make test-fast` ani CI.
- Każde uruchomienie zużywa tokeny Anthropic API — koszty są realne i podlegają temu samemu miesięcznemu limitowi budżetu co produkcja (T-057).
- Brak klucza API (`ANTHROPIC_API_KEY`) powoduje czytelny błąd i exit 1 przed wywołaniem API.
