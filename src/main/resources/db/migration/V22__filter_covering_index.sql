-- Load test (staging, ~100k films): mood and genre filters ("by-emotions", "filter") sort by votes and count every
-- match (count(*) over ()). On movies_imdb_votes_num_idx that meant one random heap read per matching film (a third of
-- the catalogue for a broad mood), seconds to tens of seconds on a cold Neon cache. This index has the sort order
-- of the query (votes desc, imdb_id) and every filter column, so the filter is an index-only scan of a small index.
-- It also serves everything the old votes index did (same leading column), so that one is dropped.
-- Index only: compatible with the previous release.
create index if not exists movies_filter_cover_idx
    on movies (imdb_votes_num desc, imdb_id)
    include (genre_list, year_num, imdb_rating, has_win_award, type);

drop index if exists movies_imdb_votes_num_idx;
