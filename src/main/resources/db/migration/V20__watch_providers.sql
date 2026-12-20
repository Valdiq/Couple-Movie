-- F-03: where to watch. Streaming, rent and buy offers per country come from TMDB's watch providers (data by
-- JustWatch, which must be credited next to it). One TMDB call returns every country, so a film has one cache row.

CREATE TABLE movie_watch_providers (
    imdb_id    varchar(255) PRIMARY KEY REFERENCES movies (imdb_id) ON DELETE CASCADE,
    -- null: TMDB has no entry for this IMDb id (cached like a hit, so it is not looked up on every view)
    tmdb_id    integer,
    tmdb_type  varchar(8) CHECK (tmdb_type IN ('movie', 'tv')),
    -- {"US": {"link": "https://www.themoviedb.org/movie/...", "stream": [{"id": 8, "name": "Netflix",
    --  "logo": "/x.jpg"}], "free": [...], "rent": [...], "buy": [...]}}; countries without offers are absent
    regions    jsonb       NOT NULL DEFAULT '{}'::jsonb,
    fetched_at timestamptz NOT NULL DEFAULT now()
);

-- The country used for "where to watch"; null means the browser's country (then US).
ALTER TABLE users ADD COLUMN watch_country varchar(2) CHECK (watch_country ~ '^[A-Z]{2}$');

-- The streaming services a user has ("my services"). Provider ids are TMDB's and the same in every country.
CREATE TABLE user_watch_services (
    user_id     bigint       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    provider_id integer      NOT NULL CHECK (provider_id > 0),
    name        varchar(100) NOT NULL,
    logo        varchar(100),
    created_at  timestamptz  NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, provider_id)
);
