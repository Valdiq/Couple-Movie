# CoupleMovie design system: "Tickets on the roof"

A rooftop cinema at night. Films are cherry-red tickets pegged to a wire under warm string lights. The couple is one
ticket torn in two; on a match the halves join. Colors live in `frontend/src/index.css` (CSS variables) and
`frontend/tailwind.config.js`; use the token classes, never a hex value in a component. The scene drawings are the
exception.

## Colors and what they mean

| Token (class) | Use |
|---|---|
| `night` `#0b1130` | header, floor of the page, browser and installed-app color |
| `background` | page and fields; behind it the dusk gradient and the skyline |
| `panel` | sections and pop-ups |
| `card` (cherry) | tickets only: films, plans, numbers, the phone tab bar |
| `primary` (ice blue) | you, and the one main action |
| `accent` (pink) | your partner, hearts |
| `lamp` (warm yellow) | string lights and rating stars |
| `green-*` / `destructive`, `red-*` | done / errors and deleting |

No grey, no violet, no glow, no blur, no gradient on controls or text. Text is at least 4.5:1 and field borders 3:1
on every surface above.

## Type

Podkova (`font-display`, all `h1` and `h2`) and Nunito for the rest. Both are self-hosted and have Cyrillic, Polish,
Spanish and French letters. Smallest text 12px; fields 16px on touch screens, or iOS zooms the page.

## Shapes

- Controls: nearly square (4px). Panels: 12px. Pills only for small tags. Avatars: always round.
- A ticket has a dashed tear line and two half-circle holes: `ticket`, `ticket-stub`, `ticket-hole` (`--r`, `--y`).
- `film-grid` draws the wire with its lights over every row: 2 films on phones, up to 6 on PC. `film-row` centres a row
  that is not full; recommendations come in sixes, so rows are full.
- Empty and error states: `HangingTicket`, one sentence, one action.

## Layout

- Phones have a tab bar with five pages: Home, Search, Swipe, Together, Favorites. Together opens Couple or Group
  (a switch on top, the last choice is remembered). Trending is on Search before anything is typed. Anything fixed to the bottom adds `--tab-bar` and the safe area.
- The header is solid: iOS 26 and later blur the top of an installed app otherwise.
- Pages are at most 1280px wide. The scene is above the text up to 1023px, behind it from 1024px.

## Motion

- Entering: 0.2 to 0.5 s, ease-out. Tickets swing once from their peg when a list opens (`cardMotion`).
- The scene plays once: lights, then the two halves, then the lamps between them and the play
  button. No heart in the scene. Nothing loops.
- Live swipe: "would watch" tears the ticket along its seam and the poster flies up; "skip" drops the ticket.
- Wrapped stories (`components/wrapped/scenes.jsx`): each story has its own flat colour and one drawing that plays
  once. They are the one place with colours outside the tokens. Text stays at 4.5:1 on each of them.
  A drawing with people in it matches who it is for: one person, a couple, or a group of three to five.
- Reduced motion shows the end state at once.
- Never use framer-motion's `layout` or `popLayout` on film lists: cards ended up on top of each other.

## Logo

"Press play": popcorn over a ticket box that is half ice blue, half pink, with a play button. On night blue
`#121a3d`, three holes above and three below the button. No hearts.

Files: `frontend/public/icons/` (`logo.svg` is the source, `logo-mark.svg` the header
mark without a background, `icon-192.png`, `icon-512.png`, `icon-maskable-512.png`, `apple-touch-icon.png`, `favicon-32.png`,
`badge-96.png`) and `frontend/public/logo.png`. The header and the emails write the name in text.

## Emails

`EmailLayout.java`: the same ticket in table markup, always next to a plain-text version, without pictures.
