# GoatTV design, December 2026 (0.33.0)

The numbers the apps use, for the website and the account pages. 1 dp or point in the apps = 1 CSS px.

## Letters

Inter, variable, 400 to 800 (`app/src/main/res/font/inter.ttf`). Page title 30/800, section 20/800, row 15 to 17/600 to 700, second line 12.5 to 13.5/400, menu names 11/600.

## Corners

Two sets. **Round** is for everything that floats: the player bar, menus, pop-ups, notices, the phone menu. **Calm** is for what lies in the page: lists, cards, fields, settings.

| Round | px | | Calm | px |
|---|---|---|---|---|
| Pop-up, card with a question | 28 | | Card | 18 |
| Sheet from below (top corners) | 28 | | Big card at the top ("Continue") | 20 |
| Menu next to its button | 22, its rows 16 with 6 around them | | Section of rows, tile of a group or favourite | 16 |
| Menu that grows out of a button | 30, its rows fully round | | Field | 14 |
| Picture of a channel in a row | 18 | | List, row that lights up | 12 |
| Plate behind a logo | 22, small 16 | | Sheet from below (top corners) | 22 |
| Bars, buttons, pills, chips, switches | half their height | | Button | half its height |

Inner corner = outer corner minus the distance between the two.

## Colours

By default the colours follow the system: black on dark, light on light. The six choices (`app_colors`, computers and tablets; phones are always dark):

| | page | sheet | menu | side | text | accent | on accent | button / its text |
|---|---|---|---|---|---|---|---|---|
| black | `#0B0C10` | `#16171C` | `#1C1D24` | page | `#F5F5F7` | `#46B3F8` → `#7A93F8` | `#FFFFFF` | `#FFFFFF` / `#0B0C10` |
| navy | `#0B1433`, wash `#132352` → `#0B1433` → `#070C20` | `#121C3F` | `#18244C` | page | `#E6ECFF` | the same | `#FFFFFF` | the same |
| graphite | `#212227` | `#2A2B31` | `#313239` | `#17181C` | `#F5F5F7` | `#FFFFFF` → `#D5D8DF` | `#15161A` | the same |
| light | `#F2F3F6` | `#FFFFFF` | `#FFFFFF` | `#FFFFFF` | `#14171F` | `#2F86F6` → `#5B6CF5`, chosen page `#1668D8` | `#FFFFFF` | `#14161C` / `#FFFFFF` |
| warm | `#15110C` | `#221C14` | `#2A2319` | page | `#F8F0E4` | `#FFB648` → `#FF8A4C` | `#1A1206` | `#FFC056` / `#1A1206` |
| channel | taken from the running channel's picture | | | | | | | |

Second line: the text colour at 70 % (light: 72 %), third at 48 % (54 %). Cards and lines: the text colour at 5 % and 10 %. Logos always lie on a dark plate, also on light pages.
What is written on an accent colour is white, or `#111114` where white has less than 2 : 1 (gold, mint, white).
Menus and notices over a picture are solid black (`#000000`) with a line of 11 % white.

## Glass

Used where something floats over the page: the phone menu. Not over a running picture on a TV.

It mixes about 30 % of a neutral grey into what is behind it, so dark gets lighter and bright gets darker, and blurs very little:

```css
.glass {
  background: linear-gradient(rgba(124,124,126,.31), rgba(116,116,118,.30));
  -webkit-backdrop-filter: blur(6px) saturate(1.15); backdrop-filter: blur(6px) saturate(1.15);
  box-shadow: 0 0 0 .7px rgba(0,0,0,.55), inset 0 .8px 0 rgba(255,255,255,.27), inset 0 -.8px 0 rgba(255,255,255,.24), 0 10px 34px rgba(0,0,0,.42);
}
@media (prefers-reduced-transparency: reduce) { .glass { background: #1D212C; backdrop-filter: none; -webkit-backdrop-filter: none; } }
```

In the apps the blur is only 1.7 and the last 15 px at the rim bend and mirror the page. Chromium can do that too: `phone-menu/bend.js`. Without the bend, 6 px of blur keeps the names readable. Names on glass must be readable over anything: if a page is very bright, darken the glass rather than the text.

## The phone menu

`phone-menu/home.png`, `guide.png`, `shrunk.png`, `lens.png` (all with the small player, see below).

- One bar for up to five places, floating over the page: 14 from both sides, 64 high, 20 from the bottom edge, corners half its height. No background behind it: the page goes on under it.
- Icon 24, name 11/600, white; the place you are in has the accent colour and lies in a **darker** capsule (black at 48 %, 4 inside the bar, as wide as one place).
- **Reading down** by more than 24 shrinks it to a round button of 54 at the left with the icon of the place you are in. Going up by 24, reaching the top, opening another page or tapping the button brings it back. A page with less than 72 to scroll never shrinks it.
- Moving takes about 0.42 s with a soft spring (damping 0.80). A tap slides the capsule there.
- Holding a place and sliding turns the capsule into a clear lens that follows the finger (10 wider on each side, 12 higher and lower); letting go chooses. Optional on the web: a plain tap is enough.
- **Nothing may end behind it.** Every page keeps 94 free at its end, and is tested at its very end with the menu open.
- The keyboard covers it. All names have one size; with large text they grow to 1.25 at most and get smaller together rather than being cut. Right to left it is mirrored. `prefers-reduced-motion`: no spring, things are simply there.

### The small player

`phone-menu/guide.png`, `shrunk.png`, `corner.png`, and moving: `small-player.mp4`. New in 0.34.2; the bar above the menu is gone.

- A channel that plays while you look at other pages is a small picture floating over the page, above the menu, in one of its **four corners**: 48 % of the page wide (240 at most), 16:9, corners 16, 14 from the side, a white line of 14 % and a soft shadow (0 8px 20px, black 45 %).
- At the bottom it lies 10 above the menu. When the menu shrinks it comes down with it: beside the round button on the right, 10 above it on the left. At the top it starts 104 below the status bar, under the page's title, search field or hours.
- The finger takes it anywhere; let go, it settles in the corner it was heading for (0.40 s, damping 0.84), also with a flick. The corner is remembered.
- On the picture only pause (left) and close (right), icons of 22 in touch areas of 46, on a shade of black from 55 % to nothing at half the height. A tap anywhere else opens the channel.
- The page keeps the picture's height and 10 more free at its end while it is in a bottom corner.

On the web, below about 700 px of width; wider pages keep their side menu. As an installed app (PWA):

```html
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="apple-mobile-web-app-capable" content="yes">
<meta name="apple-mobile-web-app-status-bar-style" content="black-translucent">
```
```css
.menu { position: fixed; inset-inline: 14px; bottom: max(20px, calc(env(safe-area-inset-bottom) - 14px)); height: 64px; border-radius: 32px; }
main  { padding-bottom: calc(94px + max(0px, env(safe-area-inset-bottom) - 34px)); }
```
`<nav>` with links and `aria-current="page"`; the round button says "Open menu".
