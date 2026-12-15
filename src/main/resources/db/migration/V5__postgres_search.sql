-- V5 (IMP-11, F-15): search moves from Meilisearch into Postgres.
-- pg_trgm gives typo-tolerant title matching (similarity, word_similarity, ILIKE), a tsvector gives
-- full-text search over title, genres, people and plot, and the derived columns replace the numbers
-- the Meilisearch documents used for filters and sorting. Both extensions are available on Neon and
-- in the pgvector/pgvector images (they are standard contrib modules).

CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE EXTENSION IF NOT EXISTS unaccent;

-- unaccent() is only STABLE (it looks up its dictionary through search_path), so it cannot be used in a
-- generated column or index. This wrapper names the dictionary explicitly, which makes it safe to mark
-- IMMUTABLE (the approach recommended in the PostgreSQL docs and on the pgsql-general list).
CREATE OR REPLACE FUNCTION public.immutable_unaccent(text)
    RETURNS text
    LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT
AS $$ SELECT public.unaccent('public.unaccent'::regdictionary, $1) $$;

ALTER TABLE movies
    -- Lower-case, accent-free title: what trigram matching runs on ("Amélie" matches "amelie").
    ADD COLUMN title_norm text
        GENERATED ALWAYS AS (lower(public.immutable_unaccent(coalesce(title, '')))) STORED,
    -- Genres as a lower-case array ("Drama, Sci-Fi" -> {drama,sci-fi}) for exact, case-insensitive filters.
    ADD COLUMN genre_list text[]
        GENERATED ALWAYS AS (
            CASE WHEN genre IS NULL OR btrim(genre) IN ('', 'N/A') THEN '{}'::text[]
                 ELSE regexp_split_to_array(lower(btrim(genre)), '\s*,\s*') END) STORED,
    -- "1,234,567" -> 1234567; anything else (N/A, empty, absurdly long) -> 0.
    ADD COLUMN imdb_votes_num bigint
        GENERATED ALWAYS AS (
            CASE WHEN imdb_votes ~ '^[0-9][0-9,]{0,17}$' THEN replace(imdb_votes, ',', '')::bigint
                 ELSE 0 END) STORED,
    -- "2010" or "2010-2014" -> 2010; anything else -> 0.
    ADD COLUMN year_num integer
        GENERATED ALWAYS AS (
            CASE WHEN year_val ~ '^[0-9]{4}' THEN substr(year_val, 1, 4)::integer ELSE 0 END) STORED,
    ADD COLUMN has_win_award boolean
        GENERATED ALWAYS AS (coalesce(awards, '') ~* '\m(win|wins|won)\M') STORED,
    -- Full text for descriptive queries; weights rank title over genres over people over plot.
    ADD COLUMN search_tsv tsvector
        GENERATED ALWAYS AS (
            setweight(to_tsvector('english'::regconfig, public.immutable_unaccent(coalesce(title, ''))), 'A') ||
            setweight(to_tsvector('english'::regconfig, public.immutable_unaccent(coalesce(genre, ''))), 'B') ||
            setweight(to_tsvector('english'::regconfig,
                public.immutable_unaccent(coalesce(director, '') || ' ' || coalesce(actors, ''))), 'C') ||
            setweight(to_tsvector('english'::regconfig, public.immutable_unaccent(coalesce(plot, ''))), 'D')) STORED;

CREATE INDEX movies_title_norm_trgm_idx ON movies USING gin (title_norm gin_trgm_ops);
CREATE INDEX movies_search_tsv_idx ON movies USING gin (search_tsv);
CREATE INDEX movies_genre_list_idx ON movies USING gin (genre_list);
CREATE INDEX movies_imdb_votes_num_idx ON movies (imdb_votes_num DESC);
