# Quickstart: validating MOB-012

## 1. Cloud / CI checks (no hub, no emulator)

```bash
./gradlew :androidApp:assembleDebug
./gradlew :composeApp:testAndroidHostTest
./gradlew :composeApp:allTests
./gradlew :composeApp:check          # includes verifyLayering
```

Expected: all green. The new tests cover every table in [data-model.md](data-model.md) and
[contracts/hub-repository.md](contracts/hub-repository.md). These are covered only there: a full store
(it takes 200 kept sources), a lost answer, an older hub, an unknown origin.

## 2. On-device checks (local session, real hub)

Follow AGENTS.md "On-device verification": set every output to volume 1 before the first start, stop the
test routes before restoring the volumes, and check the foreground app before every input.

**Agree with the user first.** Rows 2–10 keep and remove a source that the whole house sees. Row 14 changes
the hub's configuration and restarts it, which stops everything that plays; skip it unless the user says
yes to that row by name.

**Before**: save `GET /api/v2/inputs?includeDisabled=true`. Never remove or turn off the two stations that
are already kept. Pick a station that is in no source (`STATION`), and an idle room (`SOLO`).

**An unplayable source without touching the hub's setup** (rows 11–13), removed at the end:

```bash
curl -X POST $HUB/api/v2/inputs -H 'Content-Type: application/json' \
  -d '{"inputId":"mob012-noplay","displayName":"No player","uri":"nothing://x"}'
curl "$HUB/api/v2/inputs/mob012-noplay"        # expect "playable":false
curl -X DELETE $HUB/api/v2/inputs/mob012-noplay
```

| # | Do | Expect |
|---|---|---|
| 1 | Settings → Sources | The two kept stations under "Kept on the hub", not under "From configuration"; each with a switch and a trash |
| 2 | Play `STATION` in `SOLO` from the radio screen; open Now Playing | "Keep station" on the art panel, level with "Live stream" |
| 3 | Tap it | "Keeping…", then "Kept"; the route id and `startedAt` in `GET /routes` are unchanged and the audio has no gap (**User** listens). The input reads `STORED` |
| 4 | Stop it | The source stays under "Kept on the hub". Start Playback lists it under "Recent" if it played for 30 s (rows 2 and 3 usually take longer), else under "Pick a source" |
| 5 | If it is under "Recent", remove it there (radio screen, trash). Start it from "Pick a source" in `SOLO`; open Now Playing | "Kept", no action |
| 6 | Let it play for 30 s; open the radio screen | The station is first under "Recent". Start Playback shows it there and not in the source list |
| 7 | Start it from "Recent" | Now Playing says "Kept", although the hub made a new run-time source for it |
| 8 | Stop. Sources: turn the kept one off and on | As a configured source; `enabled` follows on the hub |
| 9 | Start it from `curl` (`POST /routes` with its input id), tap its trash | The question names `SOLO` and offers "Keep playing"; choose that: nothing changes |
| 10 | Stop, tap the trash again, Remove | The question has no room name and offers "Cancel"; after Remove the row leaves, `GET /inputs` no longer lists it, "Recent" still does |
| 11 | Create `mob012-noplay`; Settings → Sources | Under "Added from apps", "The hub can't play this right now" |
| 12 | Start Playback | "No player" is dimmed with the same line and cannot be chosen; `uiautomator dump` shows `enabled="false"` |
| 13 | Delete `mob012-noplay` with `curl` while the list is open | The row leaves without any action |
| 14 | Only with the user's yes: select a kept station in Start Playback, turn the radio extension off in the hub's configuration and restart the hub; later turn it back on and restart | It stays selected, "Radio isn't running on the hub", Play off, without reopening; Settings says the same. After the second restart the station is still kept, can be chosen again and starts, with no search |
| 15 | Now Playing for a configured source, a file and a pasted link | No keep action. For a configured station (DJ FM, Kraina FM) neither the action nor "Kept" |
| 16 | Play a station that is configured with a label (Kraina FM) from the radio screen | No keep action: it is already in everyone's list |
| 17 | Keep a second station from `curl` (`PUT /inputs/{id}/persistent`) while Now Playing shows it | "Kept" appears by itself. Remove the source afterwards |
| 18 | **User**, TalkBack: rows 2, 3 and 12 | "Keep this station, button"; "Kept" is spoken when it appears; the unplayable row is announced as disabled |

**After**: `GET /inputs` matches the saved list; volumes are restored.
