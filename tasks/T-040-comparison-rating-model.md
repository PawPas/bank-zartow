---
id: T-040
epic: E-AR
title: Model historii joke_comparison i projekcji user_joke_rating
status: todo
depends_on: [T-037]
manual_review: true
---

## Cel
Trwały, niezmienny zapis każdego zakończonego pojedynku Areny oraz projekcja aktualnego
rankingu Elo per właściciel i zakres rankingu.

## Decyzja właściciela
- D-AR-4: brak cofania/korekty głosu w MVP — `joke_comparison` jest zapisem "append-only",
  bez operacji update/delete w zakresie tego taska.

## Zakres
- Migracja `V7__create_joke_comparison_and_rating.sql`:
  - `joke_comparison`: `id, duel_id (uuid, unique, not null), owner_user_id, candidate_a_id,
    candidate_b_id, arena_mode (text: ARENA_JOKES|ARENA_PUNCHLINES), ranking_scope (text),
    language, setup_group_id (nullable), result (text: A_WINS|B_WINS|EQUALLY_FUNNY|
    BOTH_UNFUNNY|SKIPPED), optional_reason (nullable), created_at, sequence (bigserial lub
    monotoniczny licznik per owner), rating_algorithm_version (text)`.
  - `user_joke_rating`: unikalny `(owner_user_id, ranking_scope, candidate_id)`,
    `elo (numeric), wins, losses, draws, comparison_count, negative_count, updated_at,
    algorithm_version`.
- Indeksy: unikalny `duel_id`; unikalny `(owner_user_id, ranking_scope, candidate_id)`;
  `(owner_user_id, ranking_scope, sequence)`; `(owner_user_id, ranking_scope, elo)`.
- Encje JPA + repozytoria.

## Poza zakresem
- Logika Elo (T-041, czysta funkcja bez Springa).
- Zapis głosu i aktualizacja atomowa (T-042).

## Kryteria akceptacji
- [ ] migracja `V7` przechodzi czysto
- [ ] unikalność `duel_id` i `(owner_user_id, ranking_scope, candidate_id)` wymuszona przez DB,
      nie tylko przez kod aplikacji
- [ ] brak jakiejkolwiek ścieżki UPDATE/DELETE na `joke_comparison` w tym tasku (append-only)

## Testy
- Testcontainers: wstawienie duela, konflikt unikalności `duel_id`, konflikt unikalności
  ratingu.
