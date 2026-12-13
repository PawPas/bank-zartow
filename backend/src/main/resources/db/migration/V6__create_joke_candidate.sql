-- Immutable snapshot of a joke version submitted to Arena for evaluation (epic E-AR, task T-037).
-- source_joke_id is stored without an FK constraint: the arena module must be independent of
-- the joke bank so that deleting a bank joke does not cascade to or block candidate rows.
create table joke_candidate (
    id               bigint generated always as identity primary key,
    owner_user_id    text        not null,
    source_joke_id   bigint,
    setup_group_id   text        not null,
    setup            text        not null,
    punchline        text        not null,
    language         text        not null default 'pl',
    origin           text        not null,
    visibility       text        not null default 'PRIVATE',
    status           text        not null,
    generation_id    text,
    model            text,
    prompt_version   text,
    content_hash     text,
    created_at       timestamptz not null
);

-- Fast lookup by owner + filter columns (most common arena query shape).
create index idx_joke_candidate_owner_vis_lang
    on joke_candidate (owner_user_id, visibility, language);

-- Setup-group lookup, reserved for future ARENA_PUNCHLINES mode (D-AR-2).
create index idx_joke_candidate_setup_group_lang
    on joke_candidate (setup_group_id, language);

-- Deduplication within an owner's collection. Partial (WHERE content_hash IS NOT NULL) so rows
-- without a hash are exempt. Scoped per owner to prevent cross-account visibility of content.
create unique index idx_joke_candidate_owner_content_hash
    on joke_candidate (owner_user_id, content_hash)
    where content_hash is not null;
