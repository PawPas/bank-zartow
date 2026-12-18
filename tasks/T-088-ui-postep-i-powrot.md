---
id: T-088
epic: E-AS
title: "UI JokeDetails: etap, wynik wstępny, powrót do generacji"
status: todo
depends_on: [T-068, T-087]
manual_review: false
---

## Cel
Widok szczegółów żartu ma pokazywać, co dzieje się z generacją, i pozwalać do niej wrócić.

## Zakres
- Nazwa bieżącego etapu po polsku.
- Puenty wstępne wizualnie odróżnione i zastępowane wynikiem końcowym.
- Po wejściu na ekran widok podłącza się do trwającej generacji albo pokazuje ostatni wynik.
- Komunikat o przekroczonym budżecie z T-057.

## Poza zakresem
- Zmiany w zapisie puent do Banku.
- Powiadomienia poza aplikacją.

## Kryteria akceptacji
- [ ] widać nazwę etapu trwającej generacji
- [ ] puenta wstępna jest oznaczona i znika po nadejściu wyniku końcowego
- [ ] po ponownym wejściu na ekran widać trwającą albo zakończoną generację bez uruchamiania nowej
- [ ] układ działa na szerokości 360 px

## Testy
Testy komponentu `JokeDetails` (Vitest, RTL) dla każdego kryterium; zrzuty Playwright.

## Blokada
