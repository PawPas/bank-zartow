---
id: T-058
epic: E-FB
title: Arena puent: tryb ARENA_PUNCHLINES
status: todo
depends_on: []
manual_review: true
---

## Cel
Głosy na puenty do tego samego wstępu są bezpośrednim sygnałem dla sędziów AI; zbieranie ich ma ruszyć przed budową turnieju.

## Zakres
- Dobór par w trybie `ARENA_PUNCHLINES`: dwie różne puenty o tym samym `setup_group_id`.
- Osobny zakres rankingu dla puent, niezależny od rankingu żartów.
- Głosowanie i replay obsługują nowy tryb tym samym mechanizmem co `ARENA_JOKES`.
- Przełącznik trybu w zakładce Arena; wstęp pokazany raz, pod nim dwie puenty.

## Poza zakresem
- Zmiana algorytmu Elo.
- Dobór par inny niż losowy (T-089).
- Zmiany w trybie `ARENA_JOKES`.

## Kryteria akceptacji
- [ ] para w trybie puent to dwie różne puenty o tym samym `setup_group_id`
- [ ] ranking puent jest w osobnym zakresie i głos w jednym trybie nie zmienia rankingu drugiego
- [ ] brak par daje tę samą czytelną odpowiedź co w trybie żartów
- [ ] UI pozwala przełączyć tryb i działa na szerokości 360 px
- [ ] żądanie `mode=ARENA_PUNCHLINES` nie zwraca już 400

## Testy
IT doboru par i głosu w nowym trybie, IT rozdzielności rankingów, IT replay; testy komponentów Areny.

## Blokada
