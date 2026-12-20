-- generation_result: one row per ending proposal occurrence in a generation run.
-- candidate_id is a logical reference to joke_candidate.id — no physical FK
-- so that retention-deleted candidates do not block this table.
CREATE TABLE generation_result (
    id                  UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    generation_id       TEXT          NOT NULL,
    position            INT           NOT NULL,
    candidate_id        BIGINT        NOT NULL,
    owner_user_id       TEXT          NOT NULL,
    pipeline_mode       TEXT          NOT NULL,
    critic_model        TEXT,
    critic_prompt_version TEXT,
    ai_composite_score  DOUBLE PRECISION,
    CONSTRAINT uq_generation_result_gen_pos UNIQUE (generation_id, position)
);

-- joke_candidate_rating: one row per (candidate, owner) pair.
-- first_result_id / first_user_score are immutable after first insert.
-- result_id / user_score track the latest correction.
-- Both result references are logical (no FK) so that generation_result can be
-- purged independently in the future without cascading to ratings.
CREATE TABLE joke_candidate_rating (
    id               UUID      PRIMARY KEY DEFAULT gen_random_uuid(),
    candidate_id     BIGINT    NOT NULL,
    owner_user_id    TEXT      NOT NULL,
    first_result_id  UUID      NOT NULL,
    first_user_score SMALLINT  NOT NULL CHECK (first_user_score BETWEEN 1 AND 5),
    result_id        UUID      NOT NULL,
    user_score       SMALLINT  NOT NULL CHECK (user_score BETWEEN 1 AND 5),
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_joke_candidate_rating UNIQUE (candidate_id, owner_user_id)
);
