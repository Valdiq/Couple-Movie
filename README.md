# CoupleMovie - AI-Powered Movie Discovery Platform

CoupleMovie is a modern, full-stack web application designed to solve the problem of content choice overload. 

By combining individual movie preferences, semantic filtering, and a dedicated Couple Space, this platform allows partners and friends to seamlessly discover, match, and track their shared movie-watching journey. The application leverages Retrieval-Augmented Generation (RAG) and semantic vector search to analyze users' tastes and provide hyper-personalized recommendations that satisfy multiple viewers simultaneously.

## Core Features

### The Couple Space
- Partner Linking: Send and accept invitations to connect your account with a partner or friend.
- Mutual Matchmaking: Select movies you want to watch. When both partners select the same film, it results in a Match.
- Shared Watchlists & History: Maintain a synchronized watchlist and track the movies watched together.
- Dual Ratings: Both partners can independently rate a shared movie after watching it.
- Import (F-04): bring ratings, watched films and the watchlist from a Letterboxd export (the zip or ratings.csv, watched.csv, watchlist.csv) or an IMDb ratings or watchlist CSV on the Import page (`/Import`, linked from Favorites). Films are matched by IMDb id, then exact title and year (accents ignored), then the fuzzy title search; the user picks ambiguous films in a preview before anything is written. Letterboxd half stars keep their value, IMDb 1-10 is halved. Everything lands in the favourites list, so the free plan's 15-film cap applies (rated films first, best rated first) and the AI chat and recommendations use the imported ratings. Limits: 5 MB, 10,000 rows, 20 import calls an hour per user (a preview and a confirm each count); re-importing never duplicates (`POST /api/v1/import/preview`, `POST /api/v1/import/{importId}/confirm`, settings under `app.history-import`).
- Live swipe (F-02): on the Swipe page (`/Swipe`) one partner starts a session for the couple (or a member for one of their groups); the others see it on the same page and join on their own phones. Everyone swipes the same stored deck (right = would watch, left = skip, with buttons and arrow keys too); a film everyone who joined swiped right on is a match, shown to all at once, and goes on the shared or group list in one tap (the shared-list limit applies). The deck is built from both tastes (each person's favourites averaged over the stored catalogue embeddings, so it works with AI off; popular films fill the rest), leaves out films anyone watched or rated, and keeps one order per session. Free: 2 sessions a week (Monday 00:00 UTC) of 30 cards; Duo lifts that for a couple or an invited guest, the host's Group plan for a group; genre, year, runtime and mood filters need Duo (couple) or the Group plan (group). Sessions end after 3 h or when the starter ends them, and are deleted 30 days later. Realtime: state lives in Postgres; each change sends `NOTIFY live_swipe` and every instance pushes it over SSE (`GET /api/v1/live-swipe/sessions/{id}/events`), with a 2 s version poll as the fallback (on Neon set `LIVE_SWIPE_LISTEN_URL` to the direct, non-pooler URL). Settings under `app.live-swipe`.
- Taste match (F-06): the Couple page (and each group on the Group page) shows a 0-100 taste match with one or two reasons ("you both love thrillers") and how it moved over the last 30 days. It is computed on the server from favourites, ratings on the shared or group list and the stored catalogue embeddings (no AI calls, works with AI off); below 5 rated or saved films each it asks to rate or import instead. Insights (genre, mood and decade overlaps, bridge films only one of you loved, shared directors and actors, a match of the week) need Duo for a couple or the host's Group plan for a group; otherwise a locked preview with counts links to Pricing. Results are cached in memory per hash of the ratings, so any change shows on the next load; one score per day is kept in `taste_score_history` (`GET /api/v1/taste/couple`, `GET /api/v1/taste/groups/{groupId}`). Your own taste on the Favorites page: saved, watched, average rating and top genre are free; genres, decades, directors, actors and how the taste changes need Solo or Duo, others get one line of it (`GET /api/v1/taste/me`).
- Sealed ratings (F-07): on a watched film of the shared list (or a group's list) "Rate in secret" opens a dialog: 0.5-5 stars and an optional one-line note (140 characters). The value stays sealed (others see only that you rated) until everyone in the couple or group has rated, or 7 days after the first rating (a 15-minute job, and any read of the list, reveals overdue rounds). The reveal shows all ratings together and copies them into the open ratings, so the taste match and recommendations use them. Push notifications "partner sealed" and "revealed" use the F-05 service under one setting (`sealedRatings`). Needs Duo for a couple or the host's Group plan for a group; otherwise a locked preview links to Pricing (`GET/POST /api/v1/sealed-ratings/couple[/{imdbId}]`, `GET/POST /api/v1/sealed-ratings/groups/{groupId}[/{imdbId}]`; tables `sealed_rating_rounds`, `sealed_ratings`, V14).
- Voting night (F-11): on the Group page a member starts a vote on 3 to 8 films (picked from the group list, a live swipe's matches via "Vote on these matches" on the Swipe page, Surprise Me, or search) with a deadline of 30 minutes to 48 hours (2 hours by default). Each member ranks the films in secret (drag and drop, or the up and down buttons) and can change the ranking until the close. When every member has voted, or at the deadline (a job every minute, and any read of the vote), an instant-runoff count picks the winner: the film with the fewest votes goes out each round and its ballots move to their next choice; a tie for last goes to fewer first choices, then the lower group taste fit (F-06 liked-genre weights, stored at the close), then a draw seeded by a value stored with the vote and shown with the result. The result explains each round with totals only; nobody ever sees another member's ballot, and non-members get 404. Push: vote started, a reminder 30 minutes before the deadline to members who have not voted, and the result, under one setting (`groupVotes`). One open vote per group; the starter or the host can cancel it. Starting needs the host's Group plan (members vote free), otherwise a locked preview links to Pricing. The winner can go on the group list; the `GroupVoteDecided` event is the hook for the planner (F-12). (`GET/POST /api/v1/group-votes/groups/{groupId}`, `GET /api/v1/group-votes/{voteId}`, `POST /api/v1/group-votes/{voteId}/ballot`, `POST /api/v1/group-votes/{voteId}/cancel`; tables `group_votes`, `group_vote_candidates`, `group_vote_ballots`, V16.)
- Movie nights (F-12): on the Couple and Group pages a couple or a group plans a night at a local time in an IANA time zone (stored as UTC plus the wall-clock time, so a weekly night stays at 20:00 across a daylight-saving change; a time that does not exist in the zone is refused), with a film or "decide on the night" (a live swipe for a couple; for a group a vote started from the night, whose `GroupVoteDecided` winner fills the film in; a vote started without a night creates one 30 minutes after the result). Members answer yes, maybe or no; "Add to calendar" downloads an .ics file. Push under one setting (`movieNights`): planned, changed or cancelled, 24 hours before (only when planned more than a day ahead), 1 hour before (not to who said no), and after the start a "how was it" prompt; "We watched it" puts the film on the shared or group list as watched and opens the sealed rating (F-07). Weekly nights can skip a week. Reminders run every minute; each is claimed by one atomic update (`FOR UPDATE SKIP LOCKED`), so several Cloud Run instances send it once. Planning needs Duo (couple) or the host's Group plan, otherwise a locked preview links to Pricing; at most 10 upcoming nights. (`GET/POST /api/v1/movie-nights/couple`, `GET/POST /api/v1/movie-nights/groups/{groupId}`, `GET/PUT /api/v1/movie-nights/{nightId}`, `POST /api/v1/movie-nights/{nightId}/rsvp|vote|watched|skip|cancel`; tables `movie_nights`, `movie_night_rsvps`, V17.)
- Wrapped (F-08): `/Wrapped?mine=1` (one person), `/Wrapped` (couple) and `/Wrapped?group=<id>` (group), linked from the Favorites, Couple and Group pages, API `GET /api/v1/wrapped/me`, `/api/v1/wrapped/couple` and `/api/v1/wrapped/groups/{id}` with `?year=`. Full-screen stories, each with its own picture and colours (tap, swipe, arrow keys; reduced motion = end state): films watched together and hours, top genres, moods and decades, the most-matched live swipe film, the biggest rating gap (revealed sealed ratings first, then open ratings), the compatibility trend from the F-06 history, group vote winners, movie nights held, the evening with the longest films, the stricter critic, and up to three fun labels from fixed rules (no AI). Computed on the server from existing tables and cached per period (6 h for a finished period, 10 min for a running one). A person's own counts every film they watched (their list, the couple's, and what their groups watched since they joined) and has a highest-rated film, most-seen director and actor, busiest month and average rating instead of the cards for two. Groups get their own drawings and wording. "Watched" dates come from a `watched_at` column on the shared, group (V18) and personal lists (V30), set by a database trigger (older watched films get their `created_at`); an import writes the day its file gives, or none, and a film without a day counts in no year. A year opens on December 1 (UTC), past years any time; admins, or `WRAPPED_PREVIEW_ANY_PERIOD=true` on a local or test setup, can open the current year early or any `?from=&to=` range (at most three years). Free gets the short version (intro, top genres, share card) with one story that lists what is locked; a person gets all of them with Solo or Duo, a couple with Duo (either partner's Duo covers both); a group gets all of them with the host's Group plan. Each card can be saved or shared as a 1080x1920 PNG drawn in the browser (the story's picture, no posters, first names only, "Hide names" turns them into "Person 1, 2"). The "private link" is just the page URL: it opens only for the couple or the group's members. "Your Wrapped is ready" push (new `wrapped` setting) goes out from December 1, hourly 10:07 to 21:07 UTC in December, once per couple or group and year (claimed in `wrapped_notices`, safe with several instances), only while push is on.
- Surprise Me (F-14): one tap on Home, the Couple page ("Surprise us") or a group page gives one film for me, the couple or a group, with a "why" line. Duo blends both partners' tastes and the host's Group plan blends every member (F-06 profiles and catalogue vectors, ranked by the person a film suits least; without vectors, well-liked films in shared genres); otherwise only the caller's taste counts and the dialog says which plan would blend them. Films anyone in scope saved, rated, listed or swiped left are left out ("just me" leaves out only the caller's), as are films shown earlier in the same round. Optional mood, max runtime and new/classic. Actions: another one, add to the shared or group list, start a live swipe with the film on the first card (`seedImdbId`). Free: 3 a day, counted only when a film is found, together for one person, the couple and groups; unlimited for one person with Solo or Duo, for the couple with Duo, for a group with the host's Group plan. No AI call. A "your services" filter waits for F-03 (`WatchAvailability` extension point, nothing is filtered until then). `POST /api/v1/surprise`, `POST /api/v1/surprise/groups/{groupId}`; `GET /api/v1/movies/random` stays for old clients.
- Learns from skips (F-09): left swipes in a live swipe, "another one" in Surprise Me, "Not for me" (with undo) on recommendation cards and imported ratings of 2 or less are stored per user (`skip_events`) and read with a 30-day half-life (deleted after 180 days). They lower films near a skipped one (embedding distance) and genres skipped often (never excluded) in recommendations, the live swipe deck, Surprise Me and the AI chat's catalogue search; a skipped film itself stays out of the first three for the user's "hide for" setting (0 to 365 days, default 30). Only the caller's own skips count, also in picks shared with a partner or group, and nobody else can see them. The Profile panel "What you've taught us" shows the counts, the setting and a reset (`GET/DELETE /api/v1/skips`, `PUT /api/v1/skips/settings`, `POST/DELETE /api/v1/skips/not-for-me/{imdbId}`, settings under `app.skips`). Deleting an account deletes its skips; the future data export (P7.1) must include `skip_events` and `users.skip_hide_days`.
- Guest invite links (F-01): on the Swipe page (lobby, or inside a session) a signed-in user creates a link (`/invite#<token>`, 7 days or until the session ends, revocable), then copies it or shares it with the phone's share sheet. The invitee needs no account: a display name is enough to swipe the inviter's starter deck (a one-person session that counts as one of the inviter's live swipe sessions; free deck size applies) or the live session the link was made in. Matches show for both. Signing up (email or Google) or signing in from the invite moves the guest's swipes to the account and links the two as partners when both are single (otherwise the link is for that session only). API: `/api/v1/invites` (create, list, revoke, preview, guest join, accept) and `/api/v1/guest/session` (guest token in `X-Guest-Token`). Tokens are stored as SHA-256 only; guests expire after `LIVE_SWIPE_GUEST_TTL` (24h) and are deleted every 15 minutes.

### AI-Powered Discovery
- Natural Language Search: Skip generic genre filters and utilize semantic search to find movies based on plot, mood, or abstract concepts.
- AI search ("find films"): one-shot semantic search; describe a film and get a list.
- AI chat ("decide together"): a streaming chat on Vertex AI Gemini (EU) with memory per conversation. It can search the catalogue, read film details, your favourites, couple list and group ratings, and say where a film streams when we have that data. Film cards appear only for films that exist in our catalogue. It can propose adding a film to a list, and only your Confirm button adds it.
- AI guardrails: names, emails and long numbers are replaced with placeholders before anything reaches the model and restored afterwards; user text and tool output are treated as data; films-only scope with a polite refusal; caps on tokens and tool calls per message; a global daily token budget (`AI_DAILY_TOKEN_BUDGET`) after which chat answers 503 with a friendly message. Free plan: `FREE_AI_CHAT_PER_WEEK` messages (default 3).
- Local Embeddings: Text vectorization is performed locally within the Java backend using the multilingual paraphrase-multilingual-MiniLM-L12-v2 model via ONNX Runtime (queries in EN, PL, UK, ES, FR and other languages match the English film data), ensuring data privacy and reducing latency. After a model change the catalogue is re-embedded once; see `docs/factory/deploy.md`.

### Secure & Seamless Experience
- Frictionless Onboarding: Standard Email/Password registration or instant Google OAuth2 login.
- Stateless JWT Security: Robust, scalable Bearer token authentication architecture designed for cloud environments.
- Responsive UI: A glassmorphic interface powered by React and Tailwind CSS, optimized for both mobile and desktop.

### Plans (IMP-14)
- Free: 15 favourites, 15 films on the shared list, 3 AI searches and 3 Surprise Me a day, 3 AI chat messages a week, 2 live swipe sessions a week; anyone can join a group.
- Solo ($5.99 a month or $54 a year) upgrades the payer's own space ("Me"): unlimited favourites, AI search and Surprise Me, 300 AI chat messages a month, the full taste profile and personal Wrapped. It opens nothing on the couple or group page.
- Duo ($9.99 or $89) is paid by the host and covers the linked partner too, plus the shared space ("Us"): unlimited shared list and live swipe with filters, the full couple Wrapped, taste insights, sealed ratings, movie nights, and 600 AI chat messages a month shared by the couple. Coverage ends when the couple unlinks. A 7-day Duo trial starts in the app with no card, once per account (`POST /api/v1/me/trial`).
- Group ($19.99 for 6 slots + $4.99 per extra slot, up to 10) is held by the group host and upgrades that group for all members. Only Group plan hosts create groups; groups created earlier keep the old limit of 7.
- Each plan opens only its own space; the comparison table on the pricing page must match `EntitlementService`. Plans stack: a user gets the union of their own plan, a partner's Duo and, inside a group, the group's plan. `GET /api/v1/me/entitlements` returns the result for the frontend; `EntitlementService` makes every limit check. Limits live under `app.plan-limits` (see `.env.example`).
- The public `/pricing` page (P4.4) reads the limits from `GET /api/v1/plans` (public, the `app.plan-limits` values) and the USD prices from `frontend/src/lib/pricing.js`. Group has no yearly price yet.
- Payments are closed until Stripe is configured (`paymentsOpen` in `GET /api/v1/plans`). Until then plans, prices and limits stay visible, and pressing a plan (`components/plans/PlanPrompt.jsx`, also shown when a free limit is reached) records the wish, thanks the person, offers one email when paid plans open (only if they agree) and asks what they would like to see in the plan. API: `/api/v1/plan-interest`.
- The owner's statistics page is `/Statistics` (role `ADMIN` only, linked from the profile; `GET /api/admin/statistics`): new and active people, active and returning couples, limits reached, prices seen, plans pressed, answers and the emails of people who agreed. It counts in our own table `usage_events` (one row per person, day and kind; kept 180 days). No outside analytics; the Privacy page describes it, so keep both in step.
- Billing stays mocked until IMP-18: there is no way to buy a plan in the app yet.

## Tech Stack

**Frontend:**
- React 18 + Vite
- Tailwind CSS
- Framer Motion
- React Router DOM
- Axios

**Backend:**
- Java 21 + Spring Boot 3
- Spring AI (Vector Databases, Chat Models)
- Spring Security (OAuth2 Client, JWT)
- Spring Data JPA
- PostgreSQL (with pgvector extension & HNSW indexing)
- Postgres search: pg_trgm (typo-tolerant titles) and full-text search (no separate search service)
- ONNX Runtime (Local AI Model Execution)

**Deployment & DevOps:**
- Docker & Docker Compose
- Testcontainers (Integration Testing)
- Google Cloud Run (backend), Neon Postgres, Cloudflare Pages (frontend); manual deploy workflow, runbook in `docs/factory/deploy.md`

## Getting Started

The easiest way to run the infrastructure locally is by using Docker Compose, which will automatically provision the PostgreSQL database (with pgvector). Search runs inside Postgres (pg_trgm, unaccent, full text), so there is no separate search service.

### Prerequisites
- Docker and Docker Compose installed
- Java JDK 21 (for manual backend execution)
- Node.js 22 (for manual frontend execution)

### Quick Start
1. Navigate to the root directory.
2. Configure your required environment variables for OAuth2 and integrations in your local setup:
   - GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET
   - OMDB_API_KEY
   - `JWT_SECRET` (base64, at least 32 bytes, e.g. `openssl rand -base64 48`), `DATASOURCE_PASSWORD`

   These secrets have no defaults: the app refuses to start without them. For local development only,
   `SPRING_PROFILES_ACTIVE=local` supplies clearly fake values. Payments stay disabled (checkout and
   the Stripe webhook answer 503) until `STRIPE_API_KEY`, `STRIPE_PRICE_ID` and `STRIPE_WEBHOOK_SECRET` are all set.
3. Start the database (Postgres 15 with pgvector) with Docker Compose. Copy `.env.example` to `.env` first if you want other than the fake local defaults:
   ```bash
   docker compose up -d
   ```
   The schema is created by Flyway migrations (`src/main/resources/db/migration`) on first start; Hibernate only validates it.
4. Start the Spring Boot backend:
   ```bash
   SPRING_PROFILES_ACTIVE=local AI_ENABLED=false mvn spring-boot:run
   ```
   Health check: `curl http://localhost:8080/actuator/health` returns `{"status":"UP"}`.
5. In a separate terminal, navigate to the `frontend` directory, install dependencies, and start the development server:
   ```bash
   cd frontend
   npm ci
   npm run dev
   ```

## Tests

| Suite | Command | Needs |
|---|---|---|
| Backend unit + integration (incl. the access-control matrix) | `AI_ENABLED=false mvn -B verify` | Docker (Testcontainers starts `pgvector/pgvector:pg15`) |
| Backend coverage | same command; report in `target/site/jacoco/index.html` | `verify` fails below the line-coverage gate (`jacoco.line.minimum` in `pom.xml`) |
| Frontend lint + unit (Vitest) | `cd frontend && npm ci && npm run lint && npm test` | nothing |
| End-to-end (Playwright) | see below | Docker, Java 21, Node 22 |
| AI chat quality checks (fake model) | part of `mvn verify` (`AiChatEvalTest`, cases in `src/test/resources/ai-evals/cases.json`) | nothing |
| AI chat quality checks (live Vertex AI) | manual workflow "AI quality checks (live)" (`.github/workflows/ai-evals-live.yml`) | GCP variables and Workload Identity, as for deploy |

`AccessControlMatrixIntegrationTest` calls every controller endpoint as anonymous, owner, partner, another user and
an admin. Endpoints are discovered from the `@RequestMapping` annotations, so a new endpoint fails the build until
it gets a rule in that test's `RULES` map.

End-to-end suite (register, verify, login, logout; couple invite and accept; both partners add the same film and it
becomes a match; favourite added and the free limit hit; `e2e/a11y.spec.js` runs axe-core (WCAG 2.1 A/AA and
best practice) on the main pages and the film dialog and checks reduced motion, so an accessibility regression
fails CI). It uses its own database, `couple_movie_e2e`, in the
compose Postgres, so it never touches local development data:
```bash
docker compose up -d postgres
mvn -B -DskipTests package
frontend/e2e/start-backend.sh &          # AI off, rate limits off, free favourites limit 1, fake local secrets
cd frontend && npm ci
VITE_API_URL=http://localhost:8080 npm run build
npx playwright install chromium          # once
npm run test:e2e                         # serves the build on :4173 and runs the specs in e2e/
```
CI runs all of these on every pull request (`.github/workflows/ci.yml`, job "End-to-end (Playwright)"); the
coverage report is uploaded as the `jacoco-report` artifact.

## Contributing
Contributions, issues, and feature requests are welcome.

## License
This project is licensed under the MIT License.
