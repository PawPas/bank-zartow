-- Epic E-AR, task T-040.
-- Immutable duel history (joke_comparison) and mutable Elo projection (user_joke_rating).
--
-- candidate_a_id / candidate_b_id reference joke_candidate without FK constraints.
-- Rationale: same module-independence rule as source_joke_id in V6 — arena rows must survive
-- joke_candidate deletion without cascades (D-AR-4).
--
-- joke_comparison is append-only by design (D-AR-4): no UPDATE/DELETE paths are introduced
-- in this migration or in task T-040.

create table joke_comparison (
    id                       bigint generated always as identity primary key,
    duel_id                  uuid        not null,
    owner_user_id            text        not null,
    candidate_a_id           bigint      not null,
    candidate_b_id           bigint      not null,
    arena_mode               text        not null,  -- ARENA_JOKES | ARENA_PUNCHLINES
    ranking_scope            text        not null,
    language                 text        not null,
    setup_group_id           text,
    result                   text        not null,  -- A_WINS | B_WINS | EQUALLY_FUNNY | BOTH_UNFUNNY | SKIPPED
    optional_reason          text,
    created_at               timestamptz not null,
    sequence                 bigserial   not null,
    rating_algorithm_version text        not null
);

-- Primary uniqueness guard: each duel is recorded exactly once.
create unique index idx_joke_comparison_duel_id
    on joke_comparison (duel_id);

-- Time-ordered traversal within an owner's ranking scope.
create index idx_joke_comparison_owner_scope_seq
    on joke_comparison (owner_user_id, ranking_scope, sequence);

-- user_joke_rating stores the current Elo snapshot per (owner, scope, candidate).
-- candidate_id references joke_candidate without an FK constraint (same rationale as above).
create table user_joke_rating (
    id               bigint generated always as identity primary key,
    owner_user_id    text        not null,
    ranking_scope    text        not null,
    candidate_id     bigint      not null,
    elo              numeric     not null,
    wins             int         not null default 0,
    losses           int         not null default 0,
    draws            int         not null default 0,
    comparison_count int         not null default 0,
    negative_count   int         not null default 0,
    updated_at       timestamptz not null,
    algorithm_version text
);

-- One rating row per candidate within a scope, keyed by owner.
create unique index idx_user_joke_rating_owner_scope_candidate
    on user_joke_rating (owner_user_id, ranking_scope, candidate_id);

-- Leaderboard queries ordered by Elo within a scope.
create index idx_user_joke_rating_owner_scope_elo
    on user_joke_rating (owner_user_id, ranking_scope, elo);
