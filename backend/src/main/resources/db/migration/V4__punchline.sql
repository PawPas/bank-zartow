-- Alternate punchlines for the joke bank (epic E1, task T-018).
-- joke.content is the complete original — punchlines are additions, never overwrites.
-- The partial unique index enforces "exactly one selected per joke when alternatives exist".
-- ON DELETE CASCADE removes punchlines when their joke is deleted (T-014 delete intent).
create table punchline (
    id         bigint generated always as identity primary key,
    joke_id    bigint not null references joke (id) on delete cascade,
    content    text not null,
    selected   boolean not null,
    created_at timestamptz not null,
    version    bigint not null
);

-- Invariant: at most one selected punchline per joke.
-- A partial index on (joke_id) WHERE selected means inserting or updating a second
-- row with selected=true for the same joke_id fails immediately with a unique violation.
create unique index idx_punchline_one_selected_per_joke on punchline (joke_id) where selected;

-- Ordering index: punchlines are always listed oldest-first within a joke.
create index idx_punchline_joke_id_created on punchline (joke_id, created_at asc, id asc);
