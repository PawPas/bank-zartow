---
id: T-122
epic: E1
title: Wybór puenty nadpisuje główną treść żartu
status: todo
depends_on: [T-018, T-121]
manual_review: true
---

## Cel
Dziś wybór alternatywnej puenty (`POST /{id}/punchlines/{pid}/select`, T-018) tylko ustawia flagę
`selected=true` na wierszu `Punchline` — treść żartu (`Joke.content`) NIE jest zmieniana, a
„widoczny wariant” to wyłącznie efekt podglądu na froncie (`joinIntroAndPunchline` w split
preview). Użytkownik chce: wybór puenty (z listy „Puenty alternatywne” ALBO promowanie propozycji
z sekcji „Propozycje AI”, T-121) ma NAPRAWDĘ nadpisać główną treść żartu — `Joke.content` staje
się `intro + wybrana puenta`. Puenta ma być JEDNA (ta w `content`), nie „główna + wybrana
osobno”. Lista „Puenty alternatywne” ZOSTAJE (użytkownik może później wybrać inną z listy —
potwierdzone przez użytkownika: „Lista zostaje, można później zmienić zdanie”).

## Zakres
- **Wybór z „Puenty alternatywne”**: rozszerz `PunchlineService.selectPunchline` — po ustawieniu
  `target.selected=true`, ZAPISZ TAKŻE nową treść żartu: `intro = introFromDetail(aktualny
  content/punchlineStart)` (logika analogiczna do frontendowej `introFromDetail` w
  `useJokeEditor.ts` — jeśli `punchlineStart == null`, cały `content` jest „intro”, bo nie ma
  jeszcze podziału), `newContent = joinIntroAndPunchline(intro, target.content)` (logika
  analogiczna do `joinIntroAndPunchline` w `JokeDetails.tsx` — dopisanie spacji jeśli potrzebna),
  `newPunchlineStart = długość intro w code pointach` (żeby `punchlineStart` nadal poprawnie
  wskazywał granicę intro/puenta w `JokeDetail` zwracanym do frontu — SPRAWDZ dokładnie jednostki
  używane dziś w `Joke.setEditorContent`/`punchlineStart`, code points vs UTF-16, zachowaj
  SPÓJNOŚĆ z istniejącą konwencją, błąd w jednostkach zepsułby już działający split editor).
  Użyj istniejącej `joke.setEditorContent(newContent, newPunchlineStart, now)` zamiast samego
  `joke.touch(now)`. Wersja żartu bumpnięta JEDEN RAZ (tak jak dziś — `setEditorContent` i tak
  zmienia encję, @Version zadba o bump przy flushu).
- **Promowanie propozycji z „Propozycje AI” (T-121) jako głównej puenty**: dodaj nową akcję przy
  każdej propozycji w tej sekcji — „Ustaw jako główną puentę” (dokładne brzmienie do ustalenia
  przy implementacji, krótkie, po polsku). Kliknięcie: (1) dodaje tę treść jako nowy `Punchline`
  (istniejący pojedynczy `addPunchline`, T-018 — JEŚLI już istnieje identyczny wiersz `Punchline`
  o tej samej znormalizowanej treści dla tego żartu, NIE twórz duplikatu, użyj istniejącego —
  SPRAWDŹ czy taka deduplikacja już gdzieś istnieje w `PunchlineService`, jeśli nie, pomiń ten
  przypadek brzegowy jako rzadki i opisz w PR), (2) OD RAZU go wybiera (`selectPunchline`,
  zachowanie z punktu wyżej, czyli nadpisuje `Joke.content`). Z perspektywy frontu to może być
  DWA kolejne wywołania HTTP (dodaj, potem wybierz, z wersją zwróconą przez pierwsze wywołanie
  użytą w drugim) — nie wymagamy nowego atomowego endpointu backendowego, chyba że implementator
  uzna to za prostsze; opisz wybór w PR.
- **Konflikt wersji**: zachowanie bez zmian — `409` przy nieaktualnej wersji żartu, zero zapisu.
- Lista „Puenty alternatywne” NIE jest czyszczona/modyfikowana poza zwykłym ustawieniem
  `selected` (zgodnie z odpowiedzią użytkownika: lista zostaje, można wybrać inną później —
  wybór kolejnej z listy znowu nadpisuje `content` tą kolejną).

## Poza zakresem
- Zmiana modelu danych `Punchline`/`Joke` (żadnej nowej migracji — to tylko zmiana LOGIKI
  zapisu przy istniejących polach `content`/`punchlineStart`).
- Usuwanie/czyszczenie listy alternatyw po wyborze.
- Zmiana zachowania ręcznego edytora (T-115/T-116/T-117) — zapis przez formularz Wstęp/Zakończenie
  zostaje bez zmian, to inny, niezależny sposób zmiany treści.

## Kryteria akceptacji
- [ ] wybór puenty z listy „Puenty alternatywne” nadpisuje `Joke.content` — po wyborze,
      edytor (Wstęp/Zakończenie) pokazuje NOWĄ treść z wybraną puentą jako zakończenie, nie starą
- [ ] `punchlineStart` po wyborze poprawnie wskazuje granicę intro/puenta w NOWEJ treści (edytor
      rozdziela Wstęp/Zakończenie poprawnie, bez przesunięcia o złą liczbę znaków — szczególnie
      ważne przy treści z polskimi znakami diakrytycznymi/emoji, code points vs UTF-16)
- [ ] lista „Puenty alternatywne” zostaje nietknięta po wyborze (można wybrać inną pozycję z
      listy później, co znowu nadpisze `content`)
- [ ] promowanie propozycji z sekcji „Propozycje AI” jako głównej puenty daje TEN SAM efekt —
      `Joke.content` zawiera tę propozycję jako zakończenie
- [ ] nieaktualna wersja żartu przy wyborze/promowaniu → `409`, `Joke.content` BEZ ZMIAN
- [ ] zero regresji dla ręcznego zapisu edytora (T-115/T-116/T-117) i dodawania/usuwania puent
      alternatywnych (T-018)

## Testy
- IT (`*IT`): wybór puenty z listy ustawia `Joke.content` na `intro + treść wybranej puenty`
  (sprawdź dokładnie dla żartu z istniejącym podziałem `punchlineStart != null` ORAZ dla żartu
  BEZ podziału `punchlineStart == null`, oba przypadki); `punchlineStart` po wyborze wskazuje
  poprawną granicę (test z treścią zawierającą wielobajtowe/wielokodowe znaki — emoji albo polskie
  znaki — żeby złapać błąd jednostek code points/UTF-16); wybór KOLEJNEJ puenty z listy nadpisuje
  `content` ponownie, poprzednia wybrana wraca do `selected=false`, lista nadal ma wszystkie
  pozycje; nieaktualna wersja → `409`, `content` bez zmian.
- frontend (Vitest + RTL): kliknięcie „Ustaw jako wybraną” przy puentcie alternatywnej wywołuje
  select i odświeża edytor nową treścią; kliknięcie „Ustaw jako główną puentę” przy propozycji
  AI wywołuje dodanie + wybór i odświeża edytor; błąd 409 pokazuje istniejący komunikat
  konfliktu, nie czyści stanu propozycji/listy.
