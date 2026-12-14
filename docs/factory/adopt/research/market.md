# Market research: CoupleMovie

Date: 2026-12-14. Researcher: market-researcher agent. Facts carry a source; inference is labelled "Inferred".

**One-liner (from app/README.md):** CoupleMovie is an AI-powered movie discovery web app for couples and friends: partner linking, mutual "match" on films both want, shared watchlist and history, dual ratings, natural-language semantic search, and a Gemini RAG chat that suggests one film for both.

## Summary
- The pain is real and measured: viewers spend about 14 minutes (US 12, France 26) searching for something to watch; 45% call streaming "overwhelming"; 49% would cancel a service over poor discovery [S1].
- The couple "swipe to match" niche is crowded with small, mostly mobile-only indie apps (Matched, CineDuo, Twonight, Shared Watchlist, WatchPick, Movie Match, Swatched, Logflix). Most have few or no ratings; only Matched (288 ratings) and Taste (2.2K) show traction [C1-C8].
- Typical consumer price: USD 2-3/month or USD 12-40/year, or a one-off lifetime unlock of USD 5-10 [C1, C3, C4, C9, C10].
- The big platforms are moving into mood / natural-language discovery (Netflix tested OpenAI search in 2025, launched an "AI Discover" TV tab test in Nov 2026), which raises the bar for "AI search" as a differentiator [S3, S4].
- Inferred gap: no app found combines swipe-matching with a conversational AI that reasons over both partners' histories and with post-watch dual ratings, on the web. Web-first is unusual in this niche (almost all are iOS/Android).

## Market size and trend
| Metric | Value | Source |
|---|---|---|
| OTT recommendation engine market | USD 1.17B (2026) to USD 2.48B (2031), CAGR 16.21% | [S2] |
| Fastest segments | Connected-TV/device OS discovery (16.94% CAGR); AVOD/FAST (17.01%) | [S2] |
| Restraints named | EU AI Act / DSA consent rules, cold start, compute cost | [S2] |
| Search time per session | 14 min global, 12 min US (10.5 in mid-2023), 26 min France | [S1] |
| Abandonment | 19% abandon the session if search fails; 29% of 18-24 | [S1] |
| Wish for single guide | 66% interested in one guide across services | [S1] |

Note: [S2] sizes B2B engines sold to streamers, not consumer couple apps. No verified size exists for the consumer "what to watch together" app niche (unknown). Gracenote sample: 3,000 consumers in US, UK, DE, FR, BR, MX [S1].

## Direct competitors
| App | Platform | What it does | Pricing (store, USD) | Traction |
|---|---|---|---|---|
| Matched [C1] | iOS | Couple swipe-match, mood and service filters; powered by Taste | Premium $2.99/mo, $19.99/yr | 4.7 (288 ratings) |
| Taste [C2] | iOS | Taste-based recs, partner connect, compatibility % | $2.99/mo, $11.99-19.99/yr | 4.6 (~2.2K) |
| CineDuo [C3] | iOS | Couple swipe, shared watchlist, "Big Divide" taste-clash stats | Lifetime $4.99 (description says $9.99) | No ratings yet |
| Twonight [C4] | Android | Swipe-match, shared watchlist, joint ratings, sealed post-film "debrief", friend couples circle | Free + "Unlimited" sub for both partners (price not shown) | 10+ downloads |
| Shared Watchlist [C5] | iOS | Swipe-match, recs from combined history, widget | $6.99/wk, $39.99/yr; invite partner is paywalled | 1 rating |
| Movie Match [C6] | iOS | Couple swipe-match | Free | 3.8 (24) |
| Swatched [C7] | iOS | Group swipe, merges watchlists across services | Free | No ratings shown |
| Logflix [C8] | Web/link | Swipe on own phone via link/QR, no account | Free; 7-day Premium trial after first match | No feedback |
| Reelgood Search Party [C11] | Android | Swipe-match inside a large streaming guide (140+ services), send to TV | Not stated | Launched 2021 |
| WatchPick [C12] | iOS | Swipe-match for couples, groups, solo | Free | 0 PH upvotes |

## Indirect competitors and substitutes
| Product | Relevance | Pricing | Source |
|---|---|---|---|
| Likewise (Pix AI) | AI chat recommender, solo | Plus $2/mo, $20/yr; 4.7 (47K) | [C9] |
| Letterboxd | Social diary, lists, ratings; no couple matching | Pro $18.99/yr, Patron $48.99/yr | [C10], [C13] |
| JustWatch | Where-to-stream guide, no taste matching | Pro: monthly, price not public | [C14], [C15] |
| TasteRay | AI recs with "Cowatchers" partner profiles, mood discovery | In-app, not public | [C15] |
| Netflix AI search / AI Discover | Mood-based natural-language discovery inside Netflix | Included in subscription | [S3], [S4] |
| Manual | Scrolling together, shared notes, "just pick an old favourite" | Free | [C16] |

## User voice (love / hate / wish)
Sources are store pages, Product Hunt and dev.to. Reddit threads were not reachable (see Gaps). Most competitors have very few reviews, so most points below are anecdotes, not patterns.

| App | Love | Hate | Wish |
|---|---|---|---|
| Matched | "We never agree on anything in the moment" but matches built a shared list in two days; surfaces titles missing from normal streaming suggestions; no pop-up ads [C1] | Was region-locked at launch (Latvia user) [C17] | More than two partners (polyamory) and a solo mode [C1] |
| Taste | Recs fit personal taste [C2]; compatibility % [C15] | Stale streaming-availability labels; both partners must rate many titles first; inconsistent quality [C2], [C15] | 5- or 10-point ratings, want-to-watch list, better search, connecting with people [C2] |
| Likewise | Free, broad [C9] | "Recommendations engine is somewhere between non-existent and bare bones"; algorithm "mediocre at best" [C9] | (none found) |
| Movie Match | Good idea [C6] | Endless swiping on similar irrelevant titles [C6] | An algorithm that learns from left swipes [C6] |
| Shared Watchlist | Match section "spot on"; smooth swipe [C5] | Inviting a partner requires a paid weekly/yearly plan [C5] (Inferred friction) | (none found) |
| DIY couple app (WeWatch) | ~1,700 users from friends and Reddit | Partner refused: "it would take too long. Let's just watch Space Jam" [C16] | Speed in the moment |

Recurring themes (low-medium confidence, 2-3 independent sources each):
1. Weak or generic recommendations / wasted swipes [C6], [C9], [C15].
2. Setup effort before value (rating many titles, both must install/sign up) [C15], [C16]; Logflix answers with no-account link sharing [C8].
3. Groups beyond two people, and solo use, are requested [C1], [C7], [C12].
4. Streaming availability must be accurate and local [C2], [S1].

## Gaps CoupleMovie could own (Inferred, to validate)
- **AI that reasons for two:** competitors match on overlap only; none observed explains *why* a film suits both or uses both histories in a chat. CoupleMovie's RAG chat targets theme 1 directly. Note Netflix covers solo mood search [S3, S4].
- **Web-first, no install:** nearly all rivals are native apps; a web link lowers the "both must install" barrier (theme 2) [C8], [C16].
- **After the film:** dual ratings and shared history exist only in Twonight and CineDuo stats [C3], [C4]; most rivals stop at the match.
- **Friends and groups:** CoupleMovie's "partner or friend" linking could extend to groups (theme 3).
- **Europe / EUR:** most rivals price in USD and some were region-limited [C17]; France shows the longest search times (26 min) [S1].
- Not observed ≠ absent: these gaps were checked on store listings only, as of 2026-12.

## Monetization view
- Benchmarks: subscriptions at USD 2-3/month or USD 12-20/year (Matched, Taste, Likewise) [C1], [C2], [C9]; lifetime USD 5-10 (CineDuo) [C3]; aggressive weekly USD 6.99 (Shared Watchlist) [C5]; Letterboxd's annual-only model at USD 19-49 [C13].
- Common pattern: free core swipe, paid "premium" for filters, unlimited use, or extra partners; one subscription covering both partners (Twonight) [C4].
- Inferred options in EUR (prices to test, not verified): freemium with free matching and a capped number of AI chat turns; "Couple Plus" at around EUR 2.99/month or EUR 19.99/year for both partners; optional lifetime unlock. Gating the partner invite itself (as [C5] does) conflicts with the core viral loop.
- Cost note (Inferred): each Gemini chat turn has a per-call cost, so AI chat is the natural paid metered feature.
- Affiliate / streaming-referral revenue is common in guides (JustWatch, Reelgood) but terms were not checked here (unknown).

## Distribution
- App stores dominate the niche; launches use Product Hunt [C12], [C17] and dev.to [C8], [C16]; Matched got local TV "App of the Day" coverage [C18].
- Search phrasing used by rivals: "Tinder for movies", "swipe to decide", "movie night for couples" [C12], [C4].
- Reddit was a source of ~1,700 users for one DIY app [C16].

## Risks
- Netflix and TV OS makers are building mood / AI discovery into their own UIs [S2], [S3], [S4].
- Data: TMDB-style catalog APIs require attribution and limit commercial use; terms page could not be fetched (robots), so unverified [L1]. Apple has rejected an app for TMDB image use [L2].
- EU AI Act and DSA consent rules named as a restraint for recommenders [S2]; GDPR applies to linked-partner viewing data (Inferred).
- Low willingness to adopt: the decision is made in minutes, and setup friction kills use [C16].

## Sources
- [S1] Gracenote 2025 State of Play: https://gracenote.com/newsroom/new-gracenote-report-highlights-impact-of-ineffective-content-discovery-on-consumer-happiness-with-streaming/
- [S2] Mordor Intelligence, OTT recommendation engine market: https://www.mordorintelligence.com/industry-reports/ott-recommendation-engine-market
- [S3] MacRumors, Netflix OpenAI search test (Apr 2025): https://macrumors.com/2025/04/18/netflix-ai-search-feature-openai-discovery
- [S4] What's on Netflix, AI Discover tab test (Nov 2026): https://www.whats-on-netflix.com/news/netflix-ai-discover-tab-launch/
- [C1] Matched: https://apps.apple.com/us/app/-/id1623287922
- [C2] Taste: https://apps.apple.com/app/id1361180197
- [C3] CineDuo: https://apps.apple.com/us/app/-/id6758887873
- [C4] Twonight: https://play.google.com/store/apps/details?id=app.twonight
- [C5] Shared Watchlist: https://apps.apple.com/us/app/shared-watchlist/id6755390014
- [C6] Movie Match: https://apps.apple.com/us/app/movie-match/id1536145070
- [C7] Swatched: https://apps.apple.com/hr/app/swatched/id1579291584
- [C8] Logflix on dev.to: https://dev.to/logflix/i-built-an-app-that-helps-couples-decide-what-to-watch-together-1f21
- [C9] Likewise: https://apps.apple.com/app/id1264195462
- [C10] Letterboxd Pro/Patron features: https://letterboxd.com/about/pro/
- [C11] Reelgood Search Party: https://cordcuttersnews.com/reelgoods-new-tinder-like-app-feature-helps-you-and-your-partner-find-movies-youll-both-like/
- [C12] WatchPick: https://www.producthunt.com/products/watchpick-tinder-for-movies-shows/reviews
- [C13] Letterboxd IAP prices: https://www.apppricinglab.com/iap/apple/1054271011
- [C14] JustWatch Pro: https://support.justwatch.com/article/what-is-just-watch-pro
- [C15] TasteRay couples app review (vendor-written, ranks itself first): https://www.tasteray.com/review/best-movie-apps-for-couples
- [C16] "I made an app for my significant other and she won't use it": https://dev.to/_joshuafonseca/i-made-a-mobile-app-for-my-significant-other-and-she-won-t-use-it-4l7o
- [C17] Matched on Product Hunt: https://www.producthunt.com/posts/matched
- [C18] KOB, What the Tech App of the Day, Matched: https://www.kob.com/news/technology/matched-what-the-tech-app-of-the-day/
- [L1] TMDB API terms (not fetched): https://themoviedb.org/api-terms-of-use
- [L2] Apple dev forum, TMDB app rejection: https://developer.apple.com/forums/thread/649351

## Gaps (not found or not verified)
- Reddit threads: not returned by search; no Reddit quotes. `agent-reach` was not used (Bash restricted to it; not checked).
- EUR store prices: listings fetched in USD only; EUR equivalents unverified.
- Size of the consumer "watch together" app niche, download counts for iOS apps, and revenue of any competitor: unknown.
- Twonight subscription price, JustWatch Pro price, TasteRay pricing: not public.
- TMDB commercial terms and streaming affiliate terms: not verified.
