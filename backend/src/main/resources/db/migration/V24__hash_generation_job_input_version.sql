-- zgoda d-w-2 (2026-12-27): przelicza istniejace wiersze z jawnym tekstem na skrot sha-256
create extension if not exists pgcrypto;

update generation_job
   set input_version_hash = encode(digest(input_version_hash, 'sha256'), 'hex')
 where length(input_version_hash) != 64
    or input_version_hash !~ '^[0-9a-f]{64}$';
