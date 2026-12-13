---
id: T-036
epic: E2
title: Nowa filozofia promptu Writer — samodzielny wybór max 3 puent
status: done
depends_on: [T-035]
manual_review: true
---

## Cel
Zastąpić dotychczasowy prompt Writer (generuj do 10 propozycji, filtruj progiem selfScore≥7, wymuszaj unikalne techniki, kalibruj przez 3 przykłady few-shot) nowym, krótszym promptem dostarczonym przez właściciela: model sam poszukuje różnych pomysłów i wybiera maksymalnie trzy najlepsze wg własnej oceny potencjału rozbawienia, bez wymuszania liczby propozycji ani różnorodności mechanizmów.

## Zakres
- Podmiana `WriterRole.SYSTEM_PROMPT` na treść dostarczoną przez właściciela (wiernie, bez zniekształceń)
- Zachowanie technicznego szkieletu JSON (`selfScore`, `technique`) wymaganego przez istniejący parser i tryb Writer-only (T-035) — dopisane jedno zdanie instrukcji, nie zmienia ducha nowego promptu
- Usunięcie wymogu unikalnych technik i przykładów kalibracyjnych (few-shot) z promptu

## Poza zakresem
- Zmiana logiki parsera (`selfScore >= 7` filtr, dedup po technice) — zostaje bez zmian, świadomie
- Zmiana `MAX_TOKENS`/`thinking` konfiguracji Writer

## Kryteria akceptacji
- [x] `SYSTEM_PROMPT` zawiera treść dostarczoną przez właściciela wiernie, bez utraty sensu
- [x] prompt nie wymusza liczby propozycji ani unikalności mechanizmów komediowych
- [x] techniczny szkielet JSON (selfScore/technique) zachowany dla zgodności z parserem
- [x] testy zaktualizowane: usunięte asercje na usunięte treści (max 10, unikalna technika, PRZYKŁAD), dodane nowe (maksymalnie trzy, nie wymuszaj liczby)
- [x] zero zmian w logice parsera, API, SSE

## Ryzyko operacyjne (do obserwacji, nie blokuje)
Nowy prompt nie informuje modelu o progu `selfScore >= 7` stosowanym przez parser. Model może ocenić swoje propozycje poniżej progu, co przy filtrze fail-hard spowoduje `status:"OK"` z pustą listą `proposals`. Obserwować produkcję; jeśli wystąpi, rozważyć dopisanie wzmianki o progu do promptu lub złagodzenie filtra.

## Testy
- `WriterRoleTest`: asercje treści promptu (maksymalnie trzy, nie wymuszaj liczby, selfScore obecny), parseResponse/dedup bez zmian (nadal aktualne, bo kod niezmieniony)
