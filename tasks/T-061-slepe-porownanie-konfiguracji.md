---
id: T-061
epic: E-EV
title: Ślepe porównanie konfiguracji pipeline'u w Arenie
status: todo
depends_on: [T-056, T-058]
manual_review: true
---

## Cel
O tym, czy nowy tryb jest śmieszniejszy, mają decydować głosy właściciela oddane bez wiedzy o pochodzeniu puenty.

## Zakres
- Migracja: etykieta konfiguracji (tryb pipeline'u i wariant).
- Dedupikacja kandydata zachowana: `saveOrFind` nadal zwraca istniejący rekord dla tej samej
  pary (właściciel, wstęp, puenta). Osobno zapisywane jest WYSTĄPIENIE wyniku (`occurrence`)
  z `generation_id`, pozycją w wyniku, `candidate_id` i wersją (etykietą) konfiguracji —
  w osobnej tabeli/rekordzie, nie na samym `joke_candidate`. Dzięki temu, gdy `classic`
  zwróci [X], a `wide` zwróci [X, Y], oba przebiegi zachowują pełny ślad mimo jednego rekordu X.
- Eksperyment ślepego porównania: dla identycznego wstępu i oryginalnej puenty porównywane jest
  pierwsze miejsce z konfiguracji A z pierwszym miejscem z konfiguracji B. Głos wiązany z tymi
  dwoma wynikami, strony (A/B) losowane. Eksperyment pomija dobór rywali po Elo z T-089.
- Raport: odsetek wygranych per etykieta w rozstrzygniętych porównaniach; remisy, „obie słabe”,
  braki wyniku i brak danych raportowane oddzielnie.

## Poza zakresem
- Automatyczne generowanie tej samej puenty w dwóch trybach.
- Zmiana doboru par w zwykłym trybie Areny (eksperyment ma własny dobór pierwszych miejsc).

## Kryteria akceptacji
- [ ] każdy wynik AI ma zapisane wystąpienie z `generation_id`, pozycją, `candidate_id` i etykietą konfiguracji, nawet gdy kandydat jest zdeduplikowany
- [ ] da się odtworzyć pełne [X, Y] w tej kolejności przy jednym rekordzie X w Arenie
- [ ] eksperyment zestawia pierwsze miejsce A z pierwszym miejscem B dla identycznego wstępu i oryginalnej puenty, z losowanymi stronami i bez doboru po Elo (T-089)
- [ ] żadna odpowiedź API Areny nie zawiera etykiety, modelu ani wersji promptu
- [ ] raport podaje odsetek wygranych per etykieta i liczbę porównań, a remisy, „obie słabe”, braki wyniku i brak danych pokazuje oddzielnie

## Testy
IT zapisu wystąpienia i odtworzenia pełnego [X, Y] przy jednym X, IT kontraktu API Areny (brak pól), test jednostkowy raportu (remisy, „obie słabe”, brak danych), test losowania stron eksperymentu.

## Blokada
