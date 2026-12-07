---
id: T-028
epic: E1
title: Edytor dwóch pól: Wstęp i Oryginalna puenta
status: done
depends_on: [T-027]
manual_review: true
---

## Cel

Zastąpić selector zaznaczania tekstu w JokeDetails dwoma oddzielnymi polami
tekstowymi (Wstęp / Oryginalna puenta) z atomowym zapisem do nowego endpointu
`PUT /api/jokes/{id}/editor`. Decyzja właściciela z 2026-12-07: "dwa textarea
Wstęp / Oryginalna puenta, bez selection i Ustaw podział".

## Zakres

### Nowy endpoint `PUT /api/jokes/{id}/editor`

Body: `{ "intro": "<string>", "ending": "<string>", "version": <long> }`.

- `content = intro + ending` (lossless concat bez normalizacji, bez separatora)
- `punchlineStart = codePointCount(intro)` gdy `ending` niepuste, `null` gdy puste
- 200 + `JokeDetail` na sukces
- 400 gdy `intro` jest pusty (BlankJokeContentException → ProblemDetail pl-PL)
- 404 gdy żart nie istnieje
- 409 gdy `version` niezgodna

Istniejące endpointy (`PUT /api/jokes/{id}`, `PATCH /api/jokes/{id}/split`,
`DELETE /api/jokes/{id}/split`) pozostają bez zmian.

### Backend

- Nowy rekord `JokeEditorSaveRequest(intro, ending, version)` z `@NotNull`
- Nowa metoda `Joke.setEditorContent(content, punchlineStart, now)` —
  ustawia content, punchlineStart i updatedAt atomowo, bez czyszczenia split
- Nowa metoda `JokeService.updateEditorFields(id, intro, ending, expectedVersion)` —
  brak normalizacji, walidacja: intro.isBlank() → BlankJokeContentException
- Nowy handler w `JokeController`: `PUT /{id}/editor`

### Frontend (JokeDetails.tsx)

- Usunąć: stan splitMode, splitSelectionStart, busySplit; handlery
  handleConfirmSplit, handleClearSplit; sekcja split-picker
- Dodać: stan `introDraft`, `endingDraft` (+ ich refs)
- Mapowanie przy ładowaniu: punchlineStart=null → introDraft=content, endingDraft="";
  punchlineStart!=null → introDraft=content[0..offset], endingDraft=content[offset..]
- Oba pola tekstowe w jednym formularzu, jeden przycisk "Zapisz"
- Zapis atomowy przez `updateEditorFields(jokeId, introDraft, endingDraft, version)`
- Każdy zapis invaliduje strumień SSE (split mógł się zmienić)
- Gdy endingDraft niepuste i jest wybrana alternatywa → sekcja podglądu
- Soft nudge w sekcji AI gdy endingDraft puste
- Stare ostrzeżenie D-27-1 i guard "Zapisz treść, aby ustawić podział" → usunąć

### Frontend (client.ts)

- Dodać `updateEditorFields(jokeId, intro, ending, version)` →
  `PUT /api/jokes/{jokeId}/editor`
- Usunąć `setSplit`, `clearSplit`, `updateJoke` (nieużywane przez nowy UI)

## Poza zakresem

- Zmiany w `JokeSplitIT` ani `JokeSplitSseIT` (backend split endpoints pozostają)
- Normalizacja tekstu w nowym endpoincie (lossless round-trip)
- Nowe migracje Flyway (schemat bez zmian)
- Podgląd planszy (E2)
- Usuwanie alternatywnych puent (T-019)

## Kryteria akceptacji

- [ ] JokeDetails pokazuje dwa niezależne pola tekstowe: "Wstęp" i "Oryginalna puenta"
- [ ] Żart bez podziału: Wstęp = pełna treść, Oryginalna puenta = puste
- [ ] Żart z podziałem: oba pola uzupełnione; no-edit-save daje tę samą treść i ten
      sam punchlineStart (round-trip lossless, zachowanie whitespace/emoji/CRLF)
- [ ] Zapis z pustą Oryginalną puentą → punchlineStart: null; GET potwierdza
- [ ] Zapis z niepustą Oryginalną puentą → punchlineStart = codePointCount(intro);
      GET potwierdza content = intro+ending
- [ ] 409 na nieaktualnej wersji → stan bazy niezmieniony, UI pokazuje conflict message
- [ ] Każdy zapis anuluje aktywny strumień SSE (epoch invalidated)
- [ ] Oryginalna treść i wybrana alternatywna puenta pozostają nienaruszone po zapisie
- [ ] 401 → onSessionExpired; puste intro → 400 bez zapisu
- [ ] `make test-fast` i `make test` zielone

## Testy

**Backend IT (JokeEditorSaveIT):**
- `savesIntroAndEndingAtomically` — PUT /editor z intro+ending → content=intro+ending, punchlineStart=codePointCount(intro), version bumped
- `emptyEndingClearsSplit` — PUT /editor z ending="" → punchlineStart:null
- `rejectsVersionConflict` — stale version → 409, stan bez zmian
- `noEditRoundtripPreservesExactContent` — split → załaduj pola → PUT bez zmiany → GET = identyczny content i punchlineStart
- `unicodeAndCRLFExact` — emoji/CRLF w intro → content i punchlineStart poprawne
- `rejectsBlankIntro` — intro="" → 400
- `requiresCsrf` — PUT bez tokenu CSRF → 403

**Frontend (JokeDetails.test.tsx):**
- Dwa niezależne pola tekstowe: edycja intro nie zmienia ending i odwrotnie
- Legacy/existing mapping no-edit roundtrip: unsplit i split
- Empty ending czyści split (mock API)
- Conflict 409 unchanged
- Unicode/CRLF whitespace exact round-trip w polach
- Original vs selected no overwrites
- Auth/CSRF/stale errors (401, 409)
- Mock stream: stream invalidated on editor save

## Blokada

Pusta.
