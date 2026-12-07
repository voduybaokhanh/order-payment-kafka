# Design

<!-- Direction contract (impeccable new-work). Seed key aa65fe9f, challenger signals-instruments-split-flap-concourse fused with staging data-dramaturgy-visible-transit. -->

## Thesis

Orders are departures on a rail-concourse split-flap board. A status change is a flap flipping, not a pastel badge swapping. The category default (white SaaS card, rounded table, green/red pill badges) is refused.

## World

- Dark only (`color-scheme: dark`): the demo is read as a screenshot or on a dev monitor, never printed. A steel frame ground holds black flap cells.
- Palette: frame `#1b1d20`, frame-hi `#2a2d32`, seam `#3b3f46`, flap `#0b0c0e`, ink `#f1ede2` (flap paint), ink-dim `#9aa1aa`. State lamps: amber `#ffb224` (in flight), green `#7be0a0` (settled), red `#ff6a57` (declined, dim row).
- Type: Barlow Condensed throughout (500/600/700), caps for board cells, tabular figures for amounts and times. One family; hierarchy by size, weight, letter-spacing.
- Surfaces: flap cells with a hairline seam through the middle and a faint bottom highlight; panels framed by seam lines, no drop shadows, no rounded cards.
- Components: the status badge is a row of per-letter flap cells led by a lamp; inputs are black flap fields with amber caret; the primary button is an amber lamp plate.
- Route strip: three stations (order-service, payment-service, result) joined by the two real topics. It is derived from order status and counts only; it never claims event positions.

## Motion

Letters flip in a short cascade when a status mounts or changes (rotateX, 28ms stagger). In-flight legs run a dashed marker. Everything is off under `prefers-reduced-motion`.

## Rules

- Status is lamp shape plus text plus color, never color alone.
- Declined rows dim, they never break the column grid.
- Demo data stays labelled synthetic in the header caption.
- Narrow widths drop the Created column first, then stack the form above the board.
