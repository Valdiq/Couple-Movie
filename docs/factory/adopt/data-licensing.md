# Film data licensing (P7.2 input)

**Blocker for the live-Stripe step (Phase 11) only.** Free use on staging and an unpaid production is fine; before the
app takes money, the items under "Before paid launch" must be settled. I'm not a lawyer: confirm with TMDB, OMDb and
a professional.

## Terms today (checked 2026-12-20)

| Source | Terms | What it means for us |
|---|---|---|
| TMDB API | Free only for non-commercial use. Commercial use (an app with revenue: subscriptions, ads) needs a TMDB commercial licence, arranged through TMDB sales (developer.themoviedb.org/docs/faq). Attribution required: TMDB logo/credit and "uses the TMDB API but is not endorsed or certified by TMDB". | Fine until Stripe goes live. Then a commercial licence is needed. The credit is in the footer (`TmdbNotice`) and under translated plots (`TranslationCredit`). |
| TMDB watch providers (data by JustWatch) | Part of the TMDB API terms; JustWatch must be credited wherever the data is shown, or TMDB can revoke access. | "Streaming data provided by JustWatch" is shown next to the providers on the film page and in the Profile services panel (`frontend/src/components/watch/`). Covered by the same TMDB commercial licence; JustWatch's own API is a separate paid product we do not use. |
| OMDb API | Content is CC BY-NC 4.0 (omdbapi.com): attribution, non-commercial only. A paid OMDb key buys request volume, not a commercial licence to the content. | Fine until Stripe goes live. A paid app cannot keep showing OMDb content without OMDb's written permission. |

## Where the app uses each source (from the code)

**OMDb** (`service/OmdbService.java`, key `OMDB_API_KEY`):
- The whole film catalogue in the `movies` table: title, year, type, poster URL, genre, director, writer, actors, plot,
  runtime, rated, language, country, awards, metascore, IMDb votes and IMDb rating (`MovieSearchService.saveMovie` /
  `saveTrendingMovie`).
- Search fallback when the local catalogue has no match: `/api/v1/movies/search`, `/search-all`
  (`OmdbService.searchMovies`, `searchAllMovies`), and film details for ids not yet stored
  (`MovieSearchService.getMovieDetails` -> `OmdbService.getMovieDetails`).
- History import (F-04) matches against the OMDb-sourced `movies` catalogue (`history/HistoryMatchRepository`).
- Derived data: catalogue embeddings (AI search, taste, Surprise Me), AI mood tags and AI answers are computed from
  OMDb plots and genres. Posters are OMDb-supplied Amazon image URLs.

**TMDB** (key `TMDB_API_KEY`):
- Trending list: `service/TmdbService.getTrending` (`/trending/all/week` and `/external_ids`); TMDB supplies only which
  films trend and their IMDb ids, the shown data then comes from OMDb.
- Translated titles, plots and taglines (F-13): `translation/TmdbTranslationClient` (`/find`, `/translations`), stored
  in `movie_translations` with `source = 'TMDB'` (AI gap fills are `source = 'AI'`, derived from the OMDb English plot).
- Where to watch (F-03): `watch/TmdbWatchClient` (`/find`, `/watch/providers`, `/watch/providers/movie`,
  `/watch/providers/regions`), cached in `movie_watch_providers`.

## Before paid launch: options

1. **TMDB commercial licence** (needed in every option that keeps TMDB): contact TMDB sales, describe the app (paid
   subscriptions, users, request volume). Keep the attribution and the JustWatch credit.
2. **OMDb**, pick one:
   - a. **Replace OMDb fields with TMDB equivalents** under the TMDB licence: title, year, overview, genres, runtime,
     poster/backdrop (TMDB images), credits (director, writer, cast), release dates/certification (rated), spoken
     languages and production countries. No TMDB equivalent for IMDb rating/votes, Metascore and awards: use TMDB
     vote average/count instead or drop them. Needs a migration of `movies`, a re-embed and an import path change.
   - b. **Ask OMDb for written permission** for commercial use of the content (and check the poster images'
     rights separately).
   - c. Stop showing OMDb-sourced content in the paid product (not realistic: it is the whole catalogue).

Recommendation: 1 + 2a, because one licence then covers all film data, translations and watch providers.
