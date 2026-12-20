---
id: T-099
epic: E-RT
title: "Brak poziomego przewijania"
status: done
depends_on: []
manual_review: false
---

## Problem
Długie zlepki (np. „HIPERKONKRETZaakceptowana”) rozpychają stronę i cały
widok przesuwa się w bok.

## Zmiana
Długie słowa i badge'e zawijają się, zamiast rozpychać kontener.

## Kryteria akceptacji
- [x] Przy 320, 375 i 430 px `document.documentElement.scrollWidth <=
      clientWidth` na widoku żartu z rozwiniętą listą 38 puent.
- [x] Długie słowa i badge'e zawijają się w obrębie kontenera.
- [x] Test e2e (w Playwright, jeśli jest w repo) sprawdza ten warunek.

## Blokada
Zależne logicznie od T-098 (badge'e jako osobne elementy) — zalecana
kolejność: T-098 przed T-099, choć oba mogą być implementowane
niezależnie, jeśli badge'e z T-098 i tak otrzymają CSS wrap w tym tasku.
