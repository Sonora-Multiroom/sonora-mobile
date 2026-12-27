# Contract: Screens (MOB-012)

Artboards: `NowPlayingKeep`, `SettingsKept`, `StartPlaybackUnplayable` in `design/screens/`. Sizes and
colours are there; this lists states, copy and what is announced.

## Now Playing: the chip

Bottom right of the art panel, 44 dp touch height.

| State | When | Drawn | Announced |
|---|---|---|---|
| none | `keep` is `None` | nothing | nothing |
| offer | `Offer`, hub answers | bookmark, "KEEP STATION", accent outline | button "Keep this station" |
| offer, stale | `Offer`, hub unreachable | as offer, dimmed | the same, disabled |
| keeping | `Offer` and the id is in `keeping` | bookmark, "KEEPING…", dimmed, no outline | "Keeping this station", disabled |
| kept | `Kept`, whatever `keeping` says | check mark, "KEPT" in `positive` | "Kept", politely, when it appears |

A failure returns the chip to "offer" and shows the message in the screen's existing notice.

## Settings → Sources

Sections in order: "From configuration", "Kept on the hub" (absent when empty), "Added from apps".

Kept row: tile, name, second line, trash, switch. The row is the switch, as a configured one; the trash is
its own button, "Remove <name>".

| Second line, first match | Colour |
|---|---|
| "Removing…" (the whole row is dimmed and off) | muted |
| "Radio isn't running on the hub" / "The hub can't play this right now" | `warningText`; the tile and name are dimmed |
| "Playing in <where>" | `accent` |
| "Radio", "Stream · <host>", … | muted |

The reason also shows on a configured row and, in place of the "Added…" line, on a run-time row. The switch
and the trash keep working.

## Removal question

| | Title | Text | Buttons |
|---|---|---|---|
| kept, playing | "Remove <name>?" | "<name> is playing in <where>. Removing it stops playback there, and removes it for everyone who uses the hub." | "Keep playing", "Remove" |
| kept, not playing | "Remove <name>?" | "It will be removed for everyone who uses the hub." | "Cancel", "Remove" |
| run-time, playing | as today | as today | as today |
| run-time, not playing | not asked | | |

## Start Playback and "Change source…"

- An unplayable source keeps its place (A→Z). Tile, name and dot are dimmed to 0.5; its second line is the
  reason instead of the kind. It cannot be selected and is announced as disabled, "<name>, <reason>".
- If the selected source becomes unplayable it stays selected, Play is disabled and keeps its label, and
  the reason stands above Play with the info icon, in place of any "will stop" line.
