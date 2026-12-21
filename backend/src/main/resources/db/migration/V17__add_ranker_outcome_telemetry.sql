-- Ranker execution outcome telemetry for wide-mode pipeline (T-112).
-- ranker_outcome: one of APPLIED, FALLBACK_ERROR, FALLBACK_EMPTY, SKIPPED (null in classic mode).
-- ranker_pool_count: number of candidates sent to the ranker (allScored.size() when skipped, 0 in classic mode).
alter table generation_telemetry
    add column ranker_outcome text,
    add column ranker_pool_count int not null default 0;
