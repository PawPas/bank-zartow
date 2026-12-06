---
id: T-027
epic: E1
title: Opcjonalny ręczny podział żartu na wstęp i oryginalną puentę
status: todo
depends_on: [T-018, T-011]
manual_review: true
---

## Cel

Umożliwić właścicielowi opcjonalne oznaczenie granicy między wstępem a oryginalną puentą
w JokeDetails przez zaznaczenie końcowego fragmentu treści żartu. Podział jest przechowywany
jako jedna liczba całkowita — offset w Unicode code points w `joke.content` — bez duplikowania
oryginału. Gdy podział jest ustawiony, generator propozycji AI (E-RX) otrzymuje faktyczny
wstęp i puentę; JokeDetails pokazuje podgląd wstępu z wybraną alternatywą. Brak podziału
nie blokuje żadnej dotychczasowej funkcji.

## Zakres

### Model danych — migracja V5

Nowy plik `V5__joke_split.sql`:

```sql
-- Offset in Unicode code points (not UTF-16 code units) where the original
-- punchline begins within joke.content. NULL means no split is defined.
ALTER TABLE joke ADD COLUMN punchline_start INTEGER;
```

Nullable; istniejące wiersze dostają `NULL` automatycznie.

### Encja Joke

- Pole `punchlineStart` (`@Column(name = "punchline_start")`, nullable `Integer`)
- Metoda `setPunchlineStart(int offset, Instant now)`: ustawia lub aktualizuje offset
  i odświeża `updated_at`; Hibernate bumps `@Version` przy flush
- Metoda `clearPunchlineStart(Instant now)`: ustawia `null` i odświeża `updated_at`
- Walidacja (w serwisie, nie encji): `1 ≤ offset < content.codePointCount(0, content.length())`
  — intro niepuste (offset > 0) i puenta niepusta (offset < codePointCount)

### DTO JokeDetail

Pole `punchlineStart` (`Integer`, `null` gdy nie ustawiony) dodane do rekordu
`JokeDetail` i do `JokeDetail.from(joke, punchlines)`.

Interfejs TypeScript `JokeDetail` w `frontend/src/api/client.ts`:
pole `punchlineStart: number | null`.

### Polityka przy edycji treści

`PUT /api/jokes/{id}` zawsze resetuje `punchlineStart = null` atomowo w tej samej
transakcji co zmiana treści. `selectedAlternative` nie jest dotykana.
Powód: po zmianie treści stary offset nie wskazuje już na ten sam fragment — odgadywanie
starego offsetu jest niedopuszczalne.

### Nowe endpointy

**`PATCH /api/jokes/{id}/split`** — ustawia lub aktualizuje podział.

- Body: `{ "punchlineStart": <integer>, "version": <long> }`
- 200 + `JokeDetail` na sukces
- 400 `ProblemDetail` gdy offset poza zakresem (≤ 0 lub ≥ codePointCount)
- 404 gdy żart nie istnieje
- 409 gdy `version` niezgodna

**`DELETE /api/jokes/{id}/split`** — usuwa podział atomowo z version bump.

- Body: `{ "version": <long> }`
- 200 + `JokeDetail` z `punchlineStart: null`
- 404, 409 analogicznie

Oba endpointy nie zmieniają `selectedAlternative` ani `content`.

Rekordy żądań jako Java records z Bean Validation (`@NotNull` na `punchlineStart`
i `version`); walidacja zakresu offsetu w `JokeService`.

### Integracja z SSE (AlternateEndingSseController)

Bieżący kod (stub): `new AlternateEndingsRequest(joke.getContent(), joke.getContent())`.

Po zadaniu:

- `punchlineStart` ustawiony: wylicza `intro` i `originalEnding` z `content` przez
  przeliczenie code points na indeks UTF-16 (`content.codePoints().limit(offset)` →
  `String.substring`), buduje `AlternateEndingsRequest(intro, originalEnding)`
- `punchlineStart == null`: `AlternateEndingsRequest(content, "")` — generator
  dostaje pełną treść jako wstęp i pusty string jako oryginalną puentę; nie udaje
  oddzielenia, nie duplikuje treści w obu polach, nie przełącza na realnego dostawcę

### Frontend (JokeDetails)

**Wyświetlenie stanu podziału:**

- `punchlineStart == null`: przycisk „Ustaw podział"
- `punchlineStart != null`: blok „Podział ustawiony" z treścią wstępu i puenty
  (read-only), przyciski „Zmień podział" i „Usuń podział"

**Tryb ustawiania podziału (przy kliknięciu „Ustaw podział" / „Zmień podział"):**

- Read-only wyświetlenie `joke.content` (element `<pre>` lub `<textarea readonly>`)
  z instrukcją „Zaznacz końcowy fragment żartu (puentę), a następnie potwierdź."
- Po zaznaczeniu (`onSelect` / `onMouseUp` / `onKeyUp` na elemencie): podgląd podziału
  w czasie rzeczywistym (`wstęp | | puenta`)
- Przycisk „Potwierdź podział" (disabled gdy zaznaczenie puste lub poza zakresem
  — brak intro lub brak puenty)

**Konwersja UTF-16 → code points (helper w kliencie API lub module pomocniczym):**

```ts
function utf16ToCodePointOffset(str: string, utf16Idx: number): number {
  let cp = 0;
  let i = 0;
  while (i < utf16Idx) {
    const point = str.codePointAt(i)!;
    cp++;
    i += point > 0xffff ? 2 : 1;
  }
  return cp;
}
```

Walidacja przed wysłaniem: `cpOffset > 0` i `cpOffset < [...content].length`; błąd
wyświetlany w UI bez wysyłania.

**Podgląd z alternatywą:**

Gdy `punchlineStart != null` i jest wybrana alternatywa — sekcja „Podgląd z wybraną
alternatywą" wyświetla `intro + selected.content`. Whitespace round-trip: żadnej
normalizacji; `intro = content.slice(0, utf16IndexOf(punchlineStart))` (odwrotna
konwersja cp→UTF-16 indeks po stronie JS).

Gdy `punchlineStart != null` i brak alternatyw — sekcja „Podgląd" wyświetla sam wstęp.

**Miękki nudge przy sekcji AI:**

Gdy `punchlineStart == null` i widoczny jest przycisk „Zaproponuj 3 puenty" — statyczny
komunikat „Lepsze propozycje przy ustawionym podziale — możesz generować bez niego."
Przycisk działa normalnie.

**Ostrzeżenie przy edycji treści:**

Gdy `punchlineStart != null` — statyczny tekst widoczny w sekcji edycji treści:
„Zapisanie nowej treści usunie ustawiony podział." Pojawia się gdy split jest ustawiony,
znika gdy reset.

**Obsługa błędów wersji (409) przy set/clear split:**

Analogiczna do istniejącej obsługi konfliktu w JokeDetails — pokazuje komunikat
i przycisk „Odśwież".

### Klient API (client.ts)

- `setSplit(jokeId: number, punchlineStart: number, version: number): Promise<JokeDetail>`
- `clearSplit(jokeId: number, version: number): Promise<JokeDetail>`
- `JokeDetail.punchlineStart: number | null`

## Poza zakresem

- Automatyczne cięcie po ostatniej kropce, spacji lub przez AI
- Podgląd planszy (szablony E2) ani eksport
- Usuwanie i podmiana wybranej alternatywy (T-019)
- Obsługa wielu użytkowników
- Realny dostawca AI (T-012, gate właściciela)
- Automatyczny wybór innej alternatywy po zmianie lub usunięciu podziału
- Tagowanie i statusy (T-015, T-016, T-017) — niezależne

## Kryteria akceptacji

- [ ] Żart bez podziału: `POST /api/jokes`, `GET /api/jokes`, `GET /api/jokes/{id}`,
  `PUT /api/jokes/{id}` działają identycznie jak przed taskiem; odpowiedź zawiera
  `punchlineStart: null`; istniejące dane (żarty już w bazie) przechodzą migrację
  bez błędów i są odczytywalne
- [ ] Użytkownik zaznacza końcowy fragment w trybie podziału w JokeDetails; po
  potwierdzeniu `GET /api/jokes/{id}` zwraca `punchlineStart` ≥ 1 i < liczby code
  points w `content`
- [ ] `PATCH /api/jokes/{id}/split` z `punchlineStart = 0` lub
  `punchlineStart ≥ content.codePointCount()` odpowiada 400 bez zmiany stanu bazy
- [ ] `PATCH /api/jokes/{id}/split` lub `DELETE /api/jokes/{id}/split` z przestarzałą
  `version` odpowiadają 409; `punchlineStart` pozostaje bez zmian
- [ ] Gdy split ustawiony i istnieje wybrana alternatywa, JokeDetails wyświetla sekcję
  „Podgląd z wybraną alternatywą" = `intro + selected.content`; `joke.content`
  w API nie jest modyfikowany
- [ ] `PUT /api/jokes/{id}` (zmiana treści) ustawia `punchlineStart = null` atomowo;
  kolejne `GET /api/jokes/{id}` zwraca `punchlineStart: null`; JokeDetails pokazuje
  ostrzeżenie przy zapisywaniu treści gdy podział był ustawiony
- [ ] `DELETE /api/jokes/{id}/split` zwraca `punchlineStart: null` i nową wersję
  żartu; `selectedAlternative` nie jest zmieniana; operacja atomowa
- [ ] Gdy split ustawiony, `GET /api/jokes/{id}/alternate-endings/stream` przekazuje
  do `AlternateEndingsService` faktyczny wstęp i oryginalną puentę (nie pełną treść
  w obu polach); weryfikacja w teście jednostkowym/IT na danych z ustawionym splitem
- [ ] Gdy split nieustawiony, przycisk „Zaproponuj 3 puenty" jest dostępny; UI
  pokazuje miękki komunikat zachęcający do ustawienia podziału
- [ ] Żaden test nie wywołuje realnego dostawcy AI; brak sekretów w repozytorium

## Testy

**Backend IT (Testcontainers / real PostgreSQL):**

- `setSplitBoundaryAndReturnsUpdatedDetail` — PATCH /split + GET potwierdza
  `punchlineStart`, wersja bumped
- `rejectsSplitOffsetAtZero` — PATCH z `punchlineStart=0` → 400
- `rejectsSplitOffsetAtOrBeyondContentLength` — PATCH z offset ≥ codePointCount → 400
- `rejectsSplitWithVersionConflict` — PATCH z nieaktualną wersją → 409, stan bez zmian
- `clearsSplitExplicitly` — DELETE /split → `punchlineStart: null`, nowa wersja,
  `selectedAlternative` niezmieniona
- `clearsSplitOnContentEdit` — PUT /api/jokes/{id} → `punchlineStart: null`
  w odpowiedzi i przy kolejnym GET
- `existingDataNullSafe` — wiersze bez `punchline_start` (NULL) obsługiwane przez
  GET /api/jokes, GET /api/jokes/{id}, PUT /api/jokes/{id} bez błędów
- `sseControllerUsesActualSplitParts` — `AlternateEndingsRequest.intro` i
  `.originalEnding` poprawne gdy split ustawiony (weryfikacja przez mock generatora)
- `sseControllerFallbackWhenNoSplit` — `intro = content`, `originalEnding = ""`
  gdy `punchlineStart == null`

**Frontend (React Testing Library, bez providera AI):**

- `displaysSetSplitButtonWhenNoSplitDefined`
- `showsSplitSectionsAfterSplitConfirmed`
- `showsPreviewWithSelectedAlternativeWhenSplitSet`
- `showsNudgeOnAiSectionWhenNoSplit`
- `showsWarningBeforeSavingContentWhenSplitSet`

## Blokada
