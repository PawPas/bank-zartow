---
id: T-047
epic: E-AR
title: Widok prywatnego rankingu (frontend)
status: done
depends_on: [T-045]
manual_review: false
---

## Cel
Pokazać właścicielowi jego prywatny ranking Elo w czytelnej formie, z jasnym oznaczeniem
wpisów wstępnych.

## Zakres
- Lista rankingowa (w zakładce Areny lub podzakładce): candidate text (skrócony podgląd),
  elo (zaokrąglone do liczby całkowitej na UI, backend trzyma dokładną wartość), W/L/D,
  liczba porównań, oznaczenie "wynik wstępny" dla `provisional=true`.
- Paginacja/infinite scroll zgodna z istniejącym wzorcem listy żartów w repo.

## Poza zakresem
- Historia pojedynków (`/comparisons/me`) — jeśli nie zrobiona w T-045/T-046, osobny mały task
  później, poza krytyczną ścieżką MVP.

## Kryteria akceptacji
- [x] ranking wyświetla się sortowany malejąco wg elo
- [x] wpisy wstępne jasno oznaczone wizualnie i tekstowo
- [x] zaokrąglenie elo tylko na warstwie prezentacji

## Testy
- Vitest/RTL: render listy, oznaczenie wpisów wstępnych, podstawowa paginacja.
