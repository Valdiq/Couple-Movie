# Product audit: CoupleMovie (adopt, MODE: AUDIT)

Date: 2026-12-14. Analyst: adopt-planner. Inputs: `request.md`, `product-summary.md`, `research/market.md`, `02-developer-audit.md` (overview, findings table, strengths). Code not read. Currency: EUR; USD sources are quoted as found and converted at roughly 1 USD = 0.95 EUR (assumption, not a looked-up rate).

## Overview
- **Derived one-liner (the owner left it as a placeholder):** *CoupleMovie is a web app that helps couples, and groups of up to 7 friends, agree on what to watch: link with your partner, add films you both want, get "matches", and ask an AI that knows both your tastes.* Derived from README and `product-summary.md`; the owner should confirm it (open question Q1).
- **Restatement:** Two people link their accounts by username. Each adds films to a shared list, and a film both added becomes a "match". The couple then tracks watched films with a rating from each partner and sees shared stats. On top, the app offers browsing by genre and mood, a "Surprise me" pick, natural-language semantic search, daily personal recommendations, and, for Pro users, a Gemini chat that reasons over both partners' history plus watch groups of up to 7. It makes money through a Pro subscription through Stripe, shown as $15/month.
- **Audience:** couples (primary) who live together or watch remotely and lose time choosing a film. Groups of friends come second. English-only UI. No target region is stated, but the owner works in EUR (Europe assumed, Q2).
- **Expected users:** not stated. Planning assumption (estimate): launch about 0 to 50, expected 500 registered and 50 active a day in the first 6 months, high 5,000 registered. Nothing has been validated. The app is offline now and has no known user base (Q3).
- **Budget:** EUR, free tiers preferred, never add a payment card (`request.md`). **Conflict:** the as-built hosting (Cloud Run + Cloud SQL + Vertex AI) needs a GCP billing account with a payment method. Cloud SQL has no free tier: a db-f1-micro costs about USD 8 to 9 a month in EU regions plus storage ([bytebase](https://www.bytebase.com/dbcost/cloudsql/instance/db-f1-micro/)). DevOps must resolve this (P-07).

## Scores
| Dimension | Score | Why |
|---|---|---|
| Problem severity | 5/10 | The pain is real and measured: about 14 min of searching per session, 26 min in France, and 19% abandon the session ([Gracenote](https://gracenote.com/newsroom/new-gracenote-report-highlights-impact-of-ineffective-content-discovery-on-consumer-happiness-with-streaming/)). It is still a low-stakes, occasional annoyance that people solve for free ("just pick an old favourite"). |
| Market demand and size | 4/10 | No verified size exists for consumer "watch together" apps. The best-known rivals have small traction (Matched: 288 ratings, Taste: about 2.2K). The USD 1.17B figure is a B2B engine market and does not apply ([Mordor](https://www.mordorintelligence.com/industry-reports/ott-recommendation-engine-market)). |
| Competition and differentiation | 4/10 | At least 10 swipe-match apps exist, all cheap or free. The plausible edge is an AI that reasons for both partners, combined with dual ratings and groups on the web. Netflix is moving into mood and AI discovery, though for one viewer only ([What's on Netflix](https://www.whats-on-netflix.com/news/netflix-ai-discover-tab-launch/)). |
| Monetization potential | 3/10 | The $15/month Pro price is 5 to 7 times the market rate (USD 2 to 3/month or USD 12 to 20/year for Matched, Taste and Likewise). Pro is per user, while rivals sell one plan for both partners (Twonight). It is shown in USD only, with no annual plan or trial. Expect a very low conversion rate. |
| Unit economics | 7/10 | Embeddings run locally, so they cost nothing per call. Gemini 2.5 Flash costs USD 0.30 per 1M input tokens and USD 2.50 per 1M output tokens ([price list](https://www.getmaxim.ai/bifrost/llm-cost-calculator/provider/vertex_ai/model/gemini-2.5-flash)). Estimate: about 4K input + 0.5K output tokens per chat turn ≈ USD 0.0025, so 100 turns/month ≈ EUR 0.25 per Pro user. Fixed costs (database and search hosting) dominate, not variable ones. The risk is uncapped chat (D-07). |
| Difficulty of first paying customers | 3/10 | The product is two-sided: both partners must sign up, and rivals that win drop the account requirement (Logflix). It is web-only in an app-store niche. The most distinctive feature, AI chat, sits behind the paywall, so free users never see it. After paying, users land on a 404 page (D-12). |
| Legal and platform risk | 3/10 (high risk) | Three critical security holes: a forgeable JWT, forged Stripe upgrades, and a public endpoint that drops a table (D-01 to D-03). Partner password hashes are exposed (D-04). There is no privacy policy, account deletion or data export, although the app handles linked-partner data under GDPR. The commercial terms of OMDb and TMDB are unverified ([TMDB terms](https://themoviedb.org/api-terms-of-use), not fetched). |

**Overall:** about 4/10 as a business today. The product is technically deep but unsafe to relaunch as it stands. Pricing and onboarding work against how people choose a film in practice.

## Risks
| ID | Risk | Sev | Mitigation |
|---|---|---|---|
| P-01 | Relaunching with D-01 to D-04 open leads to account takeover, free Pro and data loss | critical | Fix the security items before any public URL. Rotate the JWT and Stripe secrets (treat them as compromised). |
| P-02 | The price is out of market ($15/mo per user against USD 2 to 3 per couple), so almost nobody converts | high | Test about EUR 2.99/month or EUR 19.99/year **per couple**, plus a lifetime option. Price in EUR and add a trial (prices to test, Inferred from market.md). |
| P-03 | Onboarding friction: both partners need accounts before any value appears | high | Add an invite link that the partner can use without signing up (Logflix pattern), plus a value-first solo mode. |
| P-04 | GDPR: no privacy policy, account deletion, data export or cookie notice, and verification is not enforced (D-05) | high | Add a privacy policy and terms, deletion and export endpoints, and enforced verification before launch in the EU. |
| P-05 | Catalog APIs (OMDb, TMDB) may forbid or limit commercial use and require attribution | medium | Read both sets of terms. Add TMDB attribution. Budget for a paid OMDb tier or switch to TMDB only (Q5). |
| P-06 | Platforms are building AI discovery into their own apps (Netflix AI Discover), which erodes the "AI search" edge | medium | Position on *two-person* reasoning and the post-film shared history, not on generic AI search. |
| P-07 | The no-card budget clashes with GCP hosting (Cloud SQL, Vertex AI need billing) | medium | DevOps to cost a free-tier path (managed Postgres with pgvector on a free plan, Meilisearch replacement or free tier, Gemini API free tier) or get the owner's explicit OK for a card (Q4). |
| P-08 | Stripe lifecycle gaps: past-due users stay Pro and double subscriptions are possible (D-13), with USD prices for EU buyers | medium | Handle `subscription.updated` and `invoice.payment_failed`, use EUR prices, and block a second checkout. |
| P-09 | Uncapped AI chat or scripted abuse drives the Gemini bill (D-07) | medium | Rate-limit AI calls and cap turns per day and message length. Set a budget alert (user task). |

## Gaps against competitors
Candidates for improvement items, not decisions. Sources are the love / hate / wish table in `research/market.md`.
| ID | What users ask for elsewhere | CoupleMovie today | Candidate |
|---|---|---|---|
| G-01 | Quick start without both partners installing or signing up (Logflix; WeWatch "too long") | Both need accounts and a username invite | Partner joins by guest link; show matches before signup |
| G-02 | Recommendations that learn from rejections; no endless irrelevant swiping (Movie Match, Likewise) | Recs come from favorites and couple history. Use of "no" signals is not visible in the summary | Record "not for us" and feed it into recs and the AI context |
| G-03 | Accurate local streaming availability (Taste, Gracenote "one guide") | No where-to-watch per region listed in the features | Add TMDB watch providers per country (check the terms) |
| G-04 | One plan for both partners (Twonight); partner invite never paywalled (Shared Watchlist criticised) | Pro is per user. The invite is free (good) | Couple plan: one payment unlocks both |
| G-05 | More than two people, and solo use (Matched wish, Swatched, WatchPick) | Groups of up to 7 exist but are Pro only. Solo favorites exist | Allow a small free group trial. Market groups as a differentiator |
| G-06 | Taste compatibility or clash stats (Taste %, CineDuo "Big Divide") | Couple stats exist, scope unknown | Show a compatibility score from dual ratings (cheap, shareable) |
| G-07 | Post-film debrief (Twonight sealed debrief) | Dual ratings and watched status exist | Reveal both ratings together after both rate ("sealed") |
| G-08 | Mobile feel: swipe deck, home-screen app | Web app; a swipe deck is not confirmed | PWA install with a swipe deck on mobile web |
| G-09 | EUR prices and no region locks (Matched region-locked) | USD only | EUR prices through Stripe and regional copy |
| G-10 | Taste of the AI before paying | AI chat is Pro only; free users get 2 AI searches a day | Give free users a few chat turns a month to drive upgrades |

## Verdict
**KEEP GOING WITH CHANGES.** The build is far ahead of most rivals in features: AI chat for two, dual ratings, groups, web, and cheap local embeddings. Business viability is unproven, though, and today the product is unsafe to put online.

Changes, in order:
1. Fix the critical and high security items and rotate the secrets (P-01).
2. Make the payment flow correct and complete (D-12, D-13).
3. Add the GDPR basics (P-04).
4. Reprice as one EUR couple plan at market level, with a trial or a taste of AI chat (P-02, G-04, G-10).
5. Lower onboarding friction with a guest invite link (P-03, G-01).
6. Pick hosting that fits a no-card, free-tier budget (P-07).

Do not build new features before these.

**What would need to be true:**
- At least 30% of couples who sign up link a partner within 7 days.
- At least 2% to 3% of active couples pay about EUR 3/month or EUR 20/year.
- The OMDb and TMDB terms allow this commercial use.
- Fixed running cost stays near EUR 0 to 15 a month until revenue covers it.
- The owner is willing to market it (Reddit, Product Hunt, short videos).

If a 60-day relaunch test misses the partner-link rate, treat the project as a portfolio piece rather than a business.

### Open questions (not asked; for the report gate)
- Q1: Confirm the derived one-liner and the product name.
- Q2: Target region and language (EU only? English only?).
- Q3: Any past users, data or revenue from the GCP period? Is the production database to be kept or discarded?
- Q4: Will the owner accept a payment card for GCP, or must hosting be card-free?
- Q5: Is the owner on a paid OMDb plan? Has a TMDB commercial agreement been made?
- Q6: Goal: side project or portfolio piece, or a business with a revenue target?
- Q7: Should the $15 price stay, and is it per user by intent?

STATUS: DONE
- docs/factory/adopt/01-product-audit.md
- docs/factory/adopt/plan-draft.md
