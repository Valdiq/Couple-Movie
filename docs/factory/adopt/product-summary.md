# Product summary: CoupleMovie (as built)

**One line:** CoupleMovie helps couples and small friend groups decide what to watch together: link with a partner, both swipe-add films, get "matches", and use AI search, chat and recommendations tuned to both tastes.

**For whom:** couples (primary) and groups of up to 7 friends who struggle to agree on a movie. English UI.

**How it makes money:** freemium with a Pro subscription via Stripe Checkout (monthly, shown as $15 on the Pricing page; currency in code is USD, the owner prefers EUR). Free plan limits: 15 favorites, 15 shared watchlist movies, 2 AI searches/day, 3 "Surprise me" rolls/day, no AI chat, no groups. Pro: unlimited lists and AI search, AI chat, group space and group recommendations.

## As-built features
- REQ-001 Email/password sign-up with verification email (verification not enforced).
- REQ-002 Email/password login (JWT, 24 h).
- REQ-003 Google sign-in (OAuth2).
- REQ-004 Forgot / reset password by email link.
- REQ-005 Profile: view, avatar URL, change password, plan and usage counters.
- REQ-006 Movie search: title search (OMDb), full-text search and autocomplete (Meilisearch).
- REQ-007 Movie details page (local DB, falls back to OMDb).
- REQ-008 Trending movies (TMDB).
- REQ-009 Browse by genre, mood/emotion, "awarded" and nostalgic filters.
- REQ-010 "Surprise me" random pick (free: 3/day).
- REQ-011 Personal favorites with status and rating (free: 15).
- REQ-012 Partner linking: invite by username, accept, reject, unlink.
- REQ-013 Couple space: shared watchlist, mutual matches, watched status, dual ratings, stats (free: 15 movies).
- REQ-014 AI semantic search over plots and moods (free: 2/day).
- REQ-015 AI chat assistant (Gemini, RAG over watch history), Pro only.
- REQ-016 Personal AI recommendations (up to 15, cached daily).
- REQ-017 Watch groups (Pro): create, join request, invite, approve, remove, leave/dissolve, shared list with per-member ratings, max 7 members.
- REQ-018 Group AI recommendations.
- REQ-019 Pro subscription: Stripe checkout, customer portal, downgrade on cancellation (groups cleaned up).
- REQ-020 Feedback form that emails the owner.

## Visibly unfinished or rough
- After payment Stripe sends users to `/pro/success` and the portal back to `/settings`; neither page exists (404).
- Email verification is sent but never required; no privacy policy, cookie consent, data export or account deletion.
- No admin UI; the AI backfill "admin" endpoint is public (security issue).
- Prices shown in USD only; no annual plan, no trial.
- Many unused frontend libraries from a generated scaffold; no tests on the frontend.
- The hosted app on Google Cloud is turned off; there is no docker-compose in the repo despite the README.
