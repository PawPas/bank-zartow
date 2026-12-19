CREATE TABLE generation_job (
    generation_id      VARCHAR(36)              NOT NULL,
    joke_id            BIGINT                   NOT NULL,
    owner_user_id      VARCHAR(255)             NOT NULL,
    input_version_hash TEXT                     NOT NULL,
    status             VARCHAR(20)              NOT NULL,
    stage              VARCHAR(255),
    error_type         VARCHAR(100),
    started_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    finished_at        TIMESTAMP WITH TIME ZONE,
    CONSTRAINT pk_generation_job PRIMARY KEY (generation_id)
);

-- Prevents duplicate RUNNING jobs for the same joke + owner + input version.
CREATE UNIQUE INDEX uq_generation_job_active
    ON generation_job (joke_id, owner_user_id, input_version_hash)
    WHERE status = 'RUNNING';
