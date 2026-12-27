# Full app test

A regression run of the whole app on a real phone against the real hub. Every feature's
`quickstart.md` checks only what that feature added, at the time it shipped. This script checks
what the app does **today**, across every shipped feature, in one pass.

**Covers**: `0.12.0-alpha` · **Hub API**: 0.1.38 · **Last updated**: 2026-12-27

Run it when the user asks for a "full app test", before a release, after a hub upgrade, and after
a dependency update that touches Compose, Ktor or the generated client.

## How to run it

- Run only from a **local session**: the hub and the phone are not reachable from the cloud.
- Follow [AGENTS.md](../../AGENTS.md) "On-device verification" for adb, the phone, keeping it awake
  and the safety rules for the hub. This script does not repeat them; they apply to every step.
- The hub is the user's real system and plays on speakers in their home. Before the first start,
  tell the user that the run will replace what is playing, and wait for their go-ahead.
- Taps: try `input tap` once. If the phone refuses it (the POCO does unless "USB debugging
  (Security settings)" is on), ask the user to make each tap with AskUserQuestion, then read the
  screen and the hub yourself.
- Before **every** tap, swipe, key or text input, check that Sonora is the foreground app
  (`dumpsys activity activities | grep topResumedActivity` names `sonora.multiroom.mobile`), and
  send nothing if it is not. A notification once dropped over the app and an adb tap opened a
  messaging app, which then received the keystrokes meant for a text field. Do Not Disturb (P3)
  prevents that; the check catches anything else.
- Reading the screen: dump it again before every tap. Coordinates from an older dump go stale
  when the keyboard opens or the list scrolls, and a stale tap can land on the keyboard or in
  another app. Buttons change their label with the selection ("Move to <room>", "Play <source>
  in <target>", "Play link in <target>"), so look them up by position or by prefix, not by the
  bare "Move" / "Play". A disabled button shows as `enabled="false"` on its clickable parent
  node; the text node inside it stays `enabled="true"`.
- Messages ("Playback on … ended", "The hub couldn't play this link") are temporary notices that
  disappear after a few seconds, and a dump takes ~2.5 s. To be sure of seeing one, capture
  `screencap` frames in a loop on the phone and read the frames.
- Hub requests: the app follows the hub's event stream and reads the state only after connecting
  and after its own actions, so a quiet app makes no requests. The hub logs one "Listing routes"
  line per full read (`{app="multiroom-core"} |= "Listing routes"` in Loki, endpoint in
  `~/.config/.loki/loki.json`); the proxy of the LU section logs every request. The hub does not
  log volume changes; for R4 the evidence is the members' ratio (the group volume call would set
  them equal).
- Checks marked **User** need the user's hands or ears (Wi-Fi cut, listening, TalkBack). Ask the
  user, or mark them `n/a` if they decline.
- Work through the sections in order: later sections assume the state earlier ones leave. If a
  check fails, record it with its evidence and carry on. Stop only for a contract change (P2) or
  something that would leave the hub in a bad state.
- Retry a failed start with a known-good source before calling it an app bug (AGENTS.md "Known hub
  behaviour").
- Record the results as described in [Report](#report).

Notation: `$HUB` = the hub address, e.g. `http://multiroom.lan:8080`; `curl` calls go to
`$HUB/api/v2/...`. "Within a refresh" means within ~1 s: the hub sends each change. Against a hub
or proxy without the event stream it means within ~3 s (polling every 2.5 s).

## Fixture

What the hub needs for full coverage. Check it in P4 and map each role to a real id; write the map
into the report. Where the hub lacks a role, mark the rows that need it `n/a`.

| Role | Needs | Used by |
|---|---|---|
| `GROUP` | a group of two rooms, `G1` and `G2` | R4, R10–R12, N5–N7, N12–N14, N19, S5, S14, S17, ST6–ST7, ST18, SH7, SH9, SH13, SH14 |
| `SOLO` | a room in no group, or in a group other than `GROUP` | R1, N7, N20, ST5, R19, ST20, SH |
| `STREAM` | a known-good `http(s)` stream (KissFM) | most rows |
| `STREAM2` | a second known-good stream (KissFM 2.0 Deep) | S4, N7, N20 |
| `LONGNAME` | `STREAM` and `STREAM2` renamed to long names with `PUT /inputs/{id}/display-name` (at most 64 characters; ASCII only from Git Bash, body from a file, see AGENTS.md). Needs a phone-width screen: on a tablet these names fit one line | R13–R17, N16, X3 |
| `PAUSEABLE` | a configured `file:` source (`oceanwavescrushing`); may be off on the hub, then turn it on for the run and off again in teardown. The sample lasts ~2 min, after which the hub removes its route: start it just before each row that needs it | R5, N3, N8, N18, ST10 |
| `LINEIN` | a line-in source, if the hub has one (Chromecast Audio, `alsa://…`, usually off: turn it on for N2 and off right after) | N2 |
| `LINK` | `soundcloud.com/forss/flickermood` (plays ~3 min, then the hub removes it; the hub names it "Flickermood — Forss", `LINK_NAME` in `fixture.env`) | S7, ST11–ST12 |
| `RADIO` | the `radio` extension `ACTIVE` (`curl $HUB/api/v2/extensions`) and the hub able to reach the internet. Without it mark the RA rows `n/a` except RA14 | RA1–RA19, R18, N21, ST19, X5 |
| `STATION` | a well-voted MP3 station that starts reliably (MANGORADIO started in 2.4 s on 2026-11-16; if it does not start take another and write which in the report), with its `uuid` from `curl "$HUB/api/radio/stations?name=<name>&limit=5"`; and a second one, `STATION2`, with a long name (`curl "$HUB/api/radio/stations?name=radio&limit=50&order=votes"`, take the longest) | RA3–RA11, RA17, RA18, R18, N21 |
| `SLOWLINK` | `http://10.255.255.1/stream.mp3` (refused after ~10 s) | S8, S12, R19, SH10, SH11, SH19, SH20 |
| `SHARE` | `Flickermood by Forss https://soundcloud.com/forss/flickermood`, sent as another app sends it (see the SH section). The SH rows other than SH1–SH4 need Android 10 or later; below it mark them `n/a` | SH1–SH20 |
| `KEEP`, `KEEP2` | two radio stations that are in no source, configured or kept (check `GET /inputs?includeDisabled=true`), and are not `STATION` or `STATION2`. The run keeps them and removes them again. A kept source is seen by the whole house: agree the rows that keep one with the user, and never remove or turn off a source that was already kept when the run started | N22, N23, N25, S22, ST21–ST23 |
| `NOPLAY` | a source the hub cannot play, made and removed by the run: `curl -X POST $HUB/api/v2/inputs -H 'Content-Type: application/json' -d '{"inputId":"fulltest-noplay","displayName":"No player","uri":"nothing://x"}'`; `GET /inputs/fulltest-noplay` reads `playable: false` | S23, S24, ST24 |

## P. Preflight

| # | Do | Expect |
|---|---|---|
| P1 | `./gradlew :androidApp:assembleDebug :composeApp:testAndroidHostTest :composeApp:allTests :composeApp:check > $TEMP/full-test-build.log 2>&1; echo $?` | Exit code 0. Note the number of tests (`composeApp/build/test-results/`) and compare it with the last report: a drop means tests were lost |
| P2 | `./gradlew refreshOpenApi` then `git diff --stat api/openapi.json` | No change. If it changed, **stop**: tell the user the hub contract moved (Constitution I) and update this script's expectations before testing. Then `git checkout api/openapi.json` unless the user wants to keep it |
| P3 | `adb devices -l`; pick the phone the user named (default: the POCO); check the lock; save and raise the screen timeout; save `settings get global zen_mode` and turn on Do Not Disturb with `cmd notification set_dnd none` | One device chosen; unlocked; `zen_mode` 2, so no notification can drop over the app and take a tap |
| P4 | Snapshot the hub into the scratchpad: `outputs`, `groups`, `inputs` (all `?includeDisabled=true`), `routes`, `master-mute` | Saved. Fill the fixture map. Note every output's volume, mute and on/off, every group's and input's on/off, and what plays |
| P5 | Tell the user what plays now and that the run will stop it; on their go-ahead, set every output's volume to 1 | Volumes at 1 |
| P6 | Install the build under test (`adb install -r` the APK from P1, or the CI build the user names); `dumpsys package sonora.multiroom.mobile \| grep versionName` | The expected version; map a CI build to its commit with `gh run list` |

## F. First run and hub address

| # | Do | Expect |
|---|---|---|
| F1 | Note the saved hub address, then `adb shell pm clear sonora.multiroom.mobile` and open the app | Rooms: "Set your hub address" with "Open Settings" |
| F2 | "Open Settings" | Settings with the address sheet already open; the hub row behind it reads "Not set" |
| F3 | Type `multiroom lan` | Refused (spaces); neither tests nor saves |
| F4 | Test `https://example.com:443` | "Can't reach the hub at this address" (a non-hub reply) |
| F5 | Test `10.255.255.1` | Same message after ~3 s |
| F6 | Type a host without scheme or port (`multiroom.lan`), test | Normalised to `http://…:8080`; "Hub found · N rooms", N = every room including off ones |
| F7 | Type a wrong address, Close; reopen the sheet | Nothing saved; the sheet shows the saved address (still unset here, then the real one after F8) |
| F8 | Enter the real address, Save | Sheet closes; hub row "Connecting…" then "Connected"; Rooms loads |
| F9 | Kill the app (`am force-stop`) and reopen | Rooms loads without asking |
| F10 | Settings footer | `Sonora <version> - Alpha - Build <n> (<sha>)` matching P6 |

## R. Rooms

| # | Setup (`curl`) | Do | Expect |
|---|---|---|---|
| R1 | `STREAM` on `SOLO`; one room off if the hub has one | Compare Rooms with `GET /routes` and `/outputs` | One card per playback; group cards list members; Idle section; off rooms "Off", unplugged ones "Not connected"; "N of M rooms in use" right |
| R2 | — | Change a volume and start a route by `curl` | The screen follows within a refresh |
| R3 | — | Home for 30 s, then back. **User or logs**: hub access log, Loki, or LU5 through the proxy | No `/api/v2` requests while in the background; one read on return. `n/a` if no source is available |
| R4 | `STREAM` on `GROUP`, members at different volumes (e.g. 4 and 2) | Drag the group pill | Members keep their ratio (`GET /outputs`); no `PUT /groups/{id}/volume` |
| R5 | `PAUSEABLE` on a room | Pause, then Resume on its card | Card "Paused", then playing; hub `paused` follows |
| R6 | `STREAM` playing | Card status | "Live stream"; Stop only, no Pause |
| R7 | One output muted by `curl` | Master mute on, then off | On: every pill frozen, "Unmute all rooms". Off: the muted output is still muted, others not (hub 0.1.23) |
| R8 | Every room busy | Scroll Rooms | "Play something" is still there (it once scrolled out of reach) |
| R9 | — | Tap each tab, a card, an idle room's play button, "Play something"; Back from each | Settings, Now Playing, Start Playback with that room selected, Start Playback empty; Back returns to Rooms |
| R10 | `STREAM` on `GROUP`; then `PUT /outputs/G1/enabled {false}`; `GET /routes` shows `outputs: [G2]` | Rooms | The card lists `G2` only, its pill shows `G2`'s volume; "N of M rooms in use" leaves `G1` out; `G1` under "Off" |
| R11 | as R10, `G1` and `G2` at volume 1 | Drag the group pill to ~5 % | Only `G2` changes (`GET /outputs`); `G1` keeps 1 |
| R12 | as R10, then `PUT /outputs/G1/enabled {true}` | Wait a refresh on Rooms, then on Now Playing | Both rooms shown again, in the group's order (not the order they joined), with `G1`'s pill |
| R13 | `STREAM` renamed by `PUT /inputs/{id}/display-name` to a name of ~60 characters, on a room; a short-named source on another | Rooms | The long name shows its start, stands still ~1.2–3 s, then scrolls right to left, pauses and repeats (`screencap` frames with timestamps); no "…", edges fade, the text never runs under the Stop button. The short name stands still with no "…" |
| R14 | as R13 | Watch the long name for a minute; then rename it by `curl` | It never jumps back mid-cycle across refreshes and keeps cycling after three cycles. After the rename it starts again from the beginning of the new name |
| R15 | as R13, with two long names on two rooms | Rooms | Both scroll and start at different moments. Note whether it looks too busy |
| R16 | as R13 | Pull the notification shade over Rooms and close it; Home and reopen | Stands still while the shade is down, then scrolls again from its beginning; no error or jump after reopening. Do not capture the shade (it shows private notifications): `dumpsys window \| grep mCurrentFocus` names `NotificationShade` while it is down, and a frame taken ~0.5 s after closing shows the name at its start |
| R17 | as R13; save `settings get global animator_duration_scale` first | `settings put global animator_duration_scale 0`, then restore it | Names stand still ending in "…" (Rooms: one line); after restoring, scrolling resumes without reopening the app |
| R18 | `STATION` started by `curl -X POST $HUB/api/v2/play -d '{"uri":"radiobrowser://<uuid>","targetId":"SOLO","targetType":"SINGLE_OUTPUT"}'` | Rooms | The card shows the station's name, "Radio · Live stream" and the stream tile; Stop only. On a group the status reads "<rooms> · Live stream" |
| R19 | `SOLO` idle | Play something → paste `SLOWLINK` → `SOLO` → Play, Close at once | A dashed "Starting…" card for `SOLO` ("Link", link icon) is first under "Now playing"; after ~10 s it goes and the usual notice shows. A start that succeeds turns the card into the room's playing card with no frame showing both or neither |

## N. Now Playing and Move to room

| # | Setup (`curl`) | Do | Expect |
|---|---|---|---|
| N1 | `STREAM` on `GROUP` | Open its card | Title, "Stream · <host>", status chip, "on <group> · G1 + G2" |
| N2 | `LINEIN` playing, if available | Open it | Stop only; no "Live stream" badge, no "Live streams can't be paused". The `STREAM` route shows both |
| N3 | `PAUSEABLE` on a room | Pause, Resume, Stop | Stop returns to Rooms; the room is idle |
| N4 | Now Playing open | Stop the route by `curl` | Back on Rooms within ~3 s with "Playback on <target> ended" |
| N5 | `STREAM` on `GROUP` | Drag the group pill; drag `G1` only; mute and unmute the group | Ratio kept; only `G1` changes and the group pill shows the new loudest; mute follows on the hub. Then master mute on in Rooms → back here: pills frozen, mute disabled, "All rooms are muted"; master mute off |
| N6 | `STREAM` on `GROUP`, `STREAM2` on `SOLO`, a room off (with four rooms that leaves none idle; the "Idle" note is then seen in N7) | "Move to room…" | Nothing preselected, Move disabled. Notes: idle "Idle", busy "<STREAM2> will stop", "<G1> only" → "<G2> stops", the off room dimmed, group notes. If the room off is a member of `GROUP`, the other member's "only" row reads "Nothing stops" instead (see N13) |
| N7 | as N6 | Move to an idle room, to the busy room, to a group, then "<room> only" | After each: Now Playing shows the new target within ~3 s without going back to Rooms; the busy room's playback stopped as announced; `routeId` unchanged in `GET /routes` (0.1.22) |
| N8 | `PAUSEABLE` playing, transferable | Pause | "Move to room…" disappears |
| N9 | Sheet open | Cancel; swipe down; Back | Each closes it with no change on the hub |
| N10 | — | On Rooms drag a pill, release, within 1 s tap Settings then Rooms | The pill does not jump back before the hub confirms |
| N11 | After a move | Home, `am kill`, check `pidof` (kill -9 via `run-as` if needed), reopen from recents | Now Playing for the moved playback on its new target, no "ended" message |
| N12 | as R10 (`G1` off while `STREAM` plays on `GROUP`) | Open the card | "on <group> · <G2>"; pills `GROUP` and `G2` only |
| N13 | as N12 | "Move to room…"; then pick "<G2> only" → Move | "<G2> only" reads "Nothing stops" in the plain grey note (not amber); "<G1> only" reads "Turned off"; `G1` is listed once. The move is accepted, the sheet closes, music keeps playing on `G2`, Now Playing reads "on <G2>". Turn `G1` back on |
| N14 | `STREAM` on `GROUP`, both members on | Settings → Rooms: turn `G1` off ("Turn off"), then on; go straight to Now Playing → "Move to room…" → an idle room → Move. Repeat 3 times | Each move succeeds with no message (a refusal while `G1` rejoins is retried once after ~1 s). If the rejoin is always too fast to hit, record "not reached": the view-model tests cover the retry |
| N15 | `STREAM` on a room, Move sheet open with an idle room `B` selected; then `PUT /outputs/B/enabled {false}` | Move | "<B> is turned off"; the sheet closes; the next sheet shows `B` "Turned off". Turn `B` back on |
| N16 | as R13, then a rename to ~64 characters of short words that needs three or more lines (check with animations at 0 and a screenshot) | Open its card; then the shorter long name | A name that fits two lines wraps and stands still; the 64-character one is one scrolling line, readable by waiting |
| N17 | `STREAM` on `SOLO` | Open its card; "Change source…"; Close; again, then system Back | Row: Stop · Change source… · Move to room…, 76 dp, 24 dp apart, nothing clipped. Start Playback titled "Change source" with one "Play in" card `SOLO` ("Playing · <STREAM>"), no radio, no other target, nothing selected, <STREAM> still audible. Close and Back both return to the same Now Playing; `GET /routes` unchanged |
| N18 | `PAUSEABLE` playing on a room, movable; then paused with `PUT /routes/{id}/pause` | Open the card; then pause and look again | Playing: four equal columns, 64 dp buttons, "Change source…" and "Move to room…" may wrap to two lines, nothing clipped. Paused: Stop · Resume · Change source… |
| N19 | `STREAM` on `GROUP`, `G2` off | Open the card → "Change source…" | The fixed card is `GROUP` ("Group · Playing <STREAM>"), not `G1`; with a source picked the footer says "<STREAM> will stop in <GROUP>" and "Won't play in <G2> (turned off)". Turn `G2` back on |
| N20 | `STREAM` on `SOLO`; then `STREAM2` mixed in: `POST /routes {inputId: STREAM2, targetId: SOLO, targetType: SINGLE_OUTPUT, joinMode: "MIX"}` | Open the `STREAM2` card; then the `STREAM` card | `STREAM2` (mixed in): no "Change source…", the other buttons share the row. `STREAM` (replacing): "Change source…" as in N17. Stop `STREAM2` |
| N21 | as R18 | Open the card | Title the station's name, subtitle "Radio" and nothing after it (no address), Stop without Pause, "Live streams can't be paused"; "Change source…" and "Move to room…" as for any live playback; "Keep station" on the art panel (a run-time station; do not tap it here) |
| N22 | `KEEP` started on `SOLO` from the radio screen in the app | Open the card; tap "Keep station" (**User**: listen). Then Stop | "Keep station" on the art panel, level with "Live stream". After the tap "Keeping…", then "Kept"; route id and `startedAt` in `GET /routes` unchanged, no gap in the sound; the input reads `origin: STORED`. After Stop it is still in `GET /inputs` |
| N23 | `KEEP` kept and stopped, not under "Recent" (remove it on the radio screen if it is) | Start it from "Or pick a source" on `SOLO`, open the card | "Kept" and no keep action |
| N24 | a configured stream, the `file:` source, `LINK`, and a configured station (Kraina FM), one at a time | Open each card; then play the configured station from the radio screen (it is configured with a label) | No keep action on any of them; the configured ones show neither "Keep station" nor "Kept" |
| N25 | `KEEP2` playing on `SOLO`, card open | `curl -X PUT $HUB/api/v2/inputs/<its id>/persistent` | "Kept" appears by itself within a refresh. Remove the source afterwards |

## S. Start Playback

| # | Setup (`curl`) | Do | Expect |
|---|---|---|---|
| S1 | — | Rooms → "Play something" | Nothing selected; Play disabled. With radio offered, "Or a radio station" with "Find a radio station" sits between the link field and "Or pick a source"; on a hub without radio there is no such section and no error |
| S2 | — | Idle room → its play button | That room selected |
| S3 | — | `STREAM` + an idle room → Play | Now Playing within ~3 s; Back → Rooms shows it |
| S4 | as S3 | Pick `STREAM2` + the same room | "<STREAM> will stop in <room>" before Play; after Play only that stops |
| S5 | `STREAM` on `GROUP` | Select `G1` with another source | Warning names the group; after Play the whole group playback stops |
| S6 | `STREAM` on `SOLO` | Select `STREAM` + `SOLO` (from "Play in room" on `SOLO`, then again from "Play something") | "<STREAM> is already playing in <SOLO>"; Play is dimmed, announced disabled and sends nothing; another source or a link on `SOLO` enables it again |
| S7 | — | Paste `LINK` → a room → Play | "Starting…", then Now Playing |
| S8 | — | Paste `https://example.com/` → Play; then `SLOWLINK` | Screen stays, link and target kept, a plain message each time: the one for the hub's reason, never the reason code or the hub's own text. To see the reason, `curl -X POST $HUB/api/v2/play` with the same link and an **idle** room as `targetId` (`targetType` `SINGLE_OUTPUT`): a refused start still stops what plays there |
| S9 | — | Type `hello world`, leave the field | No message while typing; then "Enter a web address (https://…)"; Play disabled |
| S10 | `G1` off | Select `GROUP` | "Won't play in <G1> (turned off)"; turn `G1` back on |
| S11 | — | Play on `LINK`, Close at once | Rooms with a "Starting…" card, which becomes the playback's card, or a failure message shows there |
| S12 | — | Play on `SLOWLINK`, Close at once | Rooms; ~10 s later the failure message shows on Rooms |
| S13 | Start Playback open with an idle room `R` selected; then `PUT /outputs/R/enabled {false}` | Play `STREAM` | "<R> is turned off"; `R` shows as off right after. Turn `R` back on |
| S14 | Start Playback open on `GROUP`; then `PUT /groups/GROUP/enabled {false}`. Then the same with the group on and both members off | Play | "<GROUP> is turned off"; afterwards `GROUP` is off in the list. With both members off: "All rooms in <GROUP> are turned off". Turn everything back on |
| S15 | Start Playback open with `STREAM` selected; then `PUT /inputs/STREAM/enabled {false}` | Play | "<STREAM> is turned off"; `STREAM` leaves the source list. Turn it back on |
| S16 | `STREAM` on `SOLO` | Open its card → "Change source…" → pick `STREAM2` → Play | "<STREAM> will stop in <SOLO>" and "Play <STREAM2> in <SOLO>" before Play; Now Playing for `STREAM2` within ~3 s; one Back → Rooms, no "Playback on … ended" notice there |
| S17 | `STREAM` on `GROUP` | Open its card → "Change source…" → pick `STREAM2` → Play | Card `GROUP`; Play starts `STREAM2` on the whole group (`GET /routes`: target `GROUP`); Back → Rooms |
| S18 | Change source… open on `SOLO` with a source picked; then `PUT /outputs/SOLO/enabled {false}` | Look at the screen; turn `SOLO` back on | Within ~3 s the card dims, "<SOLO> is turned off" shows above Play and Play is disabled; after turning it on Play is enabled again with the same source. Close |
| S19 | `STREAM` on `SOLO` | Change source… open; `DELETE` the route by `curl` | The "will stop" line goes within a refresh and no "Playback on … ended" notice appears; Play starts on the idle room; Back → Rooms, still no notice |
| S20 | `STREAM` on `SOLO` | Change source… → paste `SLOWLINK` → Play | Existing failure message, screen stays; `SOLO` falls silent (the hub stops first); Close → the old Now Playing leaves with "Playback on <SOLO> ended" on Rooms |
| S21 | — | Paste `https://soundcloud.com/forss` (a profile, not a track) → an idle room → Play | "The hub can't play this kind of link", not cut off; screen stays, link and target kept |
| S22 | `KEEP` played for more than 30 s from "Or pick a source", then stopped | Start Playback; radio screen; then start it from "Recent" and open the card | `KEEP` is first under "Recent" there and under "Find a radio station", and is not also listed under "Or pick a source" (a kept station that was never played that long is listed there). Started from "Recent", the hub makes a new run-time source and the card still says "Kept" |
| S23 | `NOPLAY` made | Start Playback; tap its row | The row is dimmed with "The hub can't play this right now" and cannot be selected; its parent node is `enabled="false"` in the dump. **User**, TalkBack: announced as disabled |
| S24 | S23, list still open | `curl -X DELETE $HUB/api/v2/inputs/fulltest-noplay` | The row leaves without any action. Make it again for ST24 |

## RA. Radio stations

Needs `RADIO` and `STATION`. Start from cleared app data for RA1 and RA2 (`adb shell pm clear
sonora.multiroom.mobile` also removes the hub address: enter it again). Timings are read from
`screencap` frames, never from a `uiautomator dump`. Say before RA5 that the run replaces what
plays in `SOLO` and `SOLO2` (two rooms in no group).

| # | Setup (`curl`) | Do | Expect |
|---|---|---|---|
| RA1 | cleared app data, hub address set | Rooms → "Play something" | "Or a radio station" with "Find a radio station" within one round trip of opening; no recent rows; everything else as before |
| RA2 | as RA1 | "Find a radio station" | "Radio stations"; placeholders, then the Country chip shows the phone's region (when the catalogue lists it) and the heading "STATIONS IN <COUNTRY>" with "Most voted"; no "Recent"; the typed text in the field is vertically centred |
| RA3 | — | Remove the country chip; type `STATION`'s name | No search button; the list shows matching stations about 2 s after the last letter; "Recent" is not shown while text is typed |
| RA4 | as RA3 | Look at the rows; tap `STATION` | Rows: name and a line of only the known parts ("DE · MP3 · 128 kbps"), no votes, images or address. Back on "Play something": the station selected with "Change", second line starts with "Radio"; nothing plays (`GET /routes` unchanged) |
| RA5 | `STREAM` on `SOLO` | Select `SOLO` | "<STREAM> will stop in <SOLO>"; Play reads "Play <station> in <SOLO>" with the name in full |
| RA6 | as RA5 | Play | "Starting…", then Now Playing within a few seconds (N21); `GET /inputs` has an input with `uri` `radiobrowser://…`; Back → Rooms shows R18 |
| RA7 | `STATION` playing on `SOLO` for more than 30 s | "Play something" | `STATION` is the first row under "Find a radio station" and first under "RECENT" on the radio screen; it is not also listed under "Or pick a source". Selecting it with `SOLO`: "<station> is already playing in <SOLO>", Play dimmed and sends nothing; with `SOLO2` Play is enabled |
| RA8 | — | A second station on `SOLO2`; `DELETE` its route by `curl` after ~10 s; open the radio screen. Then a third station on `SOLO2`, Home within 10 s, wait 40 s, reopen | The second is not under "Recent"; the third still plays and is first under "Recent" |
| RA9 | two or more recent stations | ✕ on one "Recent" row | Gone at once, no question; gone on "Play something" too; a playing station keeps playing |
| RA10 | — | Country chip, type `ger`, choose Germany; Tag chip, type `jazz`, choose it; Language chip, type `german`, choose it | Each sheet lists values with counts, the field narrows it, the tag sheet loads more on scroll; chips read the values with ✕; the list reloads **and finishes loading** each time (it once stayed on the placeholders); the first rows match `curl "$HUB/api/radio/stations?countryCode=DE&tag=jazz&language=german&limit=5"` |
| RA11 | as RA10 | Order control → "Trending", then "Name A–Z"; reopen a sheet with a value chosen | The control names the order; the list reloads in that order (compare with `curl … &order=clickCount` / `&order=name`); the chosen row is marked and in view |
| RA12 | as RA10 | Type `qzxvqzxv` | "No stations match", "Try another name or fewer filters.", "Clear filters"; tapping it removes the three chips, keeps order and name |
| RA13 | filters and order chosen | `am force-stop`, reopen, radio screen | The same filters and order; empty name field; "Recent" still there |
| RA14 | a hub without the `radio` extension, if one is at hand | "Play something" | No radio section, no error, no recent stations |
| RA15 | no filter, empty name | Scroll the list several pages | "Loading more stations…" appears and rows are added; no station twice |
| RA16 | the longest-named country (The United Kingdom Of Great Britain And Northern Ireland), a tag and a language chosen | Look at the chips and the country sheet | The country value ends in "…", the chip row scrolls sideways; in the sheet the long name ends in "…" and its count stays in place |
| RA17 | `STATION2` (long name) | Select it in Start Playback; look at Play | The selected name scrolls as a marquee; unselected rows end in "…"; Play shows "Play ", the cut name and " in <room>" with the room in full |
| RA18 | — | Type `100%` and 120 characters | `%` does not appear, the field stops at 100 characters, no error appears |
| RA19 | radio screen open | Rotate; Home and back | Name, filters, list and position kept |
| RA20 | a station not under "Recent" (its `uuid` from the catalogue), started by `curl` on a room | Rooms, Now Playing, "Play something", Settings → Sources | R18 and N21; in "Or pick a source" it is listed with kind "Radio"; under "Added from apps" (ST19) the stream tile and the added line; it does not enter "Recent" |
| RA21 | — | Select a station and a room, Play, Close at once | Rooms; the playback appears, or a failure notice shows there; nothing else appears later |
| RA22 | a station the hub cannot start (`n/a` when every one starts) | Play | Start Playback stays, the station stays selected, a temporary notice "Couldn't start <station>", no cause; not under "Recent" |

## ST. Settings

**Automated**: ST01–ST16 run as Maestro flows, one per row, in
[scripts/full-test/flows/settings/](../../scripts/full-test/flows/settings/):
`scripts/full-test/run.sh --device <serial> --tags settings` (gates, snapshot, Do Not Disturb and
teardown included; Maestro CLI in `~/.maestro`). Record its JUnit result per row in the report and
recheck failures by hand. The rows after ST16 stay manual. When a row below changes, change its flow too.

| # | Setup (`curl`) | Do | Expect |
|---|---|---|---|
| ST1 | — | Bottom bar → Settings | Hub row "Connected" + address; Rooms tab; each room's status line right |
| ST2 | — | Bottom bar → Sources | Settings on the Sources tab; Settings highlighted |
| ST3 | — | Groups tab → leave to Rooms → back | Reopens on Groups |
| ST4 | An idle room | Turn it off, check Rooms, turn it on | No dialog; `enabled:false` within a refresh; Rooms shows "Off"; back on |
| ST5 | `STREAM` on `SOLO` | Row reads "Playing · <STREAM>" in amber; turn off → "Keep playing"; again → "Turn off" | Keep: nothing changes. Turn off: room off, playback gone on Rooms. Turn it back on |
| ST6 | `STREAM` on `GROUP` | Turn `G1` off → "Turn off"; then on again | Plays on in `G2`: the route's `outputs` in `GET /routes` lists only `G2` (by ear if the user is listening). Back on: `G1` rejoins the same route id, `outputs` lists both (hub 0.1.25) |
| ST7 | `STREAM` on `GROUP` | Turn `GROUP` off → "Turn off"; then on again | Group dialog lists members; the playback stops (hub 0.1.25) |
| ST8 | `STREAM` on a room | Sources: row "Playing in <room>" in amber; flip off → "Keep playing" | Dialog "Turn off <STREAM>? / <STREAM> is playing in <room>. Turning it off stops playback there."; Keep: switch on, still playing |
| ST9 | `STREAM` on a room and on a group without that room | Flip off → "Turn off" | Dialog names both; playback gone; no "keeps playing" message. Turn it back on |
| ST10 | `PAUSEABLE` on a room, paused | Flip off | The dialog appears |
| ST11 | Nothing plays `STREAM` | Flip off, then on | One tap each, no dialog, no message |
| ST12 | `LINK` played, stopped, another `LINK` played | Sources tab | "Added from apps" lists the playing one: "Added today HH:mm · removed when it stops" in phone time |
| ST13 | A stopped runtime source: `POST /inputs` `{"inputId":"fulltest-tmp","displayName":"Full test temp","uri":"https://online.kissfm.ua/KissFM","autoRemove":false}` | Trash | Gone at once, no dialog; not in `GET /inputs` |
| ST14 | `LINK` playing | Trash → dialog → "Remove" | Dialog names the room; playback stops; row gone |
| ST15 | — | Extensions tab | Every extension of `GET /extensions` with its badge and connection line |
| ST16 | — | Flip a room switch and tap Rooms at once | The change lands on the hub. Put the room back |
| ST17 | **User**: TalkBack on | A switch row, the tabs, the hub row, a trash button, a dialog; on Now Playing of a run-time station the keep action, before and after using it | Each read once, with its state; no name read twice. "Keep this station, button"; "Kept" is spoken when it appears |
| ST18 | as R10 (`G1` off while `STREAM` plays on `GROUP`) | Settings → Rooms; then Groups → turn `GROUP` off → "Keep playing" | `G1` reads "Off"; the dialog says `STREAM` is playing on `G2` only. Turn `G1` back on |
| ST19 | `STATION` started by `curl` on a room, then another `STATION`, stopped | Sources tab | "Added from apps" lists the playing station with the stream tile and "Added today HH:mm · removed when it stops"; no kind in words on that row |
| ST20 | — | Look under the Hub row; tap "Play from other apps"; turn one room off and on; Back | The row reads "<n> of <m> rooms and groups offered"; the screen explains the share sheet, lists rooms, then groups with their members, each with a switch; the count follows; nothing changes on the hub. A switch that is on for a turned-off room looks like any other, can be changed, and its row says "Off · not offered while off" |
| ST21 | `KEEP` kept (N22), and any sources the hub already keeps | Sources tab | Every kept source is under "Kept on the hub", none under "From configuration"; each with a switch and a trash |
| ST22 | `KEEP` stopped | Turn its switch off, then on | As a configured source; `enabled` follows on the hub |
| ST23 | `KEEP` started by `curl -X POST $HUB/api/v2/routes` with its input id on `SOLO` | Tap its trash → "Keep playing"; stop the route; trash again → "Remove". Do this after S22 | First dialog names `SOLO`; "Keep playing" changes nothing. Second names no room and offers "Cancel"; after "Remove" the row leaves and `GET /inputs` no longer lists it, while "Recent" still does |
| ST24 | `NOPLAY` made | Sources tab | Under "Added from apps", "The hub can't play this right now". Then delete it |
| ST25 | **User**, only with their yes for this row: it changes the hub's configuration and restarts the hub, which stops everything that plays. A kept station selected in Start Playback, and one that is also under "Recent" | Turn the radio extension off and restart the hub; later turn it on and restart | The station stays selected, "Radio isn't running on the hub", Play off, without reopening; Settings says the same. Reopened, Start Playback has no "Recent" or "Find a radio station", and the station under "Recent" is in the source list with the reason. After the second restart it is still kept, can be chosen and starts, with no search |

## SH. Sharing

Links shared from another app. A direct share starts playback on the real hub: agree the test room
and group with the user first, and ask before a step that starts on a busy room.

The SoundCloud and YouTube apps may not be installed, so send a share as they do:

```bash
# To Sonora itself:
adb shell am start -a android.intent.action.SEND -t text/plain \
  --es android.intent.extra.TEXT "'Flickermood by Forss https://soundcloud.com/forss/flickermood'" \
  -n sonora.multiroom.mobile/.android.MainActivity
# A direct share also needs --es android.intent.extra.shortcut.ID "'<id>'" (the inner quotes keep
# the id one argument on the phone's shell); read the ids with
adb shell dumpsys shortcut | grep -A3 sonora.multiroom.mobile
```

Check the real share sheet (SH5, SH7) with the phone's own browser: Share on a SoundCloud page
link. Where the phone refuses `input tap`, the user taps.

| # | Setup (`curl`) | Do | Expect |
|---|---|---|---|
| SH1 | app closed | Share `SHARE` to Sonora | Start Playback with only the link in the field, no source and no target. S2–S7 cover playing from here |
| SH2 | — | Share `…see https://youtu.be/abc).` to Sonora; then plain words | The field holds `https://youtu.be/abc`; then the words, with "Enter a web address (https://…)" |
| SH3 | app closed | SH1 again, then Close | Back in the app that shared (from adb: the launcher or the app before) |
| SH4 | Sonora open on Settings | Share to Sonora | Start Playback on top; Close returns to Settings |
| SH5 | — | Open the share sheet from the browser | Sonora and the turned-on rooms and groups appear, each with the app icon. Note how many the phone shows |
| SH6 | no Sonora task (Back out, remove from Recents); `SOLO` idle | Direct share `SHARE` to `SOLO` | Sonora opens on Rooms with a "Starting…" card for `SOLO`; within 5 s it becomes the room's playing card, with no frame showing both or neither (`screencap` loop) |
| SH7 | `GROUP` idle | Direct share to `GROUP` | The same, the card naming the group |
| SH8 | `STREAM` on `SOLO` | Direct share to `SOLO`, then Close; ten times | Each time Start Playback with the link and `SOLO` selected and the "will stop" line; `GET /routes` unchanged after all ten |
| SH9 | `STREAM` on `GROUP`; then `STREAM` on `G1` alone | Direct share to `G1`; then to `GROUP` | Both open Start Playback filled in; nothing starts |
| SH10 | `SOLO` idle | Direct share `SLOWLINK` to `SOLO` | "Starting…" card for ~10 s, then Start Playback with the link, the room and the refusal message |
| SH11 | R19 running | Open Start Playback again | "Starting link in <room>…" with link and room locked; Play disabled |
| SH12 | — | "Play from other apps": leave on only `SOLO` and `GROUP` | The row shows "2 of <m> rooms and groups offered"; the share sheet offers only those two. Restart the app: the choice is kept. Turn everything back on: all offered again |
| SH13 | — | Settings → Rooms: turn `SOLO` off, then on; then the same for `GROUP` on the Groups tab | It leaves the share sheet and comes back with its name; on "Play from other apps" its switch stays on and the count does not change; no other target moves |
| SH14 | `SOLO` and `GROUP` idle | Direct share to `SOLO`, then at once to `GROUP` | The second waits until the first start has finished; never two starts at once |
| SH15 | — | Long-press the Sonora icon on the launcher, tap `SOLO` | Start Playback with `SOLO` selected and an empty link |
| SH16 | after SH6 (the share was the task's first intent); stop the route | Back until Sonora closes, open from Recents. Again after `am kill sonora.multiroom.mobile` with Sonora in the background | Rooms; nothing starts again (`GET /routes` shows no new route) |
| SH17 | — | SH1, then rotate the phone on Start Playback | The link stays in the field; the screen does not reset |
| SH18 | proxy of the LU section in `pass`, set as the hub address; open Sonora so it publishes the targets (the ids now carry the proxy's address); then close it | `freeze`, direct share to `SOLO`; afterwards `pass`, restore the hub address, stop the proxy | Nothing starts; after ~5 s Start Playback filled in with the link and `SOLO`, showing the hub as unreachable (it may first show the last state until the session notices: record what is seen); the share sheet still lists the targets |
| SH19 | Start Playback open; `SOLO` idle | Direct share `SLOWLINK` to `SOLO` from the browser | Rooms with the card; after ~10 s Start Playback with that link, the room and the refusal. No stale "Starting…" line on the earlier screen and no notice |
| SH20 | `SOLO` idle | Direct share `SLOWLINK`; Home as soon as the card appears; return after 15 s | Rooms with the usual failure notice, not a Start Playback; no start was repeated |

## LU. Live updates

The app keeps one event stream open and reads the whole state only after connecting and after its
own actions. Rows LU4–LU10 need the proxy: run
`python scripts/hub-proxy.py --hub $HUB --port 8081` on the PC, set the app's hub address to
`<PC address>:8081`, and type its commands (`pass`, `404`, `503`, `freeze`, `drop`) on its input.
It logs the time, method, path and status of every request. The PC's firewall must let the phone
reach port 8081: ask the user before changing it. After the section, type `pass`, set the hub
address back to `$HUB` and stop the proxy. Keep volumes at 1–3.

| # | Setup (`curl`) | Do | Expect |
|---|---|---|---|
| LU1 | Rooms open, a test room and group | Start, pause, resume and stop a route; change a room's volume and a group member's; mute a room; master mute on and off | Each shows on the open screen within ~1 s (time with a `screencap` loop) |
| LU2 | Settings open, then Start Playback open | Turn a room, a group and a source off and on; add, rename and remove a runtime source | The screen follows each within ~1 s |
| LU3 | `STREAM` on `SOLO` | `POST /routes` a second source into `SOLO` with `joinMode: "MIX"`; open either card, mute and unmute the room there, go back; then Stop one card, then the other | One card per playback, both for `SOLO`, in the same order before and after each action; `muted` follows on the hub; each Stop ends only its own playback |
| LU4 | Proxy `pass` | Leave Rooms open and the house quiet for 10 minutes; then move between Rooms, Now Playing, Start Playback and Settings | One open `/api/v2/events` and no other request while quiet (a station started less than 30 s before causes one read). Moving between screens opens no new stream |
| LU5 | Proxy `pass` | Home; wait 1 minute; change something by `curl`; return | The stream closes within 5 s of leaving (the proxy logs that only when it next writes: watch the phone's connection to port 8081 in `netstat` on the PC) and nothing is requested while away; the current state within 2 s of returning |
| LU6 | Proxy `pass` | `freeze`; after 15 s `pass` | Banner and disabled controls within 10 s; live data within 6 s of `pass`, with no action on the phone |
| LU7 | Proxy `pass` | `drop` | A new stream opens; no banner |
| LU8 | Proxy `404` | `am force-stop`, reopen; change something by `curl`; Stop a playback and change a volume in the app | No message; a read about every 2.5 s; changes show within ~3 s; Stop and volume work |
| LU9 | Proxy `503`, then `am force-stop` and reopen | Wait 40 s; `pass`; wait 30 s | The app polls and asks for the stream again 30 s after each refusal; after `pass` it takes it and the 2.5 s reads stop |
| LU10 | Proxy `pass`, `RADIO` or not | Keep the Extensions tab open for 30 s, then another tab | `GET /api/v2/extensions` about every 2.5 s, only while the tab is open |
| LU11 | a station not under "Recent" | Start it from the app and keep the house quiet for 40 s | It is under "Recent" although nothing else changed on the hub |

## X. Connection loss

| # | Do | Expect |
|---|---|---|
| X1 | **User**: cut the phone's Wi-Fi on Rooms, wait 15 s, restore | Within 10 s "Can't reach the hub · showing last known state", controls disabled; live again within ~6 s of restoring. adb may need re-pairing |
| X2 | **User**: the same (the banner may take up to 10 s) on Now Playing with the move sheet open, on Start Playback with selections, and on Settings | Sheet's Move disabled; selections kept and Play disabled; Settings "Not connected", switches and trash disabled, "Test connection" still answers. All re-enable after restoring |
| X3 | as R13. **User**: cut the phone's Wi-Fi on Rooms | The card dims and the long name stands still at its start ending in "…"; it scrolls again once the network is back |
| X4 | `STREAM` on `SOLO`. **User**: open Change source… on it, then cut the phone's Wi-Fi | Stale banner, Play disabled, the card and selection kept; on Now Playing every button, Change source… included, is disabled. All re-enable after restoring |
| X5 | `RADIO`. **User**: block the hub's internet access (or `n/a`); then cut the phone's Wi-Fi on the radio screen and type a name; then scroll to the end of the list offline | With the hub's internet cut: "The station catalogue isn't answering" with Retry within ~6 s, never "Can't reach the hub"; Retry after restoring loads the list. With the Wi-Fi cut: never the catalogue message, the stale banner, rows kept; after reconnecting the typed name's list (or the next page) loads by itself, once |

Never stop the hub for these checks unless the user offers to: it stops every playback in the home.

## T. Teardown

1. Stop every route the run started (`DELETE /routes/{id}`), **before** touching volumes. Restore
   renamed inputs with `PUT /inputs/{id}/display-name` `{"displayName": null}`. Remove the sources the run
   kept (`KEEP`, `KEEP2`) and `fulltest-noplay` with `DELETE /inputs/{id}`; touch no other kept source.
2. Turn every switch on "Play from other apps" back to how the run found it (note it before
   SH12), and check the hub address is `$HUB` again after SH18. Restore every output's volume and
   mute, master mute, and every output, group and input's on/off
   to the P4 snapshot. Diff a fresh snapshot against it; only runtime inputs the hub has since
   removed may differ.
3. Restore the screen timeout and the Do Not Disturb mode (`zen_mode` from P3; 0 =
   `cmd notification set_dnd off`). Leave the build under test installed unless the user asks otherwise.

## Report

Write `docs/testing/runs/YYYY-MM-DD.md` (add `-2` for a second run that day), give the user its
summary, and commit it on the current branch as a commit of its own (if that branch is already
merged, on a new `docs/…` branch from an up-to-date `main` instead), e.g.
`docs(testing): record the full app test of <version> on <device>`, with no other changes in it.
Do not push unless asked. Reports are kept: the next run compares its test count (P1) and results
with the last one.

```markdown
# Full app test YYYY-MM-DD

**Build**: <version>, <CI build n | local debug>, commit <sha> · **Device**: <model>, <how driven>
**Hub**: API <version> · contract unchanged | changed (P2) · **Script**: last updated <date>
**Fixture**: GROUP = …, SOLO = …, STREAM = …, …
**Hub before / after**: volumes …, off items …; restored: yes | exceptions

Status: ✅ passed · ❌ failed · n/a not checkable (say why)

| # | Status | Evidence |
|---|---|---|
| P1 | ✅ | exit 0, 604 host tests |
| … | | |

## Issues found
App defects first (with the row, steps and screenshot path), then hub observations.
```

Each defect is a candidate for `docs/backlog/` (or a fix on the current branch if the user says so).
Hub-side findings belong in the `multiroom-ai` backlog: list them for the user, do not file them.

## Keeping this script current

A feature is not finished until this script covers what it delivered (Constitution, "Development
Workflow & Quality Gates"). In the feature's branch, before its pull request:

- **Add** rows for every user-visible behaviour in the feature's `quickstart.md` §2, in the section
  of the screen they belong to (a new screen gets a new section).
- **Change** rows whose expectation the feature changes, and **delete** rows for behaviour it
  removes. The old feature's quickstart stays as history; this script describes the app as it is.
- Row IDs (`R4`, `ST5`) belong to this script and are cited by run reports and Maestro flows: never
  renumber them. A new row takes the next free number in its section; a deleted row leaves a gap.
- Do not cite feature numbers, spec IDs or a feature's `verification.md`: specs are archived and
  renumbered, so such references go stale. Say why a row exists in the row itself; `git log` on this
  file tells which change added it.
- Update the fixture when a row needs a new kind of source, room or link.
- Update the header line: version covered, hub API, date.
- When a hub upgrade changes behaviour (AGENTS.md "API"), update the affected rows in the same
  change that records the new API version.
