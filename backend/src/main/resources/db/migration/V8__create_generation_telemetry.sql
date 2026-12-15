-- One row per generation run (one call to /alternate-endings/stream).
-- Records pipeline metadata only: no joke content is stored here.
create table generation_telemetry (
    id               bigint generated always as identity primary key,
    generation_id    text        not null,
    writer_model     text,
    analyzer_enabled boolean     not null,
    critic_enabled   boolean     not null,
    doctor_enabled   boolean     not null,
    candidate_count  int         not null,
    duration_ms      bigint      not null,
    error_type       text,
    owner_user_id    text        not null,
    created_at       timestamptz not null
);

create unique index idx_generation_telemetry_generation_id
    on generation_telemetry (generation_id);
