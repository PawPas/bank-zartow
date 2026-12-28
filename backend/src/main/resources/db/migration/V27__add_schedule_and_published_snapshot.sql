-- T-145: scheduling support and immutable publish snapshot for publication_draft.
--
-- 1. Add optional scheduling date to publication_draft.
-- 2. Widen the status check constraint to also allow PUBLISHED.
--    V26 defines the constraint inline without a name; PostgreSQL auto-names it
--    publication_draft_status_check (convention: {table}_{column}_check).
-- 3. Create published_snapshot — an immutable record of exactly what was published.

alter table publication_draft
    add column scheduled_date date;

alter table publication_draft
    drop constraint publication_draft_status_check;

alter table publication_draft
    add constraint publication_draft_status_check
        check (status in ('DRAFT', 'PUBLISHED'));

-- Immutable record of exactly what was sent to Instagram (T-145, Epik 3/C5).
-- publication_draft_id is a loose back-reference without an FK constraint, following
-- the same pattern as joke_id in publication_draft (see V26 for the rationale).
-- tags_snapshot stores comma-separated normalized tag names, alphabetically ordered,
-- copied from joke_tag at the moment of publication — e.g. "humor,polityka".
-- Empty string means the joke had no tags at publish time; NULL means unknown.
-- mechanism is always 'UNKNOWN' in this release. A future task will introduce
-- per-joke origin tracking; until then all entries are UNKNOWN per domain convention
-- ("starsze wpisy bez danych o pochodzeniu oznaczyć jako nieznane").
create table published_snapshot (
    id                     bigint generated always as identity primary key,
    publication_draft_id   bigint      not null,
    published_at           timestamptz not null,
    link                   text        not null,
    slide_text_snapshot    text        not null,
    caption_snapshot       text,
    template_snapshot      varchar     not null,
    tags_snapshot          text,
    mechanism              varchar     not null default 'UNKNOWN',
    created_at             timestamptz not null
);
