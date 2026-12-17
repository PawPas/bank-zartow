---
id: T-079
epic: E-TR
title: Ranking Bradley-Terry jako czysta funkcja
status: todo
depends_on: []
manual_review: false
---

## Cel
Ranking z meczów parami ma nie zależeć od kolejności meczów, w odróżnieniu od Elo.

## Zakres
- Czysta funkcja wzorem `EloRating` (T-041): lista meczów na wejściu, siła każdego kandydata na wyjściu.
- Regularyzacja dla kandydatów bez przegranej lub bez wygranej.
- Mecze nierozstrzygnięte pomijane.

## Poza zakresem
- Zmiana Elo w Arenie.
- Zapis rankingu w bazie.

## Kryteria akceptacji
- [ ] wynik nie zależy od kolejności meczów na liście
- [ ] kandydat bez meczów oraz kandydat z samymi wygranymi lub samymi przegranymi nie powodują błędu ani nieskończonej siły
- [ ] kandydat wygrywający z każdym ma najwyższą siłę

## Testy
Testy jednostkowe bez Springa: permutacje meczów, przypadki brzegowe, prosty turniej o znanym wyniku.

## Blokada
