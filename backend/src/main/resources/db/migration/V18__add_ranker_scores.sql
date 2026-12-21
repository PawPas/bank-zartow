-- Ranker score and position columns for T-113.
-- ranker_score: 0-100 score assigned by the ranker (null when outside ranker pool).
-- ranker_position: 1-based position on the ranker ranking list (null when not on the list).
alter table generation_candidate
    add column ranker_score    integer,
    add column ranker_position integer;

alter table generation_result
    add column ranker_score    integer,
    add column ranker_position integer;
