-- One-time cleanup of arena and generation data for jokes deleted before T-127 deployment.
-- Only rows whose source_joke_id / joke_id no longer exists in the joke table are affected.
-- source_joke_id IS NULL (arena entries without a bank joke source) are skipped intentionally.
-- Placeholder values must match RetentionService.ANONYMIZED_PLACEHOLDER / ARCHIVED_SETUP_GROUP.

-- Arena candidates without comparison history → delete
delete from joke_candidate
where source_joke_id is not null
  and source_joke_id not in (select id from joke)
  and not exists (
        select 1 from joke_comparison
        where candidate_a_id = joke_candidate.id or candidate_b_id = joke_candidate.id
  );

-- Arena candidates with comparison history → anonymize (keeps ELO replay valid)
-- The CTE returns the newly-anonymised ids so setup_group_id in joke_comparison can be
-- redacted in the same statement. Already-ARCHIVED rows are updated idempotently.
-- user_joke_rating rows reference candidate_id (not content) and are intentionally untouched.
with anonymized as (
    update joke_candidate
    set setup         = '[usunięto po okresie retencji]',
        punchline     = '[usunięto po okresie retencji]',
        content_hash  = null,
        setup_group_id = '[archived]',
        status        = 'ARCHIVED'
    where source_joke_id is not null
      and source_joke_id not in (select id from joke)
      and exists (
            select 1 from joke_comparison
            where candidate_a_id = joke_candidate.id or candidate_b_id = joke_candidate.id
      )
    returning id
)
update joke_comparison
set setup_group_id = null
where candidate_a_id in (select id from anonymized);

-- generation_candidate rows whose job belongs to a deleted joke → delete
delete from generation_candidate
where generation_id in (
    select generation_id from generation_job
    where joke_id not in (select id from joke)
);

-- generation_job rows for deleted jokes → delete
delete from generation_job
where joke_id not in (select id from joke);
