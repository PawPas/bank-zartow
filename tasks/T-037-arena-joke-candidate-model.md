---
id: T-037
epic: E-AR
title: Model joke_candidate (migracja + encja + repozytorium)
status: todo
depends_on: []
manual_review: true
---

## Cel
Wprowadzić trwały, niezmienny snapshot ocenianej wersji żartu (wstęp + puenta), oddzielony
od edytowalnego Banku (`joke`/`punchline`). To fundament Areny humoru (brief v1.1, E1).

## Decyzje właściciela obowiązujące ten i kolejne taski Areny
- D-AR-1: `owner_user_id` = `Principal.getName()` (skonfigurowany e-mail magic-link), nie nowa
  kolumna tożsamości wieloużytkownikowej — pojedyncza stała wartość w praktyce.
- D-AR-2: MVP Areny = tylko `ARENA_JOKES` (pełne żarty). `ARENA_PUNCHLINES` poza zakresem
  Etapu 1, ale model `joke_candidate` ma pozostać na nią gotowy (pole `setup_group_id`).
- D-AR-3: `language` = stała `"pl"` (kolumna istnieje, ale wartość nie jest jeszcze wybierana
  przez użytkownika).
- D-AR-7: nowa przestrzeń epiku `E-AR`, żeby nie kolidować z E0-E3/E-RX/E-ML z `SCOPE.md`.

## Zakres
- Migracja `V6__create_joke_candidate.sql`: tabela `joke_candidate`:
  `id (uuid/bigserial), owner_user_id (text, not null), source_joke_id (nullable FK do joke),
  setup_group_id (text, not null), setup (text, not null), punchline (text, not null),
  language (text, not null default 'pl'), origin (text: AI_GENERATED|USER_CREATED|IMPORTED),
  visibility (text, default 'PRIVATE'), status (text: GENERATED|PROMOTED|ARCHIVED),
  generation_id (nullable), model (nullable text), prompt_version (nullable text),
  content_hash (nullable text), created_at (timestamptz, not null)`.
- Indeksy: `(owner_user_id, visibility, language)`, `(setup_group_id, language)`,
  unikalny `(owner_user_id, content_hash)` WHERE `content_hash IS NOT NULL` (polityka
  duplikatów w ramach właściciela, bez wycieku między kontami — i tak jest jeden właściciel).
- Encja JPA `JokeCandidate` + `JokeCandidateRepository` (Spring Data).
- `content_hash`: normalizacja (trim + lowercase + usunięcie wielokrotnych spacji) z
  `setup + "\u0000" + punchline`, liczony w serwisie zapisu (nie w tej migracji — tylko
  kolumna).

## Poza zakresem
- Zapisywanie kandydatów przy generowaniu (T-038).
- Powiązanie z zapisem do Banku (T-039).
- UI.

## Kryteria akceptacji
- [ ] migracja `V6` przechodzi na czystej bazie i na bazie z danymi z V1-V5
- [ ] encja + repozytorium kompilują się, podstawowy test zapisu/odczytu (Testcontainers Postgres)
- [ ] unikalny indeks na `(owner_user_id, content_hash)` weryfikowany testem (duplikat rzuca
      `DataIntegrityViolationException`)
- [ ] zero zmian w istniejących tabelach `joke`/`punchline`/`login_token`

## Testy
- Testcontainers: zapis kandydata AI_GENERATED i USER_CREATED, odczyt po `owner_user_id`,
  konflikt unikalności `content_hash`.
