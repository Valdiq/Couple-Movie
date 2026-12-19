# Threat model: CoupleMovie (as built)

## Assets
- Account credentials (bcrypt hashes, JWT signing secret, Google identity link), reset and verify tokens.
- Personal data: email, names, avatar, partner link, watch history and ratings, group membership.
- Billing state: subscription plan, Stripe customer/subscription ids; Stripe and Gemini spend; OMDb/TMDB quotas.
- Movie catalogue (search columns in Postgres since IMP-11/F-15) and `vector_store` embeddings.

## Trust boundaries and entry points
- Browser SPA -> REST API (`/api/v1/**`, JWT bearer in `localStorage`). Public: `/auth/**`, `/movies/**`, `/emotions/**`, `/api/admin/ai/**`, `/api/webhook/stripe`.
- Google OAuth2 -> `/login/oauth2/code/google` -> redirect with token in URL.
- Stripe -> webhook (signature with `STRIPE_WEBHOOK_SECRET`).
- API -> Postgres/pgvector, OMDb, TMDB, Vertex AI Gemini, SMTP.

## Main flows
Register/login -> JWT -> couple invite/accept -> shared list keyed by both user ids; group by `groupKey` with membership checks; Pro via Stripe checkout and webhook; AI search/chat read the user's and partner's history and send it to Gemini.

## Threats and mitigations
| Threat (STRIDE) | Mitigation | Status |
|---|---|---|
| Anyone wipes and rebuilds the vector store / exhausts CPU via admin endpoint (T, D, E) | Admin role or remove endpoint | missing (D-01) |
| Token forgery with the default JWT secret (S, E) | Secret only from env, fail fast, rotate | missing (D-02) |
| Free PRO via forged webhook with default secret (T) | Secret only from env; signature verified | partial (D-03) |
| Webhook replay/duplicate or missed status changes (T) | Event-id store, handle updated/payment_failed | partial (D-13) |
| Partner sees password hash and Stripe ids (I) | DTOs instead of entities | missing (D-04) |
| Pre-registration account takeover via Google linking (S) | Enforce email verification; safe linking | missing (D-05) |
| Stack traces and internal messages to clients (I) | RFC 7807, generic 500 | missing (D-06) |
| Brute force, email bombing, AI/API cost abuse (D) | Rate limits, size limits | missing (D-07) |
| One user reading/changing another couple's list (E) | `coupleKey` from caller's own `partnerId` | present |
| Non-member reading/changing a group (E) | Membership/owner checks in `WatchGroupService` | present |
| Accepting someone else's invitation (S, E) | Receiver email / user id checked | present |
| Double partner or oversized group by races (T) | Constraints and locks | missing (D-11, D-14) |
| Free-limit bypass by parallel requests (T) | Atomic counters | missing (D-17) |
| Account enumeration (I) | Uniform responses | missing (D-10) |
| Stolen token stays valid after logout/reset; token in URL (S) | Token version, short TTL, code exchange | missing (D-16) |
| SQL injection (T) | JPA parameterised queries | present |
| Search/filter SQL injection (T) | Whitelisted genres, bind parameters only, LIKE wildcards escaped (IMP-11/F-15) | done (`PostgresSearchIntegrationTest`) |
| XSS in SPA (T) | React escaping, no `dangerouslySetInnerHTML` in app code; markdown rendered with react-markdown | present |
| CSRF (T) | Bearer token in header, CSRF disabled (acceptable) | present |
| CORS abuse (I) | Single allowed origin `FRONTEND_URL` | present |
| Prompt injection in AI chat leaking partner data (I) | Context limited to own couple data; no tool calls | partial |
| Vulnerable dependencies (all) | Upgrades, Dependabot, CI gates | missing (see audit Dependencies) |
| GDPR: no export or deletion of account data (I) | Export/delete endpoints | missing |
| History import upload (F-04): zip bomb, huge or crafted CSV, other users' previews, plan-limit bypass (D, I, E) | 5 MB upload (body filter and multipart), 15 MB unzipped and 2,000 zip entries, 10,000 rows, only known file names read in memory (no disk), per-user rate limit, previews scoped to the owner (404 otherwise) and expiring after 24 h, writes go through `FavoritesService.importFilms` under the user row lock with the favourites limit | done (HistoryFileParserTest, HistoryImportIntegrationTest) |
| Live swipe sessions (F-02): reading or swiping in another couple's session, joining uninvited, flooding swipes or streams, plan-limit bypass, a missed or double match under concurrency (S, T, I, D, E) | Unguessable UUID ids; every read, swipe, stream and add-to-list requires a participant row (404 otherwise); joining requires the couple link or current group membership; only the starter ends a session; swipes must be a card of the deck and the first answer counts; the session row is locked per swipe and matches have a primary key, so one match per film; per-user rate limits on start, swipes, streams and the rest; weekly free allowance counted by a conditional UPDATE in the start transaction; filters checked against entitlements server-side; sessions expire after 3 h and are deleted 30 days later | done (LiveSwipeIntegrationTest, AccessControlMatrixIntegrationTest) |
| Guest invite links (F-01): guessing or replaying invite or guest tokens, a guest reaching other sessions or any account endpoint, enumerating links, flooding joins, a guest pass claimed by the wrong account, plan-limit bypass, keeping guest data too long (S, T, I, D, E) | 256-bit random tokens, stored only as SHA-256, sent in request bodies or the `X-Guest-Token` header (never in URLs; the link carries it in the fragment); every unusable link (unknown, expired, revoked, session over) gives the same 404; the guest token is not a JWT and works only on `/api/v1/guest/session/**`, whose session comes from the token (access-control matrix has a GUEST caller on every endpoint); per-IP rate limits on preview, join and guest calls; at most 2 guests per session and 5 open invites per user; revoking deletes the link's guests; claiming needs the guest token of that invite plus a signed-in account, never the inviter's own; partner link only when both are single (row locks, unique index backstop); starter decks count against the weekly free allowance; only the display name is stored, guests are deleted after 24h and ended invites after a day; the guest pass is cleared on logout | `GuestInviteIntegrationTest`, `AccessControlMatrixIntegrationTest`, e2e `guest-invite.spec.js` |
| Push notifications (F-05): making the server POST to arbitrary URLs (SSRF), registering or removing another user's browser, a notification leaking data to the next person on a shared browser or to the push service, a notification link to another site, caching personal API data offline, spam (S, T, I, D, E) | Subscriptions only to https endpoints on known push service hosts (FCM, Mozilla, Windows, Apple), default port, no user info; every push call acts on the caller's own rows (unsubscribing someone else's endpoint changes nothing, the endpoint is never returned or logged, only its host); payloads are RFC 8291-encrypted and carry only a type, a first name or film title (120 chars max) and a same-site path, which the service worker re-checks; sign-out unsubscribes the browser; 404/410 deletes the subscription; at most 10 browsers per user; sends after commit on a bounded pool; per-user rate limit; the service worker precaches only the built files and never caches API responses; permission is asked only on a click; the VAPID private key lives in Secret Manager | `PushIntegrationTest`, `WebPushGatewayTest`, `PushDisabledTest`, `AccessControlMatrixIntegrationTest`, `pushText.test.js`, e2e `pwa.spec.js` |
| Compatibility and taste insights (F-06): reading another couple's or group's tastes, a partner's favourites shown after unlinking, paid insights leaked to a free plan, expensive recomputation on every request (I, D, E) | `/api/v1/taste/couple` only ever uses the caller and a partner who links back (one-sided or broken links get 404); `/api/v1/taste/groups/{id}` needs a current membership row (404 otherwise, existence not revealed); only first names or usernames are shown, never emails; insights are built only when `EntitlementService` allows them (Duo for the couple, the host's Group plan), a locked answer carries counts only, never titles or names; results are cached per hash of the underlying ratings so repeated calls are cheap, plus a per-user rate limit (30 a minute); the stored history holds only a daily score and is deleted with either account or the group (ON DELETE CASCADE) | `TasteIntegrationTest`, `TasteMathTest`, `AccessControlMatrixIntegrationTest`, e2e `taste.spec.js` |
