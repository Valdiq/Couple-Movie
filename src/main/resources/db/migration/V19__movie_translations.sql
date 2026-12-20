-- F-13: translated film data for the interface languages. OMDb (the catalogue source) is English only; titles,
-- plots and taglines in other languages come from TMDB translations, and Gemini Flash-Lite fills missing plots
-- (source AI). English stays in movies; a film without a row here falls back to it.

-- Full-text configuration for a language tag. Postgres ships stemmers for these; Polish and Ukrainian (and anything
-- else) use 'simple' (no stemming, still accent-free and typo-tolerant through the trigram index on the title).
-- IMMUTABLE so it can be used in a generated column, like immutable_unaccent in V5.
CREATE OR REPLACE FUNCTION public.movie_translation_regconfig(lang text)
    RETURNS regconfig
    LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT
AS $$
    SELECT CASE lang
               WHEN 'en' THEN 'english'::regconfig
               WHEN 'de' THEN 'german'::regconfig
               WHEN 'es' THEN 'spanish'::regconfig
               WHEN 'fr' THEN 'french'::regconfig
               WHEN 'it' THEN 'italian'::regconfig
               WHEN 'pt-BR' THEN 'portuguese'::regconfig
               ELSE 'simple'::regconfig
           END
$$;

CREATE TABLE movie_translations (
    imdb_id    varchar(255) NOT NULL REFERENCES movies (imdb_id) ON DELETE CASCADE,
    language   varchar(8)   NOT NULL CHECK (language ~ '^[a-z]{2}(-[A-Z]{2})?$'),
    title      text,
    overview   text,
    tagline    text,
    -- TMDB: all fields from TMDB. AI: at least one field machine-translated. MANUAL: edited by hand, never
    -- overwritten by a backfill.
    source     varchar(8)   NOT NULL CHECK (source IN ('TMDB', 'AI', 'MANUAL')),
    updated_at timestamptz  NOT NULL DEFAULT now(),
    title_norm text GENERATED ALWAYS AS (lower(public.immutable_unaccent(coalesce(title, '')))) STORED,
    search_tsv tsvector GENERATED ALWAYS AS (
        setweight(to_tsvector(public.movie_translation_regconfig(language),
                              public.immutable_unaccent(coalesce(title, ''))), 'A') ||
        setweight(to_tsvector(public.movie_translation_regconfig(language),
                              public.immutable_unaccent(coalesce(overview, ''))), 'D')) STORED,
    PRIMARY KEY (imdb_id, language)
);

CREATE INDEX movie_translations_title_norm_trgm_idx ON movie_translations USING gin (title_norm gin_trgm_ops);
CREATE INDEX movie_translations_search_tsv_idx ON movie_translations USING gin (search_tsv);
CREATE INDEX movie_translations_language_idx ON movie_translations (language);

-- Backfill progress per film, so a stopped or failed run continues where it left off. One TMDB lookup per film
-- covers every language (the translations endpoint returns them all).
-- status: DONE (translations stored, possibly none), NOT_FOUND (TMDB has no such IMDb id), FAILED (retried until
-- attempts reaches the configured maximum).
CREATE TABLE movie_tmdb_sync (
    imdb_id    varchar(255) PRIMARY KEY REFERENCES movies (imdb_id) ON DELETE CASCADE,
    tmdb_id    integer,
    tmdb_type  varchar(8) CHECK (tmdb_type IN ('movie', 'tv')),
    status     varchar(12) NOT NULL CHECK (status IN ('DONE', 'NOT_FOUND', 'FAILED')),
    attempts   integer     NOT NULL DEFAULT 0,
    last_error varchar(200),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX movie_tmdb_sync_status_idx ON movie_tmdb_sync (status);
