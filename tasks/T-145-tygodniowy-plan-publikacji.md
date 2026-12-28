---
id: T-145
epic: "Epik 3: Kolejka i wyniki"
title: "Tygodniowy plan publikacji (C5)"
status: todo
depends_on: [T-141, T-015, T-016, T-017]
manual_review: true
---

## Cel
Autor przypisuje datę publikacji do gotowego szkicu, może zmienić termin lub zdjąć z kolejki.
Ręczne potwierdzenie publikacji zapisuje NIEZMIENNĄ kopię dokładnie tego, co zobaczyli odbiorcy,
i atomowo zmienia status żartu na "opublikowany".

## Wzorzec do reużycia
Mechanizm "snapshot przed zmianą w tej samej transakcji" JUŻ ISTNIEJE w projekcie:
`JokeVersionService.snapshot(joke, reason)`, wołany w `PunchlineService.selectPunchline()`
PRZED nadpisaniem treści, w TEJ SAMEJ metodzie `@Transactional` (T-122/T-123). Ten task ma
zastosować TĘ SAMĄ ZASADĘ (snapshot-w-transakcji przed zmianą stanu), ale z NOWĄ encją
(kształt snapshotu publikacji jest inny niż `JokeVersion` — nie treść żartu, tylko metadane
posta: tekst plansz, podpis, tagi, mechanizm/źródło generacji, format, link). NIE kopiuj
`JokeVersion` wprost ani nie dodawaj do niej kolumn — to osobny byt w module `publication`.

## Zakres
- Rozszerzenie `publication_draft` (T-141) o `scheduled_date` (nullable — brak = "bez daty",
  czyli nieprzypisany do planu tygodnia).
- Endpoint `PUT /api/publications/{id}/schedule` — ustawia/zmienia/usuwa (`null`) datę. Wymaga
  żartu w statusie "gotowy" (walidacja statusu żartu, T-015/016/017) — jeśli żart nie jest
  "gotowy", 409/400 z czytelnym komunikatem.
- Widok/endpoint tygodnia: `GET /api/publications/schedule?from=...&to=...` — lista zaplanowanych
  publikacji w zakresie dat.
- Nowa encja `published_snapshot` (nazwa robocza): `publication_draft_id`, `published_at`,
  `link` (URL do posta na Instagramie, wpisywany ręcznie przez autora), `content_snapshot`
  (JSON lub osobne kolumny: slideText, caption, template w momencie publikacji), `tags_snapshot`
  (lista tagów żartu w momencie publikacji — kopia, nie referencja), `mechanism`/`source`
  (skąd pochodzi treść — z jakiego mechanizmu generacji, jeśli dotyczy; "nieznane" dla starszych
  wpisów bez tej informacji, zgodnie z konwencją projektu "starsze wpisy bez danych o
  pochodzeniu oznaczyć jako nieznane").
- Endpoint `POST /api/publications/{id}/publish` body `{link}` — W JEDNEJ TRANSAKCJI: (1) tworzy
  `published_snapshot` z aktualnej treści szkicu + tagów żartu, (2) zmienia status żartu na
  "opublikowany" (reużyj istniejący mechanizm zmiany statusu z T-015/016/017), (3) oznacza
  `publication_draft` jako opublikowany (nowy status np. `PUBLISHED`, blokujący dalszą edycję
  tekstu szkicu — opublikowana treść jest odtąd niezmienna, edycja w T-141 dotyczyła tylko
  szkicu PRZED publikacją).

## Poza zakresem
- Automatyczna publikacja (link wpisywany ręcznie, zawsze ręczny proces — SCOPE wprost).
- Wyniki/statystyki (T-146/C6).

## Kryteria akceptacji
- [ ] data publikacji może być ustawiona, zmieniona, i usunięta (zdjęcie z kolejki) dla żartu w
      statusie "gotowy"
- [ ] widok tygodnia pokazuje zaplanowane publikacje w zakresie dat
- [ ] potwierdzenie publikacji w JEDNEJ transakcji: snapshot + zmiana statusu żartu — oba albo
      żadne (test: błąd w jednym kroku wycofuje cały zapis)
- [ ] snapshot jest NIEZMIENNY — late-edycja szkicu/żartu PO publikacji nie zmienia zapisanego
      snapshotu (test: zmień żart w Banku po publikacji, potwierdź że snapshot bez zmian)
- [ ] `mechanism`/`source` nieznane dla starych wpisów bez tej informacji (nie `null` ukryte
      jako błąd — jawna wartość "nieznane"/`UNKNOWN`)
- [ ] oznaczenie publikacji faktycznie zmienia status żartu na "opublikowany" (sprawdzone przez
      istniejące API statusów z A5)

## Testy
IT: pełny cykl schedule→publish, transakcyjność (symulowany błąd w jednym kroku cofa całość —
wzorem testu rollbacku z T-127), niezmienność snapshotu po późniejszej edycji żywego żartu,
walidacja statusu "gotowy" przed zaplanowaniem. Vitest+RTL: widok tygodnia, zmiana/usunięcie
terminu.
