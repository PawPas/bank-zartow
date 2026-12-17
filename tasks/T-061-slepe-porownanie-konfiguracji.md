---
id: T-061
epic: E-EV
title: Ślepe porównanie konfiguracji pipeline'u w Arenie
status: todo
depends_on: [T-056]
manual_review: true
---

## Cel
O tym, czy nowy tryb jest śmieszniejszy, mają decydować głosy właściciela oddane bez wiedzy o pochodzeniu puenty.

## Zakres
- Migracja: etykieta konfiguracji na `joke_candidate` (tryb pipeline'u i wariant).
- Etykieta ustawiana przy zapisie kandydata AI.
- Raport: odsetek wygranych per etykieta w rozstrzygniętych porównaniach.

## Poza zakresem
- Automatyczne generowanie tej samej puenty w dwóch trybach.
- Zmiana doboru par.

## Kryteria akceptacji
- [ ] każdy nowy kandydat AI ma zapisaną etykietę konfiguracji
- [ ] żadna odpowiedź API Areny nie zawiera etykiety, modelu ani wersji promptu
- [ ] raport podaje odsetek wygranych per etykieta i liczbę porównań, na których się opiera

## Testy
IT zapisu etykiety, IT kontraktu API Areny (brak pól), test jednostkowy raportu.

## Blokada
