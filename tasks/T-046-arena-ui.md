---
id: T-046
epic: E-AR
title: UI Areny humoru (zakładka, pojedynek, głosowanie)
status: done
depends_on: [T-044, T-042]
manual_review: true
---

## Cel
Frontendowy widok pojedynku Areny, zgodny z briefem §4.2: anonimowe A/B, 5 wyników
głosowania, bez ujawniania pochodzenia przed głosem.

## Decyzja właściciela
- D-AR-6: osobna zakładka "Arena" w nawigacji (nie tylko wejście z `JokeDetails`).

## Zakres
- Nowa zakładka "Arena" w `App.tsx` (nawigacja ręczna, bez routera — zgodnie z istniejącym
  wzorcem repo).
- Widok pojedynku: dwa żarty (`ARENA_JOKES` w MVP — pełny `setup`+`punchline` każdego,
  wyświetlone symetrycznie, bez etykiet modelu/score/pochodzenia), 5 przycisków wyniku
  (`A_WINS`, `B_WINS`, `EQUALLY_FUNNY`, `BOTH_UNFUNNY`, `SKIPPED` — teksty po polsku, nie
  nazwy enuma).
- Po głosie: krótki feedback (np. zmiana ratingu, jeśli chcemy pokazać), przycisk "następna
  para" → nowe `POST /api/arena/duels`.
- Brak par: komunikat + CTA do generowania puent / dodania żartu do Banku.
- Przez jeden moduł klienta API (`frontend/src/api/client.ts`), zgodnie z konwencją repo.

## Poza zakresem
- `ARENA_PUNCHLINES` UI (poza MVP, D-AR-2).
- Widok rankingu (T-047, osobny PR).
- Animacje/zaawansowany UX poza podstawową funkcjonalnością.

## Kryteria akceptacji
- [x] użytkownik nie widzi niczego wskazującego pochodzenie/model/score przed oddaniem głosu
- [x] wszystkie 5 wyników głosowania dostępne i poprawnie mapowane na backend
- [x] obsłużony przypadek braku par (nie biały ekran/crash)
- [x] testy Vitest/RTL podstawowej ścieżki (render, głos, kolejna para)

## Testy
- Vitest/RTL: render pojedynku, kliknięcie każdego z 5 wyników wywołuje poprawne żądanie,
  obsługa błędu "brak par".
