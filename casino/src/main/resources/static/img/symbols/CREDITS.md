# Casino Tech Slot Symbols

Original SVG artwork in a casino style. Text is outlined to paths (no fonts needed).
PNGs in 256 and 512 px. Every symbol comes `framed` (gold tile) and `bare` (transparent, with glow).

## Paytable idea
| tier | symbol | rule |
|---|---|---|
| JACKPOT | golden GPU (crown + diamond studs) | most valuable symbol |
| HIGH | Go gopher, Ferris, Kubernetes helm, Docker whale, Java cup, Tux | high line pays |
| WILD | AI robot | "AI replaces anyone": stands in for any symbol to finish a line |
| SCATTER | big red DEPLOY button | pays anywhere on the reels; 3+ start the bonus / free spins |
| LOW | gems `{}` `</>` `$` `#` `01` | lowest pays, instead of 10 J Q K A |

## Layout
- `svg/jackpot` — GPU; `jackpot/variants` — GPU with JACKPOT ribbon; `jackpot/alternates` — gold cloud (AWS / CLOUD ribbon)
- `svg/high` — mascots; `high/alternates` — GO coin, Docker box, Linux root key
- `svg/special` — WILD robot, DEPLOY scatter (BONUS); `special/variants` — FREE SPINS / SCATTER ribbons
- `svg/special/alternates` — earlier asterisk WILD, rocket, terminal, bug
- `svg/low` — gems; `svg/frame-templates` — gold frames with an `<image>` slot

## Attribution & trademarks
New drawings; keep this notice with the art.
- **Go gopher** — designed by Renée French, CC BY. Credit Renée French.
- **Tux** — Linux mascot by Larry Ewing, made with The GIMP; use/modification allowed with acknowledgement.
- **Ferris** — by Karen Rustad Tölva, public domain (CC0).
- **Docker whale** — whale-with-containers is a trademark of Docker, Inc.; this is an original
  stylised whale. For a public/commercial release check Docker's brand guidelines or use `docker-box`.
- **AWS** — a trademark of Amazon. The cloud is a generic drawing, not the AWS logo; the
  `cloud` variant has no brand name at all.
- Kubernetes (The Linux Foundation), Java (Oracle) — names used descriptively; the helm, cup,
  GPU, robot and button are generic objects, not anyone's logo.

Fonts outlined into the art: Bungee (David Jonathan Ross), Luckiest Guy (Astigmatic), SIL OFL 1.1.

## In Deep Stack Casino
The reels use the `framed` SVGs: `gpu`, `aws` (from `jackpot/alternates/framed/cloud-aws.svg`), the six mascots
`go rust kubernetes docker java linux`, and `deploy` (from `special/framed/scatter.svg`). Files are unchanged,
only renamed.
