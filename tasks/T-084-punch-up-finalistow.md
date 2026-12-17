---
id: T-084
epic: E-PU
title: Punch-up finalistów turnieju
status: todo
depends_on: [T-081]
manual_review: false
---

## Cel
Najlepsze puenty zwykle da się jeszcze skrócić i wyostrzyć.

## Zakres
- Doctor dostaje najlepsze K puent z turnieju (domyślnie 4) i zwraca do 2 wariantów na puentę: krócej, słowo-niespodzianka na końcu, konkret zamiast ogółu.
- Nowa wersja promptu Doctora w pliku.
- Warianty zapisywane w `generation_candidate` z odniesieniem do oryginału.

## Poza zakresem
- Mecze wariantów (T-085).
- Zmiana Doctora w trybie `classic`.

## Kryteria akceptacji
- [ ] oryginał finalisty zawsze pozostaje w puli
- [ ] wariant identyczny z oryginałem po normalizacji jest pomijany
- [ ] błąd Doctora pozostawia ranking turnieju bez zmian

## Testy
`DoctorRoleTest` dla nowego trybu; test pominięcia duplikatu i błędu.

## Blokada
