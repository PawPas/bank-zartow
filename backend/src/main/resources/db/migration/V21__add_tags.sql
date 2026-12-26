-- Tags for jokes (epic E1, task T-016).
-- A tag is a global label normalised to lowercase with collapsed whitespace.
-- The unique index on name enforces global uniqueness of normalised names.
-- joke_tag is the many-to-many join: one joke may have many tags, one tag many jokes.
-- ON DELETE CASCADE removes joke_tag rows when their joke is deleted.
create table tag (
    id   bigint generated always as identity primary key,
    name text not null
);

create unique index idx_tag_name on tag (name);

create table joke_tag (
    id      bigint generated always as identity primary key,
    joke_id bigint not null references joke (id) on delete cascade,
    tag_id  bigint not null references tag (id)
);

create unique index idx_joke_tag_pair on joke_tag (joke_id, tag_id);
