CREATE TABLE arena_duel (
    duel_id      UUID         NOT NULL,
    owner_user_id VARCHAR(255) NOT NULL,
    mode         VARCHAR(50)  NOT NULL,
    candidate_a_id BIGINT     NOT NULL,
    candidate_b_id BIGINT     NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_arena_duel PRIMARY KEY (duel_id)
);
