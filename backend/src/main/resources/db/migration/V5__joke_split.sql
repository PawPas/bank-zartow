-- Opcjonalny podział żartu na wstęp i oryginalną puentę (task T-027).
-- [D-27-3] Jednostka: Unicode code points (spójna z codePointCount w AlternateEndingsService).
-- NULL oznacza brak podziału; istniejące wiersze dostają NULL automatycznie.
ALTER TABLE joke ADD COLUMN punchline_start INTEGER;
