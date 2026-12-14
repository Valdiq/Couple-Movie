# Coverage map (Tester audit, 2026-12-14)

Existing tests = the project's own suites (`mvn test`: 11 tests). Audit probe = run by the Tester in this audit (scripts in `docs/factory/adopt/scratch/tester/`, results in `tester-api-probe*.json`, `tester-ui-audit.json`, `tester-anon-routes.json`). Line coverage from JaCoCo: 652/2515 lines (26%), see `jacoco/index.html`.

| ID | Covered by existing tests | Audit probe | Status | Finding |
|---|---|---|---|---|
| REQ-001 | `testAuthenticationController` (register/login happy path) | register, dup, bad email, short pw, digits in name, empty/malformed body, oversize; verify bad token; UI `/verify-email?token=` | fail | T-01, T-08 |
| REQ-002 | `testAuthenticationController` | login ok/wrong/unknown, 30x brute force, alg=none, bad sig, logout | partial | T-05, T-09 |
| REQ-003 | none | OAuth callback failure path only (Google blocked) | blocked / fail | T-07 |
| REQ-004 | none | forgot unknown/known, bad reset token, UI `/reset-password?token=` and `/forgot-password` | fail | T-01, T-12 |
| REQ-005 | `testAuthenticationController` (/me) | /me keys, mass assignment (plan/role/email ignored: pass), avatar scheme and size, wrong current pw | partial | T-10 |
| REQ-006 | `testMovieController` (OMDb mocked) | autocomplete pass; title search blocked (OMDb); SQLi probe -> 400 with upstream URL | blocked (OMDb) | T-08 |
| REQ-007 | none | DB hit 200; unknown id -> 400 with upstream error | partial (OMDb blocked) | T-08 |
| REQ-008 | none | 400 (TMDB blocked); UI page forces login | blocked | T-02 |
| REQ-009 | none | by-genres, by-emotion pass; page=-1, size=100000 accepted | pass with issue | T-13 |
| REQ-010 | none | 5 rolls -> 200,200,200,403,403 | pass | - |
| REQ-011 | `testFavoritesFlow`, `FavoritesServiceTest` (limit) | add, dup, check, unknown movie, IDOR delete (pass), 16 sequential (16th 403: pass), 30 parallel | fail (race) | T-03, T-14, T-15 |
| REQ-012 | `testCoupleController`, `testCoupleRejection` | invite, accept by wrong user (pass), self, unknown, already partnered, break | fail (data leak) | T-04 |
| REQ-013 | `testCoupleSharedMoviesFlow` | add both -> match, stats, rate 11/-3/1e9/NaN, bad enum, no partner | fail (validation) | T-11 |
| REQ-014 | none | 503 with AI off | blocked (Gemini) | - |
| REQ-015 | none | 503 with AI off; unauth 401 | blocked (Gemini) | - |
| REQ-016 | none | 503 with AI off; Home shows console error only | blocked (Gemini) | - |
| REQ-017 | `testWatchGroupAddMovie`, `WatchGroupServiceTest` | FREE create/join 403 (pass), PRO create, join request, owner sees request, non-member view/add 400 | pass (races not tested) | T-08 (400 not 403) |
| REQ-018 | none | 400 "AI recommendation service is not available" | blocked (Gemini) | - |
| REQ-019 | none | checkout 500 (Stripe blocked, leaks upstream text); webhook bad/no signature -> 400 (pass with non-default secret) | blocked (Stripe) | T-08 |
| REQ-020 | none | empty topic 400 (pass); 200 kB message accepted until mail fails | partial (no SMTP) | - |
| NFR-001 | `FavoritesServiceTest` (sequential favorites only) | favorites race 21/15; rolls 3/day pass | fail | T-03 |
| NFR-002 | `WatchGroupServiceTest` (plan gate only) | not raced (needs 8 PRO users + parallel join; out of action cap) | not tested | - |
| NFR-003 | none | config read only; 24 h JWT not time-travelled | not tested | - |
| NFR-004 | none | not load-tested (no k6 run) | not tested | - |

Totals: 24 IDs. Pass 3 (REQ-009, REQ-010, REQ-017); fail 6 (REQ-001, 004, 011, 012, 013, NFR-001); partial 4 (REQ-002, 005, 007, 020); blocked 8 (REQ-003, 006, 008, 014, 015, 016, 018, 019; external APIs unreachable); not tested 3 (NFR-002, 003, 004). 12 of 24 IDs have no existing automated test.
