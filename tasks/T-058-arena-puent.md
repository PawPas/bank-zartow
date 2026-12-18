---
id: T-058
epic: E-FB
title: "Arena puent: tryb ARENA_PUNCHLINES"
status: done
depends_on: []
manual_review: true
---

## Cel
Głosy na puenty do tego samego wstępu są bezpośrednim sygnałem dla sędziów AI; zbieranie ich ma ruszyć przed budową turnieju.

## Zakres
- Dobór par w trybie `ARENA_PUNCHLINES`: dwie różne puenty o tym samym `setup_group_id`.
- Osobny zakres rankingu dla puent, niezależny od rankingu żartów.
- Głosowanie i replay obsługują nowy tryb tym samym mechanizmem co `ARENA_JOKES`.
- Przekazanie lub odtworzenie trybu Areny przy zapisie głosu: `VoteTransactor` nie wpisuje już
  `ARENA_JOKES` na stałe, lecz utrwala tryb pary przed głosowaniem (albo odtwarza go po
  `duelId`), bo sam `duelId` nie wystarcza do odtworzenia trybu.
- Walidacja po zablokowaniu rekordów: obie puenty w parze muszą być różne i mieć wspólny wstęp
  (`setup_group_id`); głos na puenty z różnych wstępów jest odrzucany.
- Przełącznik trybu w zakładce Arena; wstęp pokazany raz, pod nim dwie puenty.

## Poza zakresem
- Zmiana algorytmu Elo.
- Dobór par inny niż losowy (T-089).
- Zmiany w trybie `ARENA_JOKES`.

## Kryteria akceptacji
- [ ] para w trybie puent to dwie różne puenty o tym samym `setup_group_id`
- [ ] głos jest zapisywany z trybem pary (przekazanym lub odtworzonym), a nie na stałe jako `ARENA_JOKES`
- [ ] przed zapisem głosu, po zablokowaniu rekordów, sprawdzane jest, że puenty są różne i mają wspólny wstęp
- [ ] głos na puenty z różnych wstępów jest odrzucany, bez zmiany historii i Elo
- [ ] ranking puent jest w osobnym zakresie i głos w jednym trybie nie zmienia rankingu drugiego
- [ ] brak par daje tę samą czytelną odpowiedź co w trybie żartów
- [ ] UI pozwala przełączyć tryb i działa na szerokości 360 px
- [ ] żądanie `mode=ARENA_PUNCHLINES` nie zwraca już 400

## Testy
IT doboru par i głosu w nowym trybie (z utrwaleniem/odtworzeniem trybu), IT rozdzielności rankingów, IT replay; IT odrzucenia głosu na puenty z różnych wstępów bez zmiany historii i Elo; testy komponentów Areny.

## Blokada
