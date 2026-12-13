---
id: T-041
epic: E-AR
title: Algorytm Elo jako czysta funkcja + testy jednostkowe
status: done
depends_on: []
manual_review: false
---

## Cel
Zaimplementować wzór Elo z briefu (sekcja 5.1) jako czystą, bezstanową funkcję — bez Springa,
bez bazy, w pełni testowalną jednostkowo. Może być robione równolegle z T-037..T-040.

## Zakres
- Klasa `EloRating` (lub podobna): `rating=1500` domyślny start, `K=32` konfigurowalne
  (parametr funkcji, nie stała wpisana w kod na twardo — przygotowane pod przyszłą zmianę).
- Funkcja `update(ratingA, ratingB, result) -> (newRatingA, newRatingB)`:
  - `E_A = 1 / (1 + 10^((R_B - R_A) / 400))`, `E_B = 1 - E_A`.
  - `A_WINS`: S_A=1, S_B=0. `B_WINS`: odwrotnie. `EQUALLY_FUNNY`: S_A=S_B=0.5.
  - `BOTH_UNFUNNY` i `SKIPPED`: funkcja Elo NIE jest wywoływana (obsłużone wyżej w serwisie
    głosowania — `negative_count`/brak aktualizacji, nie w tej czystej funkcji).
- Zaokrąglanie: przechowywać wartości dokładne (`double`/`BigDecimal`), zaokrąglać dopiero
  na granicy UI (brief §5.3) — ta funkcja zwraca wartość nieprzyciętą.

## Poza zakresem
- Zapis do bazy, transakcje (T-042).
- Glicko-2/Bradley-Terry (przyszłość, poza MVP).

## Kryteria akceptacji
- [ ] test zgodny z przykładem z briefu: dwa żarty 1500 vs 1500, A wygrywa → A=1516, B=1484
      (K=32)
- [ ] test remisu: 1500 vs 1500, EQUALLY_FUNNY → obie strony bez zmiany (1500/1500)
- [ ] test z nierównymi ratingami (słabszy wygrywa z mocniejszym → większy przyrost)
- [ ] funkcja nie ma zależności od Springa/bazy — czysty moduł Java

## Testy
- Testy jednostkowe (JUnit) pokrywające wszystkie 3 wyniki podlegające Elo + przypadki
  granicznych ratingów.
