---
id: T-118
epic: E1
title: Stan wyszukiwania w widoku Banku, historia przeglądarki i powrót do pozycji
status: done
depends_on: []
manual_review: true
---

## Cel
Stan wyszukiwania (dziś lokalny w `JokeList`) ma żyć w widoku Banku (`App`), reagować na historię
przeglądarki (wstecz/dalej) i po powrocie z usunięcia albo z konfliktu edycji przywracać pozycję
na przefiltrowanej liście według ID żartu, zamiast zawsze wracać na początek.

## Zakres
- Przenieść stan wyszukiwania (`search`, docelowo też filtr statusu/tagu z T-017, jeśli gotowe w
  chwili implementacji — jeśli T-017 jeszcze nie jest `done`, zostaw miejsce na te pola i dołącz
  je, gdy będą dostępne, bez blokowania tego taska) z `JokeList` do `App` jako stan widoku Banku.
- Zsynchronizować ten stan z adresem URL (query string albo historia przez `history.pushState`/
  `replaceState`, zgodnie z istniejącym wzorcem w `App.tsx` — tam już jest `history.replaceState`
  użyte przy innej okazji, zachowaj spójny styl). Przycisk wstecz/dalej przeglądarki zmienia
  wyszukiwanie/filtr zgodnie z wcześniejszym stanem.
- Po załadowaniu listy: jeśli jest zapamiętany ostatnio otwarty/wybrany `ID` żartu, przywrócić
  pozycję przewijania/zaznaczenia na tym elemencie (jeśli nadal jest na przefiltrowanej liście).
- Po usunięciu wpisu z widoku szczegółów i powrocie do listy: wrócić do najbliższego pozostałego
  wyniku na przefiltrowanej liście (nie zawsze na początek) — "najbliższy" wg pozycji usuniętego
  elementu w poprzednio widzianej liście (np. ten co był bezpośrednio pod nim, a jeśli to był
  ostatni — ten co był nad nim).
- Po rozwiązaniu konfliktu edycji (z T-115/T-116) i powrocie do listy: ta sama zasada przywracania
  pozycji na przefiltrowanej liście co wyżej.

## Poza zakresem
- Sama logika filtrowania po statusie/tagu i paginacja serwerowa (T-017) — ten task tylko
  przenosi stan i dodaje historię/pozycję, nie zmienia SPOSOBU filtrowania.
- Zmiana URL-i dla innych widoków (Arena) poza tym co już istnieje.

## Kryteria akceptacji
- [ ] stan wyszukiwania żyje w `App`, nie w `JokeList`
- [ ] zmiana wyszukiwania aktualizuje historię przeglądarki; przycisk wstecz przywraca
      poprzednie wyszukiwanie
- [ ] po załadowaniu listy z zapamiętanym ID ostatnio otwartego żartu, pozycja na liście jest
      przywrócona (widoczny/zaznaczony element), jeśli wciąż pasuje do filtra
- [ ] usunięcie wpisu i powrót do listy pokazuje najbliższy pozostały wynik, nie zawsze początek
      listy
- [ ] po rozwiązaniu konfliktu edycji i powrocie do listy obowiązuje ta sama zasada przywracania
      pozycji
- [ ] scenariusz mobilny: wywołanie konfliktu w drugiej karcie, rozwiązanie konfliktu, powrót do
      poprzedniego miejsca na przefiltrowanej liście (zgodnie z kryterium odbioru z dokumentu
      źródłowego)

## Testy
Testy `App`/`JokeList` (RTL): zmiana wyszukiwania aktualizuje historię, nawigacja wstecz
przywraca poprzedni stan, przywracanie pozycji po powrocie z usunięcia (symulacja listy, usunięcie
środkowego elementu, sprawdzenie który element jest "najbliższy"), przywracanie pozycji po
konflikcie edycji. Test e2e mobilny (Playwright, jeśli skonfigurowany; w przeciwnym razie
scenariusz RTL z dwoma zamontowanymi instancjami symulującymi dwie karty) dla scenariusza konfliktu
z dokumentu źródłowego.

## Blokada
