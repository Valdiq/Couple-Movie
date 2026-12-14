# Third-party skills

Installed by `scripts/new_project.py` from `skills.lock.json` at the pinned commits. Each skill keeps its own license; see the source repository.

| Skill | Source | Commit | License |
|---|---|---|---|
| founder-board | https://github.com/Jakeschincariol/founder-skill | fd9385b0cfe1 | MIT |
| founder-competitors | https://github.com/Jakeschincariol/founder-skill | fd9385b0cfe1 | MIT |
| founder-consumer | https://github.com/Jakeschincariol/founder-skill | fd9385b0cfe1 | MIT |
| founder-pricing | https://github.com/Jakeschincariol/founder-skill | fd9385b0cfe1 | MIT |
| founder-cfo | https://github.com/Jakeschincariol/founder-skill | fd9385b0cfe1 | MIT |
| founder-marketing | https://github.com/Jakeschincariol/founder-skill | fd9385b0cfe1 | MIT |
| founder-brand | https://github.com/Jakeschincariol/founder-skill | fd9385b0cfe1 | MIT |
| brainstorming | https://github.com/obra/superpowers | 22f0b463e7a5 | MIT |
| verification-before-completion | https://github.com/obra/superpowers | 22f0b463e7a5 | MIT |
| systematic-debugging | https://github.com/obra/superpowers | 22f0b463e7a5 | MIT |
| test-driven-development | https://github.com/obra/superpowers | 22f0b463e7a5 | MIT |
| ponytail | https://github.com/DietrichGebert/ponytail | 2f9ecb8af28c | MIT |
| ponytail-audit | https://github.com/DietrichGebert/ponytail | 2f9ecb8af28c | MIT |
| ponytail-debt | https://github.com/DietrichGebert/ponytail | 2f9ecb8af28c | MIT |
| ui-ux-pro-max | https://github.com/nextlevelbuilder/ui-ux-pro-max-skill | 95b29e8302d4 | MIT |
| playwright-cli | https://github.com/microsoft/playwright-cli | 9baf0b19667c | Apache-2.0 |
| hyperframes | https://github.com/heygen-com/hyperframes | 6f5856ca2ef5 | Apache-2.0 |
| hyperframes-cli | https://github.com/heygen-com/hyperframes | 6f5856ca2ef5 | Apache-2.0 |
| media-use | https://github.com/heygen-com/hyperframes | 6f5856ca2ef5 | Apache-2.0 |
| video | https://github.com/coreyhaines31/marketingskills | 64d38bd2457a | MIT |
| ad-creative | https://github.com/coreyhaines31/marketingskills | 64d38bd2457a | MIT |
| social | https://github.com/coreyhaines31/marketingskills | 64d38bd2457a | MIT |
| copywriting | https://github.com/coreyhaines31/marketingskills | 64d38bd2457a | MIT |
| customer-research | https://github.com/coreyhaines31/marketingskills | 64d38bd2457a | MIT |
| competitor-profiling | https://github.com/coreyhaines31/marketingskills | 64d38bd2457a | MIT |
| launch | https://github.com/coreyhaines31/marketingskills | 64d38bd2457a | MIT |
| humanizer | https://github.com/blader/humanizer | a7d8ee075f06 | MIT |
| impeccable | https://github.com/pbakaus/impeccable | 6a5c946804d4 | Apache-2.0 |
| emil-design-eng | https://github.com/emilkowalski/skill | 8660acef2380 | MIT |
| animate | https://github.com/emilkowalski/skill | 8660acef2380 | MIT |
| choreograph | https://github.com/emilkowalski/skill | 8660acef2380 | MIT |
| fix-layout-shift | https://github.com/emilkowalski/skill | 8660acef2380 | MIT |
| review-animations | https://github.com/emilkowalski/skill | 8660acef2380 | MIT |
| frontend-design | https://github.com/anthropics/skills | c82f95bc9d46 | Apache-2.0 |
| brag-slim | https://github.com/latent-spaces/brag | 06379432a924 | MIT |

## Local fixes

Applied by `scripts/skill_patches.py` in the template after install. Reapply them if you reinstall a skill by hand.

- founder-cfo/unit_economics.py: currency: read founder/currency.txt
- founder-cfo/unit_economics.py: currency: amounts
- founder-cfo/unit_economics.py: currency: whole amounts
- founder-pricing/van_westendorp.py: currency: read founder/currency.txt
- founder-pricing/van_westendorp.py: currency: accept answers written with the project currency
- founder-pricing/van_westendorp.py: currency: report prices
- founder-consumer/panel.py: currency: read founder/currency.txt
- founder-consumer/panel.py: currency: buyer income
- founder-consumer/panel.py: currency: buyer income
- founder-consumer/panel.py: currency: income bands
- founder-consumer/panel.py: currency: income bands
- founder-consumer/panel.py: currency: income bands
- founder-consumer/panel.py: quick mode: add --quick
- founder-consumer/panel.py: quick mode: --quick deals 20 buyers
- founder-consumer/SKILL.md: cost: buyers run as the thin panel-buyer agent
