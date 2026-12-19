-- Mechanism-diversity telemetry for wide-mode pipeline (T-092).
-- relaxed_limit_count: candidates added in the relaxed-limit pass (0 when limit not needed).
-- returned_mechanisms: comma-separated mechanism tags of the final returned punchlines.
alter table generation_telemetry
    add column relaxed_limit_count int not null default 0,
    add column returned_mechanisms text;
