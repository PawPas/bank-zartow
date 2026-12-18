---
id: T-070
epic: E-WR
title: Writer sparametryzowany mechanizmem komediowym
status: todo
depends_on: [T-069]
manual_review: false
---

## Cel
Różne mechanizmy humoru dają różne puenty; jeden Writer z jednym promptem zawęża pulę.

## Zakres
- Parametry wywołania Writera: mechanizm (absurd, gra słów, antyklimaks, odwrócenie, hiperkonkret, czarny humor) i liczba propozycji.
- Czarna lista z T-069 przekazywana w wiadomości użytkownika jako dane.
- Nowa wersja promptu Writera w pliku.
- Deduplikacja w trybie parametryzowanym działa po TEKŚCIE puenty, nie po technice: osiem różnych
  puent z etykietą „absurd” zostaje, odpadają tylko powtórzone teksty. Obecna reguła
  `deduplicateByTechnique` (jeden tekst na technikę) zostaje wyłącznie w trybie `classic`.
- Unikalne ID kandydatów nadawane po stronie serwera przed połączeniem pul w T-072; lokalne ID
  typu `w1…w8` z odpowiedzi Writera nie są używane jako klucz, bo kilku autorów może zwrócić te same.

## Poza zakresem
- Równoległe uruchamianie wielu writerów (T-072).
- Personalizacja przykładami (T-090).

## Kryteria akceptacji
- [ ] bez parametrów Writer zachowuje się jak dziś (do 3 propozycji), z deduplikacją po technice w `classic`
- [ ] z parametrami zwraca do żądanej liczby propozycji z nazwą mechanizmu
- [ ] w trybie parametryzowanym osiem różnych puent z jedną techniką zostaje, a odpadają tylko powtórzone teksty
- [ ] każdy kandydat dostaje unikalne ID nadane po stronie serwera, niezależne od lokalnych ID `w1…w8`
- [ ] czarna lista trafia do wiadomości użytkownika, nie do promptu systemowego

## Testy
`WriterRoleTest`: budowa wiadomości z mechanizmem i czarną listą, limit liczby, zgodność wsteczna, deduplikacja po tekście w trybie parametryzowanym; test: dwóch autorów po osiem różnych tekstów, jedna technika na autora, te same lokalne ID `w1…w8` — wynik zachowuje 16 poprawnie przypisanych recenzji.

## Blokada
