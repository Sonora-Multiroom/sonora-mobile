# sonora-mobile

Mobile remote control for the **Multiroom Audio Hub**, a Java/Spring Boot server on the home LAN
that routes audio from inputs (internet streams, files, line-in, SoundCloud/YouTube links) to
outputs (speakers) and groups of outputs. The app talks only to the hub's REST API v2, plus one
named exception: the radio extension's read-only requests (see "API").

The hub lives in another repository (`multiroom-ai`) that is **not reachable from cloud sessions**,
and neither is the hub itself (`http://multiroom.lan:8080`). Everything you need from it is in this
repo: [api/openapi.json](api/openapi.json) and this file.

## Decisions (made 2026-10-01, do not revisit without asking)

- **Kotlin Multiplatform + Compose Multiplatform**, UI shared in `commonMain`.
- **Android first.** Keep an iOS target in the project but do not build it; iOS builds will come
  later on a GitHub Actions macOS runner. Nothing Android-only goes in `commonMain`.
- **No backend changes from this repo.** If the API lacks something, note it under
  "Hub gaps" below and work around it.
- Package / applicationId: `sonora.multiroom.mobile`, after the product name Sonora Multiroom
  (renamed from `ai.sonora.mobile` on 2026-10-03; change only if the user asks).

## Project layout (target)

Standard JetBrains KMP wizard layout:

```
settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml, gradlew
api/openapi.json                       # hub contract, input to code generation
composeApp/
  src/commonMain/kotlin/               # theme, API client wrapper, repository, screens
    .../ui/session/                    # state shared by screens: HubSession (the one reader of the
                                       #   hub: follows the event stream and polls as a fallback,
                                       #   acquire/release per visible screen), VolumeDragController,
                                       #   AppMessages, SettingsActions (switch and removal requests
                                       #   that outlive the screen), SettingsNavigator (selected
                                       #   Settings tab). Screens never read the hub's state in a loop
                                       #   of their own (extensions excepted, see "Endpoints").
                                       #   Radio (MOB-009): RadioAvailability (does the hub offer
                                       #   radio, asked when Start Playback opens), StationPicker
                                       #   (hands a chosen station back), RecentStationTracker
                                       #   (a station listened to for 30 s becomes "recent",
                                       #   whether started from the radio screen or a source
                                       #   list), StationKeeper (MOB-012: "Keep station"
                                       #   requests that outlive Now Playing).
                                       #   Sharing (MOB-011): ShareCoordinator (acts on what another
                                       #   app shares; never holds the session), ShareTargetSync
                                       #   (publishes the share sheet's rooms and groups),
                                       #   AppCommands (navigation asked for outside a screen),
                                       #   SharedDrafts (what a share puts into Start Playback),
                                       #   ShareUse (a share target was used).
    .../ui/sharetargets/               # "Play from other apps": which rooms and groups the share
                                       #   sheet offers
    .../ui/radio/                      # the radio screen: search by name, filter chips and sheets,
                                       #   recent stations, RadioViewModel, FilterSheet
  src/commonMain/composeResources/font # sora.ttf, dm_sans.ttf (already committed, variable fonts)
  src/commonTest/kotlin/
  src/androidMain/                     # platform drivers only (HTTP engine, storage path)
  src/iosMain/                         # stub
androidApp/                            # MainActivity, AndroidManifest, network_security_config
iosApp/                                # Xcode project stub (not built)
design/screens/*.dc.html               # design source, see "Design"
docs/licenses/                         # OFL licences for the bundled fonts
docs/backlog/                          # proposed features not yet specified, see "Backlog"
docs/hub-api-history.md                # what each hub API version changed, see "API"
docs/testing/full-app-test.md          # full on-device regression script, see "Full app test"
```

Use the current stable versions of Kotlin, Compose Multiplatform, AGP and Ktor; look them up, do
not rely on memory. The cloud environment provides JDK 17+ and the Android SDK via `ANDROID_HOME`.

## Commands

```bash
./gradlew :androidApp:assembleDebug         # build the Android APK
./gradlew :composeApp:testAndroidHostTest   # Android host tests
./gradlew :composeApp:allTests              # all KMP tests (iOS targets skipped on Linux)
./gradlew refreshOpenApi                    # local only: re-fetch api/openapi.json from the hub's
                                            #   /api-docs (-PhubUrl=http://host:port to override)
```

There is no emulator and no hub in the cloud. Verification here = the build passes and unit tests
pass. The user installs the APK and tries it against the real hub locally; record the results in
`specs/NNN-*/verification.md` and link it from the pull request.

## Full app test

When the user asks for a "full app test" (or a regression run, or to test the whole app), follow
[docs/testing/full-app-test.md](docs/testing/full-app-test.md) from a local session. Use it for the
whole app; a feature's `quickstart.md` covers only that feature. Each run's report goes to
`docs/testing/runs/` and is committed on its own on the current branch, or on a new `docs/…`
branch from `main` if the current branch is already merged (not pushed unless asked).

A feature is not finished until the script covers what it delivered: the constitution
("Development Workflow & Quality Gates", since 1.4.0) makes updating it a gate before the feature's
pull request and the last task of every `tasks.md`. How to update it: "Keeping this script
current" in the script.

## On-device verification (local sessions)

A local session (Windows, Git Bash) can reach the hub and the user's phone, so it can run most of
the `quickstart.md` §2 checks itself instead of handing them all to the user.

**Before running Gradle locally**
- Set `ANDROID_HOME="$LOCALAPPDATA/Android/Sdk"`; Gradle does not find the SDK otherwise.
- Read Gradle's own exit code (`./gradlew … > log; echo $?`). A pipe through `tail` or `grep -v`
  reports the exit code of the last command, which has hidden a failed build before.

**The phone** (wireless debugging)
- `adb` is `$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe`, not on `PATH`. Other devices may be
  paired, so pass `-s <serial>` from `adb devices -l` (match on `model:`, the wireless serial can
  change after re-pairing); never act on a device the user did not name, and ask when unsure.
- Export `MSYS_NO_PATHCONV=1`, or Git Bash rewrites `/sdcard/…` into a Windows path.
- Check the lock before the first step (`dumpsys window | grep isKeyguardShowing`). A locked phone
  cannot be unlocked over adb: ask the user to unlock it with the question tool (AskUserQuestion in
  Claude Code), so the run waits for their answer, and continue once they confirm.
- Keep it awake for the run with a long screen timeout: save `settings get system
  screen_off_timeout`, set `settings put system screen_off_timeout 1800000`, and restore the saved
  value at the end. `svc power stayon true` does not help on battery: it only applies while the
  phone is charging. Between steps the adb taps reset the timeout anyway; long pauses let it lock.
- Before driving the phone with `input`, turn on Do Not Disturb (save `settings get global
  zen_mode`, then `cmd notification set_dnd none`; restore at the end) and check before every tap,
  swipe, key or text that Sonora is the foreground app (`dumpsys activity activities | grep
  topResumedActivity`). On 2026-10-16 a notification dropped over the app, a tap opened a
  messaging app, and the next keystrokes were typed into the user's chat.
- The Pixel 5 accepts `input tap`; the POCO refuses it unless "USB debugging (Security
  settings)" is on, so on the POCO the user taps.
- Layout checks need a phone-width screen: on a tablet (the Lenovo TB331FC is ~800 dp wide) a
  64-character source name fits one Rooms card line and nothing overflows. Use a phone; `wm size`
  on a tablet gives a screen too short to read (restore with `wm size reset`).
- The notification shade shows the user's private notifications in a `screencap`. To test what
  happens while it is down, check `dumpsys window | grep mCurrentFocus` (`NotificationShade`)
  instead of capturing it, and never keep or quote such a frame.
- Read the screen with `uiautomator dump` (text, content descriptions, bounds) and
  `exec-out screencap -p`. A dump takes ~2.5 s, so never time anything with it; for timings
  ("Now Playing within ~3 s") capture `screencap` in a loop with timestamps and read the frames.
- Checks that cut the phone's Wi-Fi also cut wireless adb: the user runs them, and adb may need
  re-pairing afterwards.
- Find out which build is installed (`dumpsys package sonora.multiroom.mobile | grep versionName`;
  CI builds carry `+<build>`) and map it to a commit with `gh run list`. A local debug APK installs
  over a CI one (`adb install -r`).

**The hub is the user's real system**: test playback plays on speakers in their home.
- Before the first start, note every output's volume and set them all to 1. At the end, stop the
  test routes **first**, then restore the volumes, so nothing plays loud.
- Starting on a busy room replaces what the user was listening to; say so before starting.
- Turning an output or input off for a check: turn it back on afterwards.
- Python on Windows prints `\r\n`; strip `\r` before putting printed IDs into URLs. Its console
  encoding is cp1251, so printing hub names or screen dumps with emoji fails: call
  `sys.stdout.reconfigure(encoding="utf-8")` in the script (`PYTHONIOENCODING` is ignored under
  `python -I`).
- Use `curl` against `/api/v2` to set up states (a group playing, every room busy) and to confirm
  what the app shows.

**Known hub behaviour seen during testing (2026-10-04, API 0.1.21)**
- A failed start (422) still stops the playback it would have replaced.
- Not every configured stream works: DJ FM did not answer, and Lounge FM sat in STARTING and was
  then dropped. KissFM, KissFM 2.0 Deep, Kraina FM and Radio NV started reliably. Retry with a
  known-good source before calling a failure an app bug.
- Links: `soundcloud.com/forss/flickermood` starts in ~2 s (a 3-minute track, after which the hub
  removes its runtime input); `https://example.com/` is refused at once;
  `http://10.255.255.1/stream.mp3` is refused after ~10 s, which is useful for "answer arrives
  after the screen closed" checks. No link was found that takes the full 30 s timeout.
- `PUT /api/v2/inputs/{id}/display-name` (API 0.1.28) refuses a name over 64 characters with 400.
  An em dash or any non-ASCII character typed into a Git Bash `curl -d` also gives 400 ("Invalid
  UTF-8", the shell passes cp1252): write the JSON with the Write tool and send it with
  `--data-binary @file`.

Record the build (CI build number and commit), the device and each row's evidence in
`verification.md`; issues found go under "Issues found", hub-side ones as observations.

## API

- [api/openapi.json](api/openapi.json) was fetched from the production hub on 2026-12-13
  (API version **0.1.38**, the hub's live version that day; the app builds green against it);
  refresh it with `./gradlew refreshOpenApi` from a local session. The hub removed REST v1 in
  0.1.24.
- **Use only `/api/v2/**`**, with one exception (constitution 1.6.0, Principle I; decided
  2026-11-16, MOB-009, [specs/009-radio-stations](specs/009-radio-stations/)): the
  app may call the radio extension's read-only requests under `/api/radio/**` (RADIO-002, in the
  contract since API 0.1.34, operations tagged `Radio`; used since 0.9.0-alpha). Radio is optional: offer it only while
  `GET /api/v2/extensions` lists the extension `radio` as `ACTIVE`, and work fully without it. The
  contract's other extension paths (`/api/tts/*`) stay out of bounds; another namespace needs a
  constitution amendment.
- **Follow the hub's event stream, don't poll** (constitution 1.7.1, Principle V; HUB-046, API
  0.1.38; MOB-010, [specs/010-hub-event-stream](specs/010-hub-event-stream/)). In the foreground
  keep `GET /api/v2/events` open: it has no request timeout, and 10 s of silence means a lost hub.
  Nothing is replayed, so read the whole state after every connect. Poll every ~2.5 s only while the
  hub cannot offer the stream, or its messages do not arrive (the request is answered but no first
  message comes within 3 s), and try the stream again later; in the background keep no connection and
  make no requests.
- The three requests that write the hub's store (keep, turn a source on or off, remove one) wait
  6 s for the answer, because the hub gives a store write up to 5 s.
- What each API version changed, and what the app did about it, is in
  [docs/hub-api-history.md](docs/hub-api-history.md). Add an entry there when the contract is
  refreshed; keep only present-tense rules in this file.
- The app never sends a `joinMode` or a `chime` on a start.
- A refusal answers 409 with `ErrorResponse.reason`, and a link the hub cannot resolve 422 with
  one. The app has a message of its own for each 409 reason a start or a move can get, and for each
  422 reason a link start can get (the constants in `RefusalReason`, the copy in `ui/Messages.kt`);
  the "turned off" ones also refresh, as do `STOPPED_BY_COMMAND` and `ROUTE_ENDED` on a start. It
  retries only a move refused as `ROUTE_CHANGING_OUTPUTS`, once after 1 s (it clears by itself while
  a room rejoins a group route). An unknown reason gets the generic message, never the hub's
  `detail`. A station keeps "Couldn't start <station>" for the link reasons, and a source picked
  from the list gets the generic message for them
  ([backlog](docs/backlog/source-start-link-reasons.md)).
- Generate a Kotlin multiplatform client (Ktor + kotlinx.serialization) from it at build time,
  e.g. OpenAPI Generator `kotlin` with `library=multiplatform`. Do not commit generated code. Wrap
  it behind a small hand-written repository interface so screens never touch generated types.
- No authentication. Plain HTTP on the LAN. Base URL comes from the user (see Settings).
- Errors on v2 are RFC 7807 problem details.

### Endpoints per screen

| Screen | Calls |
|---|---|
| Every screen (MOB-010) | `GET /api/v2/events?clientId=…`: one stream, owned by `HubSession`, while a screen is visible. The `clientId` is random, made once per install and kept out of backups. The Rooms reads below are made after every connect, after the app's own actions, and every 2.5 s only while there is no stream |
| Rooms | `GET /api/v2/outputs`, `/groups`, `/routes`, `/inputs`, `GET/PUT /api/v2/master-mute`. Outputs, groups and inputs are requested with `includeDisabled=true`; the hub omits disabled ones by default, and Rooms must show them as "Off" |
| Volume / mute | `PUT /api/v2/outputs/{id}/volume` `{volume}`, `.../mute` `{muted}`; group mute under `/groups/{id}/mute`. Group volume = per-member output PUTs (see Hub gaps) |
| Stop | `DELETE /api/v2/routes/{routeId}` |
| Pause / resume | `PUT /api/v2/routes/{routeId}/pause` `{paused}`, **only when `RouteResponse.pauseable`** |
| Start playback (link) | `POST /api/v2/play` `{uri, targetId, targetType, displayName?, volume?}` |
| Start playback (configured source) | `POST /api/v2/routes` `{inputId, targetId, targetType}` |
| Move to room | `POST /api/v2/routes/{routeId}/transfer` `{targetId, targetType}`, only when `transferable` and the route is Playing (never while Paused: the hub's behaviour is unchecked). Since API 0.1.22 the response is the same route with the same `routeId`; before 0.1.22 it was a new route. Follow the returned id either way |
| Now Playing (MOB-012) | `PUT /api/v2/inputs/{id}/persistent` ("Keep station", no body) |
| Radio (MOB-009) | `GET /api/radio/stations` (search, 50 per page, never past offset 10,000), `/countries`, `/languages`, `/tags`: the four read-only radio requests, on a 6 s client because the hub bounds them at 5 s. A station is started by `POST /api/v2/play` with the station's `radiobrowser://<uuid>` address. Never `GET /api/radio/stations/{uuid}` |
| Share from another app (MOB-011) | A direct share to an idle room or group: the Rooms reads, then `POST /api/v2/play`. A share to the app itself and a launcher entry only open Start Playback |
| Play from other apps (MOB-011) | None of its own: it lists what the Rooms reads returned, and the choice stays on the phone |
| Settings | `PUT /api/v2/{outputs,groups,inputs}/{id}/enabled` `{enabled}`, `DELETE /api/v2/inputs/{id}` (run-time and kept sources), `GET /api/v2/extensions` (every 2.5 s while the Extensions tab is open, because the stream does not carry extension states, and when Start Playback opens, to know whether the hub offers radio), `GET /api/v2/outputs?includeDisabled=true` (the "Test connection" check of a drafted hub address) |

`targetType` is `SINGLE_OUTPUT` or `OUTPUT_GROUP`.

### Domain rules the UI depends on

- Start Playback never sends a start for a source that already plays on the chosen target (the
  addressed room or group): Play is disabled with "<source> is already playing in <target>".
- Since 0.1.21 an output may carry **several routes** (mixed sources, announcements). Rooms
  shows a card for each, so such a room appears twice. Where one playback has to stand for a room
  (the move sheet's notes) it is the one that started first (`inStartOrder` in
  `domain/HubChange.kt`, so a re-read and the stream agree), see
  [docs/backlog/rooms-with-several-playbacks.md](docs/backlog/rooms-with-several-playbacks.md); only
  Start Playback reads them all. A route's `targetId` names only what was addressed, so to find
  "what plays on output X" read the route's `outputs` first (since API 0.1.22); without it, check
  both single-output routes on X and group routes whose group contains X. One function decides
  this for every screen (`occupiedRooms` in `domain/PlaybackRules.kt`).
- `enabled = false` on an output/group/input means "cannot start new playback"; show it as "Off".
  Turning one off also stops what plays on or from it: a source stops every route playing it
  (paused ones too), and an auto-remove source is then removed; a group stops the routes addressed
  to it; a room leaves group playback, which plays on in its other rooms. Turning a room back on
  puts it back into every live group route of an enabled group containing it, under the same
  route id.
- Master mute is a layer above each output's own mute: it never changes an output's `muted`, and
  turning it off restores each output's own mute.
- `OutputResponse.available = false` means hardware not connected.
- An input's `origin` says where it comes from: `CONFIGURATION`, `STORED` (kept: the hub saves it,
  so it survives a restart) or `RUNTIME` (links played, DLNA). Only run-time and kept ones can be
  removed. The old `source` field (`STATIC`/`EPHEMERAL`) is read only for a hub that sends neither
  `origin` nor `playable`; it calls a kept source `STATIC`.
- `playable = false` means the hub cannot play the source now; show why in the app's own words,
  never `unplayableReason`. For a kept source the hub decides this once per run.
- There is **no "kind" field** on inputs (stream / line-in / file). Infer it from `uri`
  (`http(s)` → stream, `file:` or a path → file, otherwise line-in) and keep that in one function.
- The hub does not persist routes: after a hub restart nothing plays. To test recovery from an
  outage with playback intact, cut the phone's network instead of restarting the hub.
- There is **no track metadata or artwork** and **no playback position**. Never draw a progress
  bar; the only sliders are volume.

### Hub gaps (known, not fixable here)

- The event stream reports a route only once it plays, so another client's start shows no
  "Starting…" card while the app follows the stream (MOB-010).
- The event stream does not carry extension states or which of a room's playbacks is its main one,
  and replays nothing: read extension states with `GET /api/v2/extensions` (see "API").
- No input kind field (see above).
- No mDNS announcement of the REST API: the hub address is a manual setting.
- A failed station start gives no reason (only that it did not start), and whether a station's stream is HLS is not known to the app; the notice says only "Couldn't start <station>".
- No group volume: `GroupResponse` has no `volume`, and `PUT /api/v2/groups/{id}/volume` sets every
  member to the same absolute value, destroying the balance between rooms. **Never call it.** A
  group pill shows the loudest member; dragging scales each member by new/old loudest (rounded,
  clamped 0–100) via `PUT /api/v2/outputs/{id}/volume`, throttled; if all members are 0, each is
  set to the new value.
- No rooms in a playback's answer: `RouteResponse` names only the group it was addressed to, so a
  group route playing on fewer rooms than its group has (a member turned off) is still counted on
  every member (MOB-004). **Closed in API 0.1.22** by `RouteResponse.outputs`, which the app
  uses since 0.6.0-alpha; a route without it falls back to the group's known members.

## Design

Source of truth: Claude Design canvas https://claude.ai/artifact/R7e4yABDYUuytc64XxNNKK
(read it with the Artifact tool if available). Offline copies: [design/screens/](design/screens/)
— each `.dc.html` is one 390×844 phone screen; the inline styles hold exact sizes and colours, the
`<script>` block holds the sample data and interaction.

Screens: `Main` (Rooms), `NowPlaying`, `StartPlayback`, `Transfer` (Move to room bottom sheet),
`Settings` (tabs Rooms / Groups / Sources / Extensions).

Tokens:

| Token | Value | Use |
|---|---|---|
| background | `#0E0F12` | screen |
| surface | `#17191E` | cards, sheets |
| surfaceRaised | `#22252B` | pill track, icon tiles |
| outline | `#2C3038` | inactive switch, borders |
| text | `#F2F1EE` | primary text |
| textMuted | `#9A9DA6` | secondary text |
| accent | `#F2A541` | primary actions, active state |
| onAccent | `#1A1206` | text/icons on accent |
| accentContainer | `#4A3412` | volume pill fill |
| selected | `#1F1A12` bg, `#6B4C1F` outline | selected rows |
| warning text | `#F2D3A4` | "will stop" notes |
| kind: stream | `#3A2A12` / `#F2A541` | source tile bg / icon |
| kind: line-in | `#12302E` / `#5FD3C4` | |
| kind: file | `#261F3A` / `#B49CFF` | |
| kind: link | `#3A1E14` / `#FF8A5B` | |

Type: **Sora** for titles (30 sp screen titles, 17 sp card titles), **DM Sans** for everything
else (16/15/14/13/12 sp). Radii: cards 22, tiles 12–14, pills fully rounded. Touch targets ≥ 44 dp.

Agreed details — keep them:
- A source name too long for its line scrolls as a marquee on the Rooms card and the Now Playing
  title (two lines first there); it stands still when stale, unfocused or with animations off.
  Everywhere else names end in "…".
- Volume is a **pill**: a 44 dp rounded bar that fills with `accentContainer`, speaker icon left,
  percentage right. It must never look like a progress bar.
- Non-pauseable routes show **Stop** only. A live stream = not pauseable + `http(s)` input address
  (any origin, decided in one function). Now Playing adds the line "Live streams can't be paused";
  Rooms cards show the status "Live stream". Non-stream sources (e.g. line-in) are never labelled
  live.
- A radio station is the kind **"Radio"** (an input whose address is `radiobrowser://…`), drawn like a stream; it is live and cannot be paused. Start Playback's Play button reads "Play <station> in <room>" with the station name in full; a chosen station is shown with a marquee name.
- Now Playing offers **"Keep station"** on the art panel for a run-time station that no configured
  or kept source carries, and shows "Kept" only once the hub's state does. Removal stays in Settings,
  where removing a kept source always asks.
- The transfer action is labelled **"Move to room…"**.
- The change-source action is labelled **"Change source…"**; it opens Start Playback for the
  playback's own room or group, with no target picker.
- Starting playback on a busy target shows what will stop ("Radio Paradise will stop in Bedroom").
  A share from another app never replaces what plays: it starts at once only on an idle target.
- A start the hub has not answered yet shows on Rooms as a **"Starting…" card**, whatever started
  it (MOB-011), and no other start is sent meanwhile.
- Settings has a **"Play from other apps"** row under the Hub row; its screen has one switch per room
  and group for what the share sheet offers (Android 10 and later).

## Workflow

Specs are written **locally** (where the hub and the `multiroom-ai` source are reachable) with
Spec Kit: `/speckit-specify` → `/speckit-clarify` → `/speckit-plan` → `/speckit-tasks`, committed on
a feature branch `NNN-short-name` and pushed. **Cloud sessions implement**: check out that branch,
run `/speckit-implement`, keep commits on the same branch. If a task turns out to need a decision
the spec does not cover, stop and ask rather than inventing behaviour. Commit messages, pull
requests and merges follow [CONTRIBUTING.md](CONTRIBUTING.md).

**Small changes** (a copy fix, a one-file bug fix) may take the **tinyspec** path instead:
`/speckit-tinyspec-classify` → `/speckit-tinyspec-tinyspec` → `/speckit-tinyspec-implement`, one
committed file `specs/tiny/<name>.md` on a branch `tiny/<short-name>`. The constitution
("Development Workflow & Quality Gates", since 1.5.0) says when it is allowed (no new screen, hub
call or dependency, about five files or fewer, one user story) and what the file must still carry:
a Constitution Check, test-first tasks for logic, the build-and-tests gate, and, for a
user-visible change, a full app test update and an on-device check recorded in the tinyspec. When
unsure, use the full workflow.

**Bump the app version first.** The first commit when starting to implement feature `NNN` sets, in
[gradle.properties](gradle.properties), `sonora.versionName=0.N.0-alpha` (N = the feature number
without leading zeros, e.g. `002-…` → `0.2.0-alpha`) and `sonora.versionCode=N`, so each feature's
APK installs over the previous one and the Settings footer shows which feature a tester is on. Keep
the `-alpha` suffix until the user says otherwise. A tinyspec has no feature number: its first
commit raises the patch version of the current feature (`0.N.P-alpha` → `0.N.(P+1)-alpha`, e.g.
`0.5.0-alpha` → `0.5.1-alpha`) and keeps `sonora.versionCode=N`. Android installs an APK over one
with the same `versionCode`, and the next feature's `versionCode` still rises.

Spec Kit tooling (`.specify/` except `memory/`, and `.claude/skills/speckit-*`) is **not committed**
and is generated per machine: PowerShell scripts locally, sh scripts in the cloud. In cloud sessions
the SessionStart hook [scripts/cloud-speckit-init.sh](scripts/cloud-speckit-init.sh) runs
`specify init --script sh` (pinned CLI v1.0.12, installed by the environment's setup script,
whose reference copy is [scripts/cloud-setup.sh](scripts/cloud-setup.sh)). If
`/speckit-*` skills are missing, run that script by hand and read `/tmp/speckit-init.log`.

## Backlog (`docs/backlog/`)

The default place for proposed features, deferred work and ideas that are not yet a spec.

- **When to use:** when the user describes a future feature or asks to note something "for the
  backlog" or "for later", write it here as one Markdown file per item, not in `specs/`. When a
  spec or plan defers work to a follow-up, record that work here and link it from the spec.
- **Format:** follow the existing files. Start with a header block giving `Status`, `Origin`,
  `Depends on` and `Effort`, followed by Problem, Proposal and Open questions sections. Link
  related items to each other. Items have no feature number; `/speckit-specify` assigns one when
  the item becomes a spec.
- **Rules:** a backlog item is a proposal, not a requirement. When its feature is specified, link
  the spec from the item; once the feature ships, delete the item, or update it if part of the work
  remains. Hub-side changes belong in the `multiroom-ai` backlog, not here.
- [docs/backlog/INDEX.md](docs/backlog/INDEX.md) lists every item with a priority (P1–P4); keep it
  in sync when you add, ship or delete one.

## Scope of the first feature (input for `/speckit-specify`)

1. Scaffold the KMP project above (Android app + iOS stub), wire the bundled fonts into a Compose
   theme with the tokens above.
2. Generate the API client from `api/openapi.json`.
3. Settings stub with a "Hub address" field persisted on device; no default value.
   `network_security_config` allowing cleartext (the address is user-entered, so it cannot be
   scoped to a domain) and the `INTERNET` permission.
4. Rooms screen against the real API with polling: now-playing cards (volume pill, Stop,
   Pause/Resume when pauseable), Idle section, Off rooms, master mute, bottom navigation. Other
   screens are placeholders.
5. Unit tests in `commonTest` for the logic that joins outputs + groups + routes + inputs into
   Rooms cards (group routes, members, disabled outputs, input kind inference).
6. Build with `./gradlew :androidApp:assembleDebug` and run the tests
   (`:composeApp:testAndroidHostTest`, `:composeApp:allTests`) before finishing.

## Spec Kit

Sequential feature numbering. Active feature specs live in `specs/NNN-*/`; read the one for the
current branch before writing code.

Refer to features with a repository prefix and the three-digit number: `MOB-007` for this
repository, `HUB-034` for the hub (`sonora-multiroom`), `CLI-011`, `MCP-002`, `TTS-002` for
`sonora-cli`, `sonora-mcp` and `sonora-tts`. These are feature numbers, not tickets in a tracker.
(This copies a rule from the parent `D:\projects-sonora\AGENTS.md`, which cloud sessions cannot read.)
- Use them in docs, backlog items, specs, commit messages, pull requests and code comments
  (`// HUB-034: a route volume replaces the output's`). Unlike `FR-` numbers they are stable across
  repositories.
- Spec folders and branches keep Spec Kit's names (`specs/007-marquee-source-names/`, branch
  `007-…`). Never rename them.
- Add the API version where the release matters: "HUB-034 (API 0.1.29)".
- Tinyspecs, archived bugs and backlog items have no number: name them by file. Don't invent an ID.
- Write new text this way, and convert old references in a file when you edit it anyway. Don't
  rewrite archived specs.
