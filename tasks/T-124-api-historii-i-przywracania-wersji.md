---
id: T-124
epic: E1
title: "API historii i przywracania wersji żartu"
status: done
depends_on: [T-123]
manual_review: true
---

## Cel
Udostępnić zapisane wersje i umożliwić bezpieczny powrót do każdej z nich.

## Zakres
- `GET /api/jokes/{id}/versions`: lista od najnowszej, z paginacją: id, data, powód, treść, `punchlineStart`.
- `POST /api/jokes/{id}/versions/{versionId}/restore` z polem `version` (blokada optymistyczna). Zwraca `JokeDetail`.
- Przywrócenie w jednej transakcji: zapisuje obecny stan z powodem `BEFORE_RESTORE`, wstawia treść i granicę ze wskazanej wersji, podbija wersję żartu.
- Uzgodnienie wyboru: wybrana zostaje puenta o treści równej przywróconemu zakończeniu. Jeśli takiej nie ma, żadna nie jest wybrana. Najpierw flush odznaczenia, potem zaznaczenie (unikalny indeks).

## Poza zakresem
Porównywanie wersji (diff), przywracanie tagów, statusu i listy alternatyw.

## Kryteria akceptacji
- [ ] po przywróceniu treść i granica podziału są identyczne ze wskazaną wersją
- [ ] stan sprzed przywrócenia jest w historii i też można go przywrócić
- [ ] nieaktualna `version` daje `409` bez zmian w bazie
- [ ] wersja innego żartu daje `404`
- [ ] po przywróceniu wybrana puenta zgadza się z zakończeniem albo żadna nie jest wybrana
- [ ] przywrócenie treści identycznej z obecną niczego nie zapisuje

## Testy
IT dla każdego kryterium oraz sekwencja A → B → przywróć A → przywróć B.

## Blokada
