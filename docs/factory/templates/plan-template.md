# Project Plan: <Project name>

Status: draft | approved by user on <date>

## 1. Overview
- Currency (all amounts in this plan): <e.g. EUR (€)>
- One-line pitch:
- Problem it solves:
- Why now / why us:
- Product description (plain language, readable by a non-technical person):

## 2. Target users
- Primary persona(s): who, context, pain, current workaround
- Main user journey (step by step, from discovery to paid user)

## 3. Goals and success metrics
- 3-month goals:
- Metrics (signups, activation, conversion, revenue, retention):

## 4. Features
Group by priority. Every requirement gets a stable ID (`REQ-001`, `REQ-002`, ...) and acceptance criteria the Tester can verify one by one. IDs are never reused or renumbered.

### Must have (MVP)
| ID | Feature | Description | Acceptance criteria |
|----|---------|-------------|---------------------|
| REQ-001 | | | |

### Should have
### Could have
### Out of scope (explicitly not in MVP)

## 5. Monetization
- Pricing model and plans:
- Free tier / trial:
- Payment provider and flows (checkout, subscription changes, cancellation, refunds, invoices):

## 6. Non-functional requirements
Every item gets a stable ID (`NFR-001`, ...) and a measurable criterion. The Tester builds its coverage table from these and the REQ IDs.

| ID | Requirement | Measurable criterion |
|----|-------------|----------------------|
| NFR-001 | Performance (API and pages) | |
| NFR-002 | Expected traffic for load tests (users, requests/s) | |
| NFR-003 | Security and privacy, sensitive data stored | |
| NFR-004 | Accessibility, languages, regions, currencies | |

### Estimated monthly running cost
Filled in by the Planner with current prices (never reused from an earlier project). Every figure has a source link or is marked as an assumption. The cases use the traffic in NFR-002: launch (about 0 users), expected, and high.

| Item | Launch | Expected | High | Source / assumption |
|------|--------|----------|------|---------------------|
| Frontend hosting | | | | |
| Backend compute (staging + production) | | | | |
| Database (staging + production) | | | | |
| Domain, DNS, email sending | | | | |
| Monitoring, error tracking, off-platform backups | | | | |
| Third-party APIs (per active user) | | | | |
| AI / LLM API usage (if the product uses it) | | | | |
| **Fixed monthly total** | | | | |
| Payment fees (Stripe: percentage plus fixed fee per charge) | | | | |
| **Break-even: paying users needed at the planned price** | | | | |

Verdict: is the expected cost sustainable for this idea? If it exceeds the budget from the interview, say so and propose cheaper options.

## 7. Technical direction
- Stack: defaults from STANDARDS.md
- Proposed stack deviations (with arguments), or "none":
- Architecture notes and constraints:
- Main entities / data model sketch:
- Roles and permissions, multi-tenancy:
- Third-party integrations (API, purpose, limits, cost):

## 8. Design direction
- Brand name, tone, personality:
- Reference products the user likes:
- Design preferences (style, colors, dark mode, etc.):
- Key screens:

## 9. Legal and compliance
- GDPR / privacy policy / terms / cookies:
- Payment and platform requirements:

## 10. Risks and open questions
| Risk | Impact | Mitigation |
|------|--------|------------|

Open questions:

## 11. Milestones
1. 
2. 

## 12. Instructions per agent

### Developer
- Priorities, build order, things to be careful about, decisions needing user approval.

### Tester
- Critical user flows to cover, security focus areas, performance targets, what "done" means.

### DevOps
- Hosting preferences and budget, environments, domains, monitoring and backup needs.

### Marketer
(The Marketer reads only this plan. Keep this self-contained and non-technical.)
- Product in one sentence:
- Target audience and where they spend time:
- Core problem and emotional hook:
- Key benefits and standout features to show on video:
- Brand voice and tone, words to use or avoid:
- Call to action and landing URL (filled after deployment):
- Competitors / how we are different:
- Video ideas or references the user likes:
- Platforms to post on (TikTok, Instagram Reels, YouTube Shorts, LinkedIn, ...) and languages:
- Logo, brand colors and fonts (file names or "none yet"):
- Voice-over and music preference (own voice, AI voice, text only, no music), and the budget for paid tools:
- Claims that must never be made (legal, medical, financial, guarantees):
