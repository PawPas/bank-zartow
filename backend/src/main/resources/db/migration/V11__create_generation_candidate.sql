create table generation_candidate (
    id               bigserial primary key,
    generation_id    varchar       not null,
    punchline        varchar       not null,
    technique        varchar       not null,
    provider         varchar       not null,
    model            varchar       not null,
    prompt_version   varchar       not null,
    rejection_stage  varchar,
    rejection_reason varchar,
    created_at       timestamptz   not null
);

create index idx_generation_candidate_generation_id on generation_candidate (generation_id);
create index idx_generation_candidate_created_at    on generation_candidate (created_at);
