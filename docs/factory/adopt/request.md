# Adopt request (preflight answers)

- Product: left as a placeholder by the owner ("<one line about what CoupleMovie does>"). Derive the one-liner from the repo (README: AI-powered movie discovery for couples: partner linking, mutual matching, shared watchlists, semantic search and a Gemini RAG chat) and state it in the report. Who pays: not stated; derive from the code (a "v3-paid-features" branch was merged).
- Currency and budget: EUR. Free tiers preferred; never add a payment card.
- Live URL: none. The app was on Google Cloud (Cloud Run + Cloud SQL per README) and is turned off now. Skip all live checks.
- Cloud CLI: skip. No gcloud commands at all. Judge GCP from the repo's config only.
- Environment: cloud container, Docker available, Java 21, Maven, Node 22. Network allows package registries, GitHub and *.googleapis.com, but not arbitrary sites.
- Audit is strictly read-only on the app repo.
- Design review: use impeccable, judged from code, or by running the frontend locally if possible.
