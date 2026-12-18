# TinySpec: Say why a play or a move was refused

**Branch**: `tiny/play-failure-reason`
**Date**: 2026-12-15
**Status**: done
**Complexity**: small
**Version**: `0.10.1-alpha` (versionCode 10)

## What

The hub names why it refused a start or a move (`ErrorResponse.reason`, HUB-042 and HUB-044, API
0.1.36 and 0.1.37). The app drops most reasons and says "Couldn't start playback", so a person cannot
tell a link to fix from a service to wait for. Each known reason gets its own message.
From the backlog item `play-failure-reason`, removed by this change.

## Context

| File (under `composeApp/src/`) | Role |
|------|------|
| `commonMain/…/data/HubRepository.kt` | Modified: new `RefusalReason` constants |
| `commonMain/…/ui/Messages.kt` | Modified: `startFailure`, `actionErrorMessage` (move) and their copy |
| `commonTest/…/ui/MessagesTest.kt` | Modified: one case per reason |
| `commonMain/…/ui/session/PlaybackStarter.kt`, `ui/nowplaying/NowPlayingViewModel.kt` | Context: callers, no change |

## Requirements

1. A **link** start answered with one of these reasons says:
   - `INVALID_INPUT`: "That link isn't complete. Check it and try again."
   - `UNSUPPORTED_RESOURCE`: "The hub can't play this kind of link"
   - `PRIVATE_RESOURCE`: "That link is private"
   - `BLOCKED_RESOURCE`: "The service doesn't allow this link to play here"
   - `UPSTREAM_UNAVAILABLE`: "Couldn't reach that service. Try again later."
   - `UPSTREAM_AUTH_FAILED`: "The service turned the hub away. Try again later."
   - `UPSTREAM_PROTOCOL_ERROR`: "The hub couldn't understand that service. Try again later."
2. A start or a move refused with these says (`<source>` is "Playback" when a start has no name):
   - `OUTPUT_UNREACHABLE`: "The hub can't play to <room>. Its setup needs fixing."
   - `STOPPED_BY_COMMAND`: "<source> was stopped by a newer command"
   - `ROUTE_ENDED`: "<source> ended before the request was done"
   - `ROUTE_NOT_LIVE`: "<source> is still starting. Try again once it plays."
   - `INPUT_UNPLAYABLE`: "The hub can't play <source> right now" ("this" without a name)
3. A move refused with `ROUTE_LIMIT_REACHED` or `INPUT_ALREADY_ON_OUTPUT` uses the start's messages.
4. An unknown or missing reason keeps today's generic message. Nothing the hub wrote (`detail`,
   `title`, the reason code) reaches the screen.
5. Nothing new is retried: only `ROUTE_CHANGING_OUTPUTS`, once, as today.
6. A station start keeps "Couldn't start <station>" for the reasons in requirement 1.
7. A start refused with `STOPPED_BY_COMMAND` or `ROUTE_ENDED` also refreshes the state.

Out of scope: a "Starting…" card on Rooms (Start Playback's button already shows "Starting…";
what a closed screen leaves out is in the backlog item
`starting-card-after-close`, since specified in [MOB-011](../011-share-link-to-room/spec.md)), the link reasons for a
source picked from the list
([source-start-link-reasons](../../docs/backlog/source-start-link-reasons.md)), and reasons for stop,
pause, volume and mute.
The link reasons come before the status mapping, which stays for hubs that send no reason.

## Constitution Check

| Principle | Status |
|---|---|
| I. API Contract Fidelity | ✅ Reasons are those in `api/openapi.json` 0.1.38; no new call |
| II. Truthful UI | ✅ Says what the hub said happened; an unknown reason claims nothing |
| III. Shared-First | ✅ `commonMain` only |
| IV. Test-First | ✅ T2 is seen failing before T3 and T4; T8 is the build-and-tests gate |
| V. Resilient LAN Networking | ✅ Plain words only; unknown reasons tolerated |
| VI. Design Fidelity & Accessibility | ✅ Same notices, new text; check that long ones are not cut |
| VII. Minimal Dependencies | ✅ None added |
| Full app test gate | ✅ T6 |

## Tasks

- [X] T1 Version `0.10.1-alpha` in `gradle.properties`, versionCode stays 10 (first commit)
- [X] T2 `MessagesTest`: requirements 1–4, 6 and 7, after adding the constants and empty
      `StartFailure` cases so it compiles. Run it and see the new cases fail
- [X] T3 `Messages.kt`: start mapping and copy
- [X] T4 `Messages.kt`: move mapping
- [X] T5 `CHANGELOG.md` `0.10.1-alpha`; `AGENTS.md` "API" refusal rule; `docs/hub-api-history.md`
      rows 0.1.36 and 0.1.37; delete the backlog item and its `INDEX.md` row, fix links to it
- [X] T6 `docs/testing/full-app-test.md`: update S8, add a row for a SoundCloud profile link, header
- [X] T7 On-device check, recorded below: `https://soundcloud.com/forss` and `https://example.com/`,
      each with the `reason` that `curl` gets for the same link; the longest message is not cut
- [X] T8 `assembleDebug`, `testAndroidHostTest`, `allTests`, `check` all exit 0

Gate (T8), 2026-12-15, local: `assembleDebug testAndroidHostTest allTests check` exit 0; host tests 1021,
0 failed. T2 seen failing first (5 new cases).

## On-device check (T7), 2026-12-18

Local debug build `0.10.1-alpha` (versionCode 10, uncommitted tree on `fe506fd`) on the Lenovo TB331FC,
with `wm density 480` for a 400×640 dp, phone-width layout. Links started in Office Speaker, speakers
at volume 1.

| Link | `reason` from `curl` | Notice in the app | Result |
|---|---|---|---|
| `https://soundcloud.com/forss` | `UNSUPPORTED_RESOURCE` | "The hub can't play this kind of link" | Pass |
| `https://example.com/` | none | "The hub couldn't play this link" (generic) | Pass |
| `https://youtube.com/watch?v=aaaaaaaaaaa` | `UPSTREAM_PROTOCOL_ERROR` | "The hub couldn't understand that service. Try again later." | Pass: two lines, not cut |

Hub-side observation on the third row: the video does not exist, yet the hub calls it a service fault,
so the app says to try again later for a link that will never play. The app shows the reason it was
given.

Each time the screen stayed open with the link in its field; the target was still Office Speaker
after the first. No reason code or hub text was shown. The hub was left with no routes and no new
inputs, and volumes and tablet settings were restored.

Not checked on the device (unit tests only): the move messages and the reasons in requirement 2.
