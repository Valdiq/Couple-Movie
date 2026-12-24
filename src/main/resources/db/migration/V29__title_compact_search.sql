-- Titles compared without spaces and punctuation, so "lalalan" is close to "La La Land" ("lalaland") and not to
-- "Lan Yu". Word by word the two looked alike to pg_trgm, and La La Land came fourth or not at all.
-- Only functions and indexes: the previous release does not notice them.
create or replace function public.title_compact(text)
    returns text
    language sql immutable parallel safe strict
as $$ select pg_catalog.regexp_replace($1, '[^[:alnum:]]', '', 'g') $$;

create index movies_title_compact_trgm_idx on movies using gin (public.title_compact(title_norm) gin_trgm_ops);
create index movie_translations_title_compact_trgm_idx
    on movie_translations using gin (public.title_compact(title_norm) gin_trgm_ops);
