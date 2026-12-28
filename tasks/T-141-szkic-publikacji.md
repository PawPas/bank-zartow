---
id: T-141
epic: "Epik 2: Przygotowanie posta"
title: "Szkic publikacji (C1)"
status: done
depends_on: [T-015, T-016, T-017, T-123, T-124, T-125]
manual_review: true
---

## Cel
Autor wybiera wersję żartu i tworzy z niej szkic publikacji na Instagram — niezależną, edytowalną
kopię tekstu plansz, podpisu i szablonu, bez ryzyka wpływu na treść żartu w Banku.

## Kontekst
Realizacja Epiku 2 ("Przygotowanie posta") ze SCOPE.md, krok C1 roboczego planu właściciela.
Zależy od A5 (statusy/tagi żartu, T-015/016/017) i B1 (historia wersji, T-123/124/125) — oba
`done`.

## Decyzja architektoniczna
Nowy moduł backendowy `pl.bankzartow.schedule` — ta nazwa jest JUŻ wymieniona w CONVENTIONS.md
("Pakiet główny pl.bankzartow, podział według funkcji: joke, post, schedule, auth, common") jako
zarezerwowana, choć jeszcze nieistniejąca w kodzie; to właśnie jest jej przeznaczenie. NIE `post`
— ten pakiet to już w całości moduł generacji AI/Writer/Critic/Doctor, użycie go dla "postów na
Instagram" byłoby mylące. NIE `publication` (wcześniejsza robocza nazwa w tym tasku) — trzymamy
się nazwy już przyjętej w konwencjach projektu.

## Zakres
- Nowa tabela `publication_draft`: FK (bez wymuszania integralności, wzorem `source_joke_id` w
  Arenie) do `joke.id` oraz do konkretnej `joke_version.id`, z której powstał (żeby wiedzieć,
  jaka wersja była źródłem) — ale WŁASNA kopia tekstu (nie referencja do żywej treści żartu).
  Kolumny: `joke_id`, `source_joke_version_id` (nullable — stare szkice/brak historii),
  `slide_text` (tekst plansz, może być wielowierszowy z ręcznym łamaniem — p. T-142),
  `caption` (podpis pod postem), `template` (enum: `SINGLE_SLIDE` | `CAROUSEL` — DWA WBUDOWANE
  układy ze SCOPE, NIE konfigurowalny system szablonów), `selected_punchline_id` (nullable, FK
  do `punchline`), `status` (enum roboczy: `DRAFT`), `created_at`, `updated_at`.
- Endpoint `POST /api/jokes/{jokeId}/publications` — tworzy szkic z AKTUALNEJ treści żartu
  (intro+wybrana puenta) w momencie utworzenia. Kopiuje tekst, NIE przechowuje live-referencji.
- Endpoint `PATCH /api/publications/{id}` — edycja `slideText`/`caption`/`template` NA SZKICU.
  Edycja NIGDY nie zapisuje się z powrotem do `joke`/`punchline` (jednokierunkowa kopia).
- Endpoint `GET /api/jokes/{jokeId}/publications` — lista szkiców/publikacji tego żartu (jeden
  żart może mieć wiele, np. różne warianty karuzeli na różne daty).
- `DELETE /api/publications/{id}` — tylko dla szkiców (status `DRAFT`), NIE dla już
  opublikowanych (to ograniczenie przyjdzie dopiero z T-145/C5 — tu wystarczy blokada przez
  status, jeśli status inny niż DRAFT nie istnieje jeszcze, pomiń blokadę i zostaw TODO w
  kodzie z odniesieniem do T-145).

## Poza zakresem
- Generator obrazu/renderowanie PNG (T-142/C2).
- Eksport i udostępnianie (T-143/C3).
- Harmonogram/kolejka publikacji, zmiana statusu na "opublikowany" (T-145/C5).
- Narzędzia AI "Skróć"/"3 puenty" (T-144/C4).

## Kryteria akceptacji
- [ ] utworzenie szkicu kopiuje tekst (intro+puenta) z BIEŻĄCEJ wersji żartu w momencie
      utworzenia; późniejsza zmiana żartu w Banku NIE zmienia już utworzonego szkicu
- [ ] edycja tekstu na planszy (slideText/caption) nie modyfikuje `joke`/`punchline`/
      `joke_version` — sprawdzone wprost testem (zmiana szkicu, odczyt żartu bez zmian)
- [ ] jeden żart może mieć wiele szkiców/publikacji jednocześnie
- [ ] `template` to jedna z dwóch stałych wartości (SINGLE_SLIDE/CAROUSEL), brak mechanizmu
      dodawania nowych szablonów w tym tasku
- [ ] usunięcie żartu źródłowego (T-127) NIE powinno kasować szkiców automatycznie w tym
      tasku — SPRAWDŹ czy T-127 event `JokeDeletedEvent` obejmuje nowy moduł `publication`; jeśli
      nie, OPISZ to jako znaną lukę w PR (joke_id w `publication_draft` wskazywałby na
      nieistniejący żart) i NIE PRÓBUJ naprawiać T-127 w tym tasku — zostaw jawny komentarz/TODO
      i zgłoś właścicielowi jako osobną decyzję (podobną do D-W-3), NIE podejmuj decyzji
      samodzielnie o kasowaniu/zachowaniu osieroconych szkiców
- [ ] zero regresji w `joke`/`arena`/`post` (moduły niezmienione poza nowym `publication`)

## Testy
IT: utworzenie szkicu z żywej treści, edycja szkicu nie wpływa na żart, wiele szkiców per żart,
walidacja template (enum), 404 dla nieistniejącego żartu/szkicu.
