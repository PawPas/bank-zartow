-- Soft-dismiss for generation candidates (T-121).
-- dismissed_at = timestamp when user hid the entry; NULL means visible.
-- A dismissed row is never hard-deleted (telemetry/ranker data stays).
alter table generation_candidate add column dismissed_at timestamptz null;
