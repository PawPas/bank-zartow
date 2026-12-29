-- T-146: extend published_snapshot with Instagram measurement fields.
--
-- measured_at: when the owner manually read the metrics; NULL = not yet measured.
-- reach/shares/saves: all nullable, NO DEFAULT — NULL means "no data", 0 means
-- "measured and the result was actually zero".  These are two distinct states and
-- must never be conflated (see acceptance criterion in T-146).
-- CHECK constraints are a defensive layer in addition to Bean Validation in the API.

alter table published_snapshot
    add column measured_at timestamptz,
    add column reach        integer check (reach is null or reach >= 0),
    add column shares       integer check (shares is null or shares >= 0),
    add column saves        integer check (saves is null or saves >= 0);
