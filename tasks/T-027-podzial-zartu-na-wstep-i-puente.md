---
id: T-027
epic: E1
title: Opcjonalny ręczny podział żartu na wstęp i oryginalną puentę
status: blocked
depends_on: [T-018, T-011]
manual_review: true
---

## Cel

Umożliwić właścicielowi opcjonalne oznaczenie granicy między wstępem a oryginalną puentą
w JokeDetails przez zaznaczenie końcowego fragmentu treści żartu. Podział jest przechowywany
jako jedna liczba całkowita — pozycja granicy w `joke.content` — bez duplikowania oryginału.
Gdy podział jest ustawiony, generator propozycji AI (E-RX) otrzymuje faktyczny wstęp i
oryginalną puentę; JokeDetails pokazuje podgląd wstępu z wybraną alternatywą. Brak podziału
nie blokuje żadnej dotychczasowej funkcji.

## Zakres

### Model danych — migracja Vn

Nowy plik `V<n>__joke_split.sql` (n = następny wolny numer przy implementacji; nie
rezerwować z góry):

```sql
-- Boundary offset in joke.content. NULL means no split is defined.
-- [D-27-3] Unit (code points vs UTF-16): do rozstrzygnięcia przez właściciela.
ALTER TABLE joke ADD COLUMN punchline_start INTEGER;
```

Nullable; istniejące wiersze dostają `NULL` automatycznie.

### Encja Joke

- Pole `punchlineStart` (`@Column(name = "punchline_start")`, nullable `Integer`)
- Metoda `setPunchlineStart(int offset, Instant now)`: ustawia lub aktualizuje offset
  i odświeża `updated_at`; Hibernate bumps `@Version` przy flush
- Metoda `clearPunchlineStart(Instant now)`: ustawia `null` i odświeża `updated_at`
- Walidacja (w serwisie, nie encji): `1 ≤ offset < długość content`; konkretna miara
  długości zależy od rozstrzygnięcia D-27-3

### DTO JokeDetail

Pole `punchlineStart` (`Integer`, `null` gdy nie ustawiony) dodane do rekordu
`JokeDetail` i do `JokeDetail.from(joke, punchlines)`.

Interfejs TypeScript `JokeDetail` w `frontend/src/api/client.ts`:
pole `punchlineStart: number | null`.

### Polityka przy edycji treści — PROPOZYCJA D-27-1

> **D-27-1** (do rozstrzygnięcia przez właściciela — patrz sekcja „Decyzje").
> Propozycja domyślna: `PUT /api/jokes/{id}` zawsze resetuje `punchlineStart = null`
> atomowo w tej samej transakcji co zmiana treści. `selectedAlternative` nie jest dotykana.
> Powód: po zmianie treści stary offset nie wskazuje już na ten sam fragment — odgadywanie
> starego offsetu jest niedopuszczalne.

Zależne KA i testy oznaczono `[D-27-1]`.

### Nowe endpointy

**`PATCH /api/jokes/{id}/split`** — ustawia lub aktualizuje podział.

- Body: `{ "punchlineStart": <integer>, "version": <long> }`
- 200 + `JokeDetail` na sukces
- 400 `ProblemDetail` gdy offset poza zakresem (walidacja wg D-27-3)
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

Bieżący stub (zidentyfikowany przez reviewer): `AlternateEndingSseController.java:61-62`
buduje `new AlternateEndingsRequest(joke.getContent(), joke.getContent())` — obie pola
zawierają pełną treść, co nie jest semantycznym podziałem.

**Gdy split ustawiony** (niezależne od D-27-2):

Wylicza `intro` i `originalEnding` z `content` i offsetu (przeliczenie wg D-27-3),
buduje `AlternateEndingsRequest(intro, originalEnding)`. Generator AI otrzymuje
faktycznie wyodrębniony wstęp i oryginalną puentę.

**Gdy split nieustawiony — PROPOZYCJA D-27-2:**

> **D-27-2** (do rozstrzygnięcia przez właściciela — patrz sekcja „Decyzje").
> Opcja (a): `AlternateEndingsRequest(content, "")` — generator dostaje pełną treść
> jako `intro` i pusty `originalEnding`; pola są różne, ale `originalEnding` jest pusty,
> bo bez podziału oryginalna puenta nie jest wyodrębniona (to inny tryb pracy, nie
> semantyczny podział). Generowanie działa; UI pokazuje miękki nudge.
> Opcja (b): generowanie zablokowane w UI gdy brak splitu; użytkownik musi najpierw
> ustawić podział, by wywołać SSE.
> **Propozycja domyślna: (a)** — nie blokuje istniejącej funkcji; właściciel nie
> zatwierdził zakazu generowania bez podziału. Uwaga: żadna z opcji nie twierdzi, że
> `originalEnding` jest semantycznie wyodrębniony gdy split jest nieustawiony.

Zależne KA i testy oznaczono `[D-27-2]`.

### Frontend (JokeDetails)

**Wyświetlenie stanu podziału:**

- `punchlineStart == null`: przycisk „Ustaw podział"
- `punchlineStart != null`: blok „Podział ustawiony" z treścią wstępu i puenty
  (read-only), przyciski „Zmień podział" i „Usuń podział"

**Tryb ustawiania podziału:**

- Read-only wyświetlenie `joke.content` z instrukcją „Zaznacz końcowy fragment żartu
  (puentę), a następnie potwierdź."
- Po zaznaczeniu: podgląd podziału w czasie rzeczywistym (`wstęp | | puenta`)
- Przycisk „Potwierdź podział" (disabled gdy zaznaczenie puste lub poza zakresem)

**Konwersja UI → API (zależy od D-27-3):**

Jeśli D-27-3 = code points: `selectionStart` textarea (UTF-16 code units) jest
konwertowane na code points przed wysłaniem. Implementacja przez iterację
`codePointAt`. Jeśli D-27-3 = UTF-16: wysyłamy `selectionStart` bezpośrednio.

**Podgląd z alternatywą:**

Gdy `punchlineStart != null` i jest wybrana alternatywa — sekcja „Podgląd z wybraną
alternatywą" wyświetla `intro + selected.content`. Whitespace round-trip: żadnej
normalizacji; przeliczenie offsetu na indeks JS w obie strony wg D-27-3.

Gdy `punchlineStart != null` i brak alternatyw — sekcja „Podgląd" wyświetla sam wstęp.

**Miękki nudge przy sekcji AI — PROPOZYCJA D-27-2:**

Zależy od decyzji D-27-2: dla opcji (a) — statyczny komunikat „Lepsze propozycje przy
ustawionym podziale — możesz generować bez niego." widoczny gdy `punchlineStart == null`;
dla opcji (b) — przycisk „Zaproponuj 3 puenty" jest wyłączony lub ukryty gdy brak splitu.

**Ostrzeżenie przy edycji treści — PROPOZYCJA D-27-1:**

Zależy od decyzji D-27-1: dla prop. domyślnej (PUT czyści split) — statyczny tekst
„Zapisanie nowej treści usunie ustawiony podział." widoczny gdy split jest ustawiony.

**Obsługa błędów wersji (409) przy set/clear split:**

Analogiczna do istniejącej obsługi konfliktu w JokeDetails — komunikat i przycisk „Odśwież".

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

## Decyzje do podjęcia przez właściciela

Trzy decyzje projektowe są propozycjami — właściciel zatwierdza lub zmienia
przed startem implementacji. Zależne KA i testy są oznaczone `[D-27-X]`.

| ID | Pytanie | Propozycja domyślna | Stan |
|----|---------|---------------------|------|
| D-27-1 | Czy `PUT /api/jokes/{id}` (zmiana treści) zawsze czyści `punchlineStart = null` atomowo? Alternatywa: nie czyści — właściciel definiuje reguły lub brak polityki. | Tak — czyści atomowo; brak zgadywania starego offsetu | do podjęcia |
| D-27-2 | Tryb generowania gdy split nieustawiony: (a) generowanie działa z `AlternateEndingsRequest(content, "")` i miękkim nudgem w UI; (b) generowanie zablokowane w UI do czasu ustawienia splitu. Uwaga: opcja (a) nie dostarcza wyodrębnionej puenty — `originalEnding` jest pusty, bo bez splitu oryginalna puenta nie jest zidentyfikowana. | (a) generowanie dostępne, nudge w UI | do podjęcia |
| D-27-3 | Jednostka offsetu granicy przechowywana w bazie i przesyłana w API: Unicode code points (spójne z `AlternateEndingsService.enforceLength`) czy UTF-16 code units (native Java/JS `String.length`). Implikacja: code points wymaga konwersji na froncie przy zaznaczeniu (`selectionStart` jest w UTF-16). | Unicode code points — spójna z istniejącą logiką `codePointCount` | do podjęcia |

## Kryteria akceptacji

- [ ] Żart bez podziału: `POST /api/jokes`, `GET /api/jokes`, `GET /api/jokes/{id}`,
  `PUT /api/jokes/{id}` działają identycznie jak przed taskiem; odpowiedź zawiera
  `punchlineStart: null`; istniejące dane (żarty już w bazie) przechodzą migrację
  bez błędów i są odczytywalne
- [ ] Użytkownik zaznacza końcowy fragment w trybie podziału w JokeDetails; po
  potwierdzeniu `GET /api/jokes/{id}` zwraca `punchlineStart` ≥ 1 i < liczby pozycji
  granicznych w content (zakres wg D-27-3)
- [ ] `PATCH /api/jokes/{id}/split` z offsetem ≤ 0 lub ≥ długości content (wg D-27-3)
  odpowiada 400 bez zmiany stanu bazy
- [ ] `PATCH /api/jokes/{id}/split` lub `DELETE /api/jokes/{id}/split` z przestarzałą
  `version` odpowiadają 409; `punchlineStart` pozostaje bez zmian
- [ ] Gdy split ustawiony i istnieje wybrana alternatywa, JokeDetails wyświetla sekcję
  „Podgląd z wybraną alternatywą" = `intro + selected.content`; `joke.content`
  w API nie jest modyfikowany
- [ ] `[D-27-1]` Jeśli D-27-1 = „PUT czyści split": `PUT /api/jokes/{id}` ustawia
  `punchlineStart = null` atomowo; kolejne `GET` zwraca `punchlineStart: null`;
  JokeDetails pokazuje ostrzeżenie przy zapisywaniu treści gdy podział był ustawiony
- [ ] `DELETE /api/jokes/{id}/split` zwraca `punchlineStart: null` i nową wersję
  żartu; `selectedAlternative` nie jest zmieniana; operacja atomowa
- [ ] Gdy split ustawiony, `GET /api/jokes/{id}/alternate-endings/stream` przekazuje
  do `AlternateEndingsService` faktyczny wstęp i oryginalną puentę (nie pełną treść
  w obu polach); `joke.content` nie jest modyfikowany
- [ ] `[D-27-2]` Jeśli D-27-2 = opcja (a): przycisk „Zaproponuj 3 puenty" dostępny
  gdy split nieustawiony; UI pokazuje miękki komunikat zachęcający do ustawienia
  podziału. Jeśli D-27-2 = opcja (b): przycisk niedostępny gdy split nieustawiony;
  UI informuje o konieczności ustawienia podziału
- [ ] Żaden test nie wywołuje realnego dostawcy AI; brak sekretów w repozytorium

## Testy

**Backend IT (Testcontainers / real PostgreSQL):**

- `setSplitBoundaryAndReturnsUpdatedDetail` — PATCH /split + GET potwierdza
  `punchlineStart`, wersja bumped
- `rejectsSplitOffsetAtZero` — PATCH z `punchlineStart=0` → 400
- `rejectsSplitOffsetAtOrBeyondContentLength` — PATCH z offset ≥ granicy content
  (metodą wg D-27-3) → 400
- `rejectsSplitWithVersionConflict` — PATCH z nieaktualną wersją → 409, stan bez zmian
- `clearsSplitExplicitly` — DELETE /split → `punchlineStart: null`, nowa wersja,
  `selectedAlternative` niezmieniona
- `[D-27-1]` `clearsSplitOnContentEdit` — PUT /api/jokes/{id} → `punchlineStart: null`
  w odpowiedzi i przy kolejnym GET _(tylko jeśli D-27-1 = „PUT czyści")_
- `existingDataNullSafe` — wiersze bez `punchline_start` (NULL) obsługiwane przez
  GET /api/jokes, GET /api/jokes/{id}, PUT /api/jokes/{id} bez błędów
- `sseControllerUsesActualSplitParts` — `AlternateEndingsRequest.intro` i
  `.originalEnding` poprawne gdy split ustawiony (weryfikacja przez mock generatora)
- `[D-27-2]` `sseControllerFallbackWhenNoSplit` — zachowanie kontrolera gdy
  `punchlineStart == null` wg wybranej opcji D-27-2

**Frontend (React Testing Library, bez providera AI):**

- `displaysSetSplitButtonWhenNoSplitDefined`
- `showsSplitSectionsAfterSplitConfirmed`
- `showsPreviewWithSelectedAlternativeWhenSplitSet`
- `[D-27-2]` `showsNudgeOrBlockWhenNoSplit` _(kształt testu zależy od opcji D-27-2)_
- `[D-27-1]` `showsWarningBeforeSavingContentWhenSplitSet` _(tylko jeśli D-27-1 = „PUT czyści")_

## Blokada

Funkcja, którą realizuje ten task (ręczny podział treści żartu w E1), **nie jest jeszcze
w `SCOPE.md`** — reguła §8 SCOPE.md stanowi, że zakres zmienia wyłącznie właściciel.
Implementacja nie może ruszyć przed zatwierdzeniem i wprowadzeniem przez właściciela
zmiany opisanej w `docs/JOKE-SPLIT-SCOPE-PROPOSAL.md`.

Ponadto trzy decyzje projektowe (D-27-1, D-27-2, D-27-3) wymagają rozstrzygnięcia przez
właściciela przed ustaleniem ostatecznych kryteriów akceptacji i testów zależnych
(patrz sekcja „Decyzje do podjęcia przez właściciela").

Warunki do odblokowania:
1. Właściciel zatwierdza `docs/JOKE-SPLIT-SCOPE-PROPOSAL.md` i wprowadza zmianę do `SCOPE.md`.
2. Właściciel rozstrzyga D-27-1, D-27-2, D-27-3.
