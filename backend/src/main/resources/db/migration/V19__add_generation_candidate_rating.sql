CREATE TABLE generation_candidate_rating (
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    candidate_id     BIGINT      NOT NULL,
    owner_user_id    TEXT        NOT NULL,
    user_score       SMALLINT    NOT NULL CHECK (user_score BETWEEN 1 AND 5),
    created_at       TIMESTAMPTZ NOT NULL,
    updated_at       TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_generation_candidate_rating UNIQUE (candidate_id, owner_user_id)
);
