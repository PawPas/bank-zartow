-- Publication draft: an independent, editable copy of a joke's slide text, caption
-- and layout template, created from the joke's current content (T-141, Epik 2/C1).
-- joke_id and source_joke_version_id are stored without FK constraints: the schedule
-- module must remain independent of joke-bank deletions so that drafts survive a source
-- joke removal without cascades (same pattern as source_joke_id in joke_candidate,
-- see V6__create_joke_candidate.sql and PublicationDraft.java for the orphan-gap note).
create table publication_draft (
    id                     bigint generated always as identity primary key,
    joke_id                bigint      not null,
    source_joke_version_id bigint,
    slide_text             text        not null,
    caption                text,
    template               varchar     not null check (template in ('SINGLE_SLIDE', 'CAROUSEL')),
    selected_punchline_id  bigint,
    status                 varchar     not null check (status in ('DRAFT')),
    created_at             timestamptz not null,
    updated_at             timestamptz not null
);

create index idx_publication_draft_joke_id
    on publication_draft (joke_id);
