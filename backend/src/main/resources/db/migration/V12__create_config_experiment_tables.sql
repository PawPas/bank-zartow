-- T-061: tables for blind configuration comparison experiment

CREATE TABLE config_experiment_trial (
    id              BIGSERIAL PRIMARY KEY,
    trial_id        UUID        NOT NULL,
    owner_user_id   TEXT        NOT NULL,
    intro_hash      TEXT        NOT NULL,
    original_punchline_hash TEXT NOT NULL,
    config_label    TEXT        NOT NULL,
    status          TEXT        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL
);

CREATE UNIQUE INDEX idx_cet_trial_id
    ON config_experiment_trial (trial_id);

CREATE INDEX idx_cet_owner_hash
    ON config_experiment_trial (owner_user_id, intro_hash, original_punchline_hash, config_label);


CREATE TABLE config_experiment_occurrence (
    id             BIGSERIAL PRIMARY KEY,
    trial_id       UUID        NOT NULL,
    generation_id  TEXT        NOT NULL,
    position       INT         NOT NULL,
    candidate_id   BIGINT      NOT NULL,
    config_label   TEXT        NOT NULL,
    owner_user_id  TEXT        NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_ceo_trial_position
    ON config_experiment_occurrence (trial_id, position);

CREATE INDEX idx_ceo_owner
    ON config_experiment_occurrence (owner_user_id);


CREATE TABLE config_experiment_result (
    id                     BIGSERIAL PRIMARY KEY,
    trial_a_id             UUID        NOT NULL,
    trial_b_id             UUID        NOT NULL,
    owner_user_id          TEXT        NOT NULL,
    status                 TEXT        NOT NULL,
    duel_id                UUID,
    config_a_in_duel_slot_a BOOLEAN,
    winner_label           TEXT,
    created_at             TIMESTAMPTZ NOT NULL
);

CREATE UNIQUE INDEX idx_cer_trial_pair
    ON config_experiment_result (trial_a_id, trial_b_id);

CREATE INDEX idx_cer_owner
    ON config_experiment_result (owner_user_id);

CREATE INDEX idx_cer_duel_id
    ON config_experiment_result (duel_id)
    WHERE duel_id IS NOT NULL;
