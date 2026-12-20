-- F-10: TV series as a content type next to films. Series live in movies like films (keyed by IMDb id, type
-- 'series'), so favourites, the shared and group lists, live swipe, ratings and plan limits work on them unchanged.
-- These columns hold what only series have; they come from TMDB (popular series import, or filled once when a
-- series from OMDb is opened). All nullable: films and series TMDB has not seen yet leave them empty.
ALTER TABLE movies ADD COLUMN tmdb_id integer;
ALTER TABLE movies ADD COLUMN seasons integer CHECK (seasons IS NULL OR seasons >= 0);
ALTER TABLE movies ADD COLUMN episodes integer CHECK (episodes IS NULL OR episodes >= 0);
-- TMDB status: Returning Series, Ended, Canceled, In Production, Planned, Pilot.
ALTER TABLE movies ADD COLUMN series_status varchar(32);
-- Comma-separated network names (HBO, Netflix ...), like genre and actors.
ALTER TABLE movies ADD COLUMN networks varchar(500);
-- When the series fields were last fetched from TMDB (also set when TMDB had nothing, so it is asked only once).
ALTER TABLE movies ADD COLUMN series_synced_at timestamptz;

-- Content-type filters (search, live swipe decks) compare the normalised type.
CREATE INDEX movies_content_type_idx ON movies ((coalesce(lower(type), 'movie')));
