---
status: done
---

# T-052: Scheduler retencji Areny + domknięcie wycieku prywatnych danych z T-049

## Kontekst
PR #69, powstały poza planowaniem epiku E-AR (worktree spoza mojej sesji), rozszerza T-049
o: (1) scheduler `RetentionJob` uruchamiający `RetentionService.applyRetention()` co godzinę
o :10 UTC, (2) naprawę wycieku prywatnej treści — T-049 anonimizowało `setup`/`punchline`,
ale zostawiało czysty tekst w `content_hash`/`setup_group_id` (te pola to znormalizowany
tekst, nie hash kryptograficzny — `CandidateWriteService.computeContentHash/computeSetupGroupId`),
(3) blokady pesymistyczne serializujące głosowanie/zapis do Banku z przebiegiem retencji.

## Decyzja właściciela
- Scheduler jest **włączony domyślnie** (co godzinę o :10 UTC), z możliwością wyłączenia przez
  zmienną środowiskową `APP_ARENA_RETENTION_CRON=-` na Railway (mechanizm już istniał w PR,
  udokumentowany w `.env.example`) — zatwierdzone przez właściciela 2026-12-16 ("Włącz ale daj
  możliwość wyłączenia").
- Naprawa wycieku `content_hash`/`setup_group_id` (realny problem prywatności pozostawiony
  przez T-049) zaakceptowana bez zastrzeżeń.
- Blokady pesymistyczne (zapobiegają wyścigowi między głosem/zapisem do Banku a sprzątaniem
  retencji) zaakceptowane jako konieczna twardość współbieżności.

## Zakres zweryfikowany przez niezależne review (Opus, read-only)
- Kolejność blokad spójna (`ORDER BY c.id`), brak ryzyka deadlocku.
- `setup_group_id` NOT NULL zachowane (placeholder `'[archived]'`); `content_hash` nullable
  z częściowym unique indexem — regenerowany identyczny żart dostaje nowe ID, nie koliduje
  z nagrobkiem.
- `comparison.setup_group_id` nieużywane nigdzie indziej w kodzie — redakcja bez wpływu na
  ranking/replay.
- `user_joke_rating` nienaruszony, replay bit-identyczny po zmianach.

## Kryteria akceptacji
- [x] scheduler skonfigurowany, wyłączalny przez env var
- [x] wyciek `content_hash`/`setup_group_id` domknięty, wiersze historyczne naprawione w tym
      samym przebiegu
- [x] `make test` zielony
- [x] CI zielone na finalnym HEAD przed merge
