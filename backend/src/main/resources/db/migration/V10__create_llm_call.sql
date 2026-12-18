-- One row per individual LLM call. No prompt/response content is stored.
create table llm_call (
    id             bigserial primary key,
    generation_id  varchar,
    role           varchar not null,
    provider       varchar not null,
    model          varchar not null,
    prompt_version varchar,
    input_tokens   integer,
    output_tokens  integer,
    duration_ms    bigint not null,
    stop_reason    varchar,
    error_type     varchar,
    owner_user_id  varchar,
    created_at     timestamptz not null
);

create index idx_llm_call_generation_id on llm_call (generation_id);
