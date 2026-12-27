-- Snapshot of joke content before a punchline selection (epic E1, task T-123).
-- A snapshot is created for each selection that actually changes the content or
-- split boundary; re-selecting the same punchline without change creates none.
-- ON DELETE CASCADE removes snapshots when their joke is deleted.
create table joke_version (
    id              bigint generated always as identity primary key,
    joke_id         bigint not null references joke (id) on delete cascade,
    content         text not null,
    punchline_start integer null,
    reason          text not null,
    created_at      timestamptz not null
);

create index idx_joke_version_joke_id_created on joke_version (joke_id, created_at desc, id desc);
