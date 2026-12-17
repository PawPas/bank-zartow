---
id: T-089
epic: E-FB
title: Dobór par Areny zamiast losowania
status: todo
depends_on: [T-058]
manual_review: false
---

## Cel
Każdy głos właściciela ma dawać możliwie dużo informacji (E5 briefu).

## Zakres
- Wybór pierwszego kandydata: najmniej porównań w zakresie rankingu.
- Wybór przeciwnika: zbliżone Elo, z pominięciem par już ocenionych, dopóki istnieją inne.
- Obowiązuje w obu trybach Areny.

## Poza zakresem
- Zmiana algorytmu Elo.
- Pary między trybami.

## Kryteria akceptacji
- [ ] kandydat bez porównań trafia do pary przed kandydatami już ocenianymi
- [ ] para już oceniona nie wraca, dopóki istnieje para nieoceniona
- [ ] strona A/B pozostaje losowa
- [ ] przy jednym dostępnym przeciwniku dobór nie kończy się błędem

## Testy
`DuelPairingIT`: priorytet nowych, brak powtórek, losowość stron, przypadki brzegowe.

## Blokada
