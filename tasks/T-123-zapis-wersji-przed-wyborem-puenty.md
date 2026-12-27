---
id: T-123
epic: E1
title: "Zapis wersji żartu przed wyborem puenty"
status: todo
depends_on: [T-122]
manual_review: true
---

## Cel
Od T-122 `PunchlineService.selectPunchline` zastępuje zakończenie w `Joke.content`. Zakończenie, którego nie ma na liście alternatyw, przepada. Przed podmianą ma powstać jego trwała kopia.

## Decyzja właściciela
D-W-1 (2026-12-27): wybór puenty może zmieniać treść żartu, jeśli poprzednia wersja jest wcześniej zapisana. Zmiana SCOPE 0.9.

## Zakres
- Migracja `V23__create_joke_version.sql`: tabela `joke_version` z polami `id`, `joke_id` (FK do `joke`, `on delete cascade`), `content`, `punchline_start` (nullable), `reason`, `created_at`. Indeks `(joke_id, created_at desc, id desc)`.
- Encja, repozytorium i `JokeVersionService.snapshot(joke, reason)` w pakiecie `joke`. Wiersz zawiera stan żartu sprzed zmiany, bieżący stan pozostaje w `joke`.
- Wywołanie w `selectPunchline` po sprawdzeniu wersji, a przed zmianą treści, w tej samej transakcji, z powodem `BEFORE_SELECT`.
- Bez kopii, gdy nowa treść i granica podziału są identyczne z obecnymi.
- Frontend: przed „Ustaw jako wybraną” i „Ustaw jako główną puentę” zapisać oczekujący szkic (`flushPendingSave`) i użyć wersji po zapisie. Błąd lub konflikt zapisu blokuje wybór.

## Poza zakresem
Odczyt i przywracanie (T-124), UI (T-125), wersje z autosave (T-128).

## Kryteria akceptacji
- [ ] wybór puenty B w żarcie z zakończeniem A zapisuje dokładnie jedną wersję z pełną treścią A i jej `punchline_start`
- [ ] promowanie propozycji AI (dodanie i wybór) również zapisuje jedną wersję
- [ ] ponowny wybór tej samej puenty nie tworzy wersji, jeśli treść się nie zmienia
- [ ] konflikt `409` nie zostawia ani wersji, ani zmiany treści
- [ ] niezapisany szkic jest zapisywany przed wyborem i nie przepada
- [ ] usunięcie żartu usuwa jego wersje
- [ ] migracja przechodzi na bazie z istniejącymi żartami i nie zmienia ich treści

## Testy
IT: żart z podziałem i bez, emoji i polskie znaki, konflikt, wycofanie transakcji, kaskada, migracja z V22. Vitest: wybór przy niezapisanym szkicu oraz przy błędzie zapisu.

## Blokada
