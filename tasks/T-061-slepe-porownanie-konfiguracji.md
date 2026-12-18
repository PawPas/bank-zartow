---
id: T-061
epic: E-EV
title: Ślepe porównanie konfiguracji pipeline'u w Arenie
status: done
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
- Identyczni zwycięzcy: gdy pierwsze miejsce A i pierwsze miejsce B to ta sama puenta
  (np. A = [X] i B = [X, Y]), nie powstaje para do głosowania. T-058 wymaga w parze dwóch różnych
  puent, więc wynik eksperymentu zapisywany jest ze statusem `IDENTICAL` bez tworzenia pojedynku,
  bez głosu i bez zmiany Elo. Taki wynik jest pokazywany w raporcie osobno i wyłączony z mianownika
  odsetka zwycięstw.
- Rekord próby zapisywany PRZED wywołaniem modelu (już w T-061): ID próby, skrót (hash) wstępu,
  skrót (hash) oryginalnej puenty, wariant (etykieta) konfiguracji oraz status przebiegu.
  Hash wstępu + oryginalnej puenty jest identyfikatorem wersji wejścia; T-068 może później
  wykorzystać ten sam identyfikator wersji wejścia. Wystąpienie wyniku (`occurrence`) powstaje
  dopiero z puenty zwróconej przez generację — gdy generacja nie zwróci puenty (timeout/błąd),
  rekord próby dostaje status błędu, ale occurrence nie powstaje.
- Raport: odsetek wygranych per etykieta w rozstrzygniętych porównaniach; remisy, „obie słabe”,
  statusy `IDENTICAL`, braki wyniku i brak danych raportowane oddzielnie i wyłączone z mianownika
  odsetka zwycięstw.

## Poza zakresem
- Automatyczne generowanie tej samej puenty w dwóch trybach.
- Zmiana doboru par w zwykłym trybie Areny (eksperyment ma własny dobór pierwszych miejsc).

## Kryteria akceptacji
- [ ] przed wywołaniem modelu zapisywany jest rekord próby: ID próby, hash wstępu, hash oryginalnej puenty, wariant konfiguracji i status przebiegu
- [ ] każdy wynik AI ma zapisane wystąpienie z `generation_id`, pozycją, `candidate_id` i etykietą konfiguracji, nawet gdy kandydat jest zdeduplikowany; gdy generacja nie zwróci puenty (timeout/błąd), occurrence nie powstaje, a rekord próby ma status błędu
- [ ] da się odtworzyć pełne [X, Y] w tej kolejności przy jednym rekordzie X w Arenie
- [ ] eksperyment zestawia pierwsze miejsce A z pierwszym miejscem B dla identycznego wstępu i oryginalnej puenty, z losowanymi stronami i bez doboru po Elo (T-089)
- [ ] identyczni zwycięzcy A i B dają status `IDENTICAL` bez pojedynku, głosu i zmiany Elo; raport pokazuje je osobno i wyłącza z mianownika odsetka zwycięstw
- [ ] żadna odpowiedź API Areny nie zawiera etykiety, modelu ani wersji promptu
- [ ] raport podaje odsetek wygranych per etykieta i liczbę porównań, a remisy, „obie słabe”, statusy `IDENTICAL`, braki wyniku i brak danych pokazuje oddzielnie

## Testy
IT zapisu wystąpienia i odtworzenia pełnego [X, Y] przy jednym X, IT kontraktu API Areny (brak pól), test jednostkowy raportu (remisy, „obie słabe”, `IDENTICAL`, brak danych), test losowania stron eksperymentu. Trzy przypadki: (a) wspólny zwycięzca X dla A i B → status `IDENTICAL`, brak pojedynku i brak zmiany Elo; (b) brak wyniku jednej konfiguracji (timeout) → zapisany rekord próby ze statusem błędu i brak occurrence; (c) zmiana oryginalnej puenty przy niezmienionym wstępie → inna wersja wejścia (inny hash), więc para nie powstaje.

## Blokada
