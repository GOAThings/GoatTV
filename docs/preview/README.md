# GoatTV look reference (0.25.0)

Screenshots from an Android TV box (NVIDIA SHIELD, 4K output, 3840×2160 → saved at 1920×1080; `bbb-4k.jpg` at 3840×2160), GoatTV 0.25.0, demo channels only.

Background video: *Big Buck Bunny* © Blender Foundation, CC BY 3.0 (peach.blender.org).

Settings for every shot unless listed: `panel_style=glass`, `glass_blur=false` (Clear), `glass_opacity=60`, `selector_style=rail`, `outline_color=default`, `white_selector=false`, `accent=itv`, `panel_width=340`, `text_size=normal`, `ui_scale=100`, `show_numbers=true`, `show_logos=true`, `epg_in_list=true`, `side_buttons=[]`. In the channel lists the focus is on row 2 and row 1 is the playing channel.

| File | What | Changed settings |
|---|---|---|
| bbb-4k.jpg | clean video frame, no UI | — |
| list-glass-clear.jpg | channel list | defaults (Clear, 60%) |
| list-glass-clear-0/30/90.jpg | channel list | `glass_opacity` 0 / 30 / 90 |
| list-glass-frosted-0/30/60/90.jpg | channel list | `glass_blur=true`, `glass_opacity` 0 / 30 / 60 / 90 |
| list-outline.jpg | channel list | `selector_style=outline` |
| list-shadow.jpg | channel list | `panel_style=shadow` |
| list-shadow-white.jpg | channel list | `panel_style=shadow`, `white_selector=true` |
| list-solid.jpg | channel list | `panel_style=solid` |
| groups.jpg | groups panel (← from the list) | defaults |
| guide.jpg | channel guide panel (→ on a channel) | defaults |
| infobar.jpg | info bar after a channel change | defaults (`info_seconds=4`) |

## New in 0.34.0

The channel lists are gone as a setting of their own. "Beside the picture" is the fourth theme now, next to Glass (default), Shadow and Solid, and everything is drawn in it: channels, groups, a channel's guide, recordings, search and the settings. The lists "Island at the side" and "In the island" no longer exist: the app reads a saved `list_style=island` or `top` as `beside`. The pictures are from a TV emulator, the clip is from an NVIDIA SHIELD.

| File | What | Setting |
|---|---|---|
| list-beside.jpg | the channels, with what is on and what comes next | `list_style=beside` |
| list-beside.mp4 | the running channel makes room for them | `list_style=beside` |
| beside-guide.jpg | the guide of one channel | `list_style=beside` |
| beside-groups.jpg | the groups | `list_style=beside` |
| beside-settings.jpg | the settings, on the row where the theme is chosen | `list_style=beside` |

`list_style=classic` = one of the other three themes, as `panel_style` says. New and synced: `beside_color` (`false`, the default: black around the list; `true`: the colour of the channel you are on). It only counts with `list_style=beside`.

## New in 0.33.0

Taken with the 0.33.0 test build: the TV pictures and clips on an NVIDIA SHIELD, the colours on a Windows computer and an Android tablet. Same background film, ten made-up channels; the programme pictures are from the Blender open films (Big Buck Bunny, Sintel, Tears of Steel, Cosmos Laundromat, CC BY). Pictures 1920×1080 unless noted, clips 1280×720 at 60 frames per second, without sound.

| File | What | Setting |
|---|---|---|
| list-island.jpg / .mp4 | only in 0.33.0: channel list "Island at the side" | `list_style=island` |
| list-top.jpg / .mp4, list-top-open.jpg | only in 0.33.0: channel list "In the island" | `list_style=top` |
| (as before) list-glass-clear.jpg | today's list, stays the default | `list_style=classic` |
| bar.jpg | the player bar (OK) | `hud_recents=true` (default) |
| bar-last-channels.jpg | the same, one step down: the channels watched last | `hud_recents=true`; `false` = the step down does nothing |
| guide.jpg | channel guide panel (→ on a channel), now with pictures (replaces the 0.25.0 one) | defaults |
| guide-list-top.jpg | only in 0.33.0: the same panel under the list in the island | `list_style=top` |
| guide-classic.jpg | TV guide over the running channel | `guide_style=classic` (default) |
| guide-picture-black.jpg | TV guide with the channel in the corner, black | `guide_style=stage`, `guide_color=black` |
| guide-picture-grey.jpg | the same in grey | `guide_style=stage`, `guide_color=grey` |
| opening-doors.mp4 / .jpg | opening "Doors" (default) | `opening=doors` |
| opening-through.mp4 / .jpg | opening "Through the T" | `opening=through` |
| opening-corner.mp4 / .jpg | opening "To the corner" | `opening=corner` |
| opening-old_tv.mp4 / .jpg | opening "Old TV" | `opening=old_tv` |
| opening-original.mp4 / .jpg | opening "Original"; the only one that plays while auto frame rate is on | `opening=original` |
| watching-computer.jpg | the Windows app with a channel on (1584×892) | `app_colors=black` |
| colours-computer-*.jpg | the six colours on a computer (1584×892) | `app_colors=black/navy/graphite/channel/light/warm`; `system` (default) = black in dark mode, light in light mode |
| colours-tablet-*.jpg | the same on a tablet (1920×1200) | the same |

The openings show the channel that was on last: the film behind them is the live channel, not a photo of it.
