---
id: T-119
epic: E1
title: Menu „Opcje" — kopiowanie, duplikowanie i usuwanie z potwierdzeniem
status: todo
depends_on: [T-117, T-017]
manual_review: true
---

## Cel
Szybkie akcje na żarcie (skopiuj widoczny tekst, zduplikuj jako nowy pomysł, usuń z
potwierdzeniem) dostępne z jednego menu „Opcje” w widoku szczegółów.

## Zakres
- Menu „Opcje” w `JokeDetails` (przycisk/ikona otwierająca krótką listę akcji — mobile-first,
  łatwe do dotknięcia).
- **Kopiuj tekst**: kopiuje do schowka tekst WIDOCZNEGO WARIANTU (jeśli wybrana jest alternatywna
  puenta z T-018/T-019 — kopiuje oryginał z tą puentą podstawioną/dołączoną zgodnie z tym, jak
  widok dziś prezentuje "widoczny wariant"; jeśli nie ma wybranej alternatywy — kopiuje
  `joke.content` bez zmian).
- **Duplikuj**: tworzy nowy żart z tą samą treścią (`content`) i tymi samymi tagami (T-016) co
  oryginał, ale z WŁASNYM nowym `id`, statusem `pomysl` (niezależnie od statusu oryginału), BEZ
  głosów/historii Areny i BEZ oznaczenia publikacji — to świeży, niezależny wpis. Duplikat nie
  kopiuje alternatywnych puent ani ich głosów.
- **Usuń**: wywołuje istniejący `DELETE /api/jokes/{id}` (T-014) z wersją, ale przez modal/dialog
  potwierdzenia ("Na pewno usunąć ten żart?") zamiast bezpośredniej akcji — żeby przypadkowe
  dotknięcie na telefonie nie kasowało wpisu.
- Po usunięciu — zachowanie przywracania pozycji na liście z T-118.
- Po zduplikowaniu — nawigacja do nowego żartu (szczegóły) albo powrót do listy z nowym wpisem
  widocznym (zdecyduj zgodnie z resztą UX apki, opisz wybór w PR).

## Poza zakresem
- Eksport, publikacja automatyczna, synchronizacja offline (poza wyceną).
- Kopiowanie/duplikowanie wielu żartów naraz (zbiorcze akcje).
- Zmiana logiki tagów/statusów samej w sobie (używa istniejącego API z T-015/T-016).

## Kryteria akceptacji
- [ ] menu „Opcje” jest dostępne z widoku szczegółów i łatwe do obsłużenia na telefonie
- [ ] kopiowanie kopiuje do schowka dokładnie widoczny wariant (oryginał albo z podstawioną
      wybraną alternatywą, zgodnie z tym co dziś widać w UI)
- [ ] duplikat ma nowe `id`, tę samą treść i tagi, status `pomysl`, zero głosów i zero oznaczenia
      publikacji, zero skopiowanych alternatywnych puent
- [ ] usuwanie wymaga potwierdzenia w dialogu przed wywołaniem `DELETE`
- [ ] anulowanie dialogu potwierdzenia nie usuwa żartu

## Testy
Testy `JokeDetails` (RTL): kliknięcie „Kopiuj” wywołuje Clipboard API z oczekiwanym tekstem
(oryginał i wariant z podstawioną alternatywą — dwa przypadki); kliknięcie „Duplikuj” tworzy nowy
żart przez klienta API z oczekiwanym payloadem (treść + tagi, bez alternatyw); kliknięcie „Usuń”
otwiera dialog, dopiero potwierdzenie wywołuje `DELETE`, anulowanie nie wywołuje niczego. IT
backendu (jeśli duplikacja wymaga nowego endpointu `POST /api/jokes/{id}/duplicate` zamiast
złożenia z istniejących — zdecyduj przy implementacji i udokumentuj w PR): nowy żart ma własne
`id`, status `pomysl`, te same tagi, zero alternatyw.

## Blokada
