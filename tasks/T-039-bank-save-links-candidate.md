---
id: T-039
epic: E-AR
title: Zapis do Banku wiąże się z istniejącym kandydatem (bez drugiej tożsamości)
status: todo
depends_on: [T-037, T-038]
manual_review: true
---

## Cel
Zapisanie wybranej propozycji w Banku (`POST /api/jokes/{id}/punchlines`) nie może tworzyć
drugiej, niezależnej tożsamości rankingowej tego samego tekstu — musi się powiązać z już
istniejącym `candidateId` z T-038 (albo utworzyć kandydata `USER_CREATED`, jeśli tekst wpisano
ręcznie, poza przepływem generowania).

## Zakres
- `PunchlineService`/kontroler: gdy zapisywany tekst odpowiada (po `content_hash`) istniejącemu
  `joke_candidate` tego właściciela — użyć go, nie twórz nowego.
- Gdy tekst nie odpowiada żadnemu kandydatowi (ręczne dopisanie puenty bez przejścia przez
  generowanie) — utworzyć nowy `joke_candidate` z `origin=USER_CREATED`.
- Analogicznie dla zapisu całego żartu ręcznie (`POST /api/jokes`) — kandydat
  `origin=USER_CREATED`, `setup`=cały content, `punchline`="" lub odrębna reprezentacja żartu
  bez podziału (do ustalenia przy implementacji: żart bez `punchline_start` to pojedynczy
  kandydat ARENA_JOKES, nie wymaga pola `punchline` wypełnionego).
- Edycja treści żartu (`JokeService.updateContent`) **nie zmienia** istniejącego `joke_candidate`
  (snapshot zamrożony) — nowa treść, jeśli ma być oceniana, dostaje nowego kandydata przy
  następnym zapisie/generowaniu.

## Poza zakresem
- UI do przeglądania kandydatów.
- Usuwanie/archiwizacja kandydatów (T-049 — retencja).

## Kryteria akceptacji
- [ ] zapis wybranej propozycji AI do Banku nie tworzy drugiego `joke_candidate` dla tego
      samego tekstu
- [ ] ręczne dopisanie puenty/żartu tworzy kandydata `USER_CREATED`
- [ ] edycja treści żartu nie zmienia zamrożonego snapshotu istniejących kandydatów
- [ ] usunięcie wybranej puenty (reguła uproszczona z T-019/T-022) nie usuwa `joke_candidate`
      (historia ocen w Arenie musi przetrwać niezależnie od Banku)

## Testy
- Test integracyjny: generuj → zapisz do Banku → sprawdź że `candidateId` z SSE == kandydat
  powiązany z zapisaną puentą.
- Test: ręczna puenta → nowy kandydat USER_CREATED.
- Test: edycja żartu → stary kandydat niezmieniony.
