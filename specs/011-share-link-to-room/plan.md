# Implementation Plan: Share a Link to a Room from Any App

**Branch**: `011-share-link-to-room` | **Date**: 2026-12-18 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/011-share-link-to-room/spec.md`

## Summary

Sonora appears in Android's share sheet twice. The *Sonora* entry opens Start Playback with the
shared link. One direct-share target per turned-on and selected room and group starts the link at
once when the target is idle; otherwise it opens Start Playback prefilled with the "will stop" line.
Every start the app sends shows as a "Starting…" card on Rooms until the hub answers. A "Play from
other apps" screen in Settings chooses which rooms and groups are offered.

Technically:
- **Android entry**: one `singleTask` activity with an `ACTION_SEND` filter, sharing shortcuts read
  back from `EXTRA_SHORTCUT_ID`, direct share from Android 10 on
  ([R1](research.md#r1-one-activity-singletask-shares-through-onnewintent),
  [R2](research.md#r2-direct-share-targets-are-sharing-shortcuts-api-29-and-later-only),
  [contract](contracts/android-share.md)).
- **Shared decisions** (test-first, `domain/`): link extraction, shortcut ids, the offered set, the
  direct-share decision, the selection rows and the "Starting…" card
  ([data model](data-model.md), [R3](research.md#r3-shortcut-ids-carry-the-hub-the-kind-and-the-id),
  [R9](research.md#r9-idle-for-a-direct-share)).
- **App-scoped objects** (`ui/session/`): `ShareCoordinator` turns a share into navigation or a
  start; `ShareTargetSync` republishes only on change; `PlaybackStarter` exposes the pending start
  ([R5](research.md#r5-one-shared-function-decides-what-offers-and-one-object-publishes-when-it-changes),
  [R7](research.md#r7-the-pending-start-lives-in-playbackstarter),
  [R8](research.md#r8-the-share-coordinator-decides-navigates-and-reports-use)).
- **Screens**: Rooms draws the card; Start Playback takes a shared draft and says what is pending;
  Settings gets the row and the new screen
  ([R10](research.md#r10-start-playback-opened-by-a-share-and-while-a-start-is-pending),
  [R11](research.md#r11-play-from-other-apps-a-settings-row-and-a-screen)).
- **No** hub change, no new hub call; one dependency declared that was already transitive
  ([R12](research.md#r12-dependencies)).

## Technical Context

**Language/Version**: Kotlin 2.4.21, Compose Multiplatform 1.12.2

**Primary Dependencies**: Ktor 3.6.0, kotlinx.coroutines 1.11.0, DataStore 1.3.0, Navigation 3 1.2.0
(all present); `androidx.core:core-ktx` declared in `androidApp` (already transitive)

**Storage**: one new key, `share_selection`, in the app's preferences file

**Testing**: `commonTest` with `kotlinx-coroutines-test` and the existing fakes (`FakeHub`, in-memory
stores); Android code checked on the phone (quickstart)

**Target Platform**: Android, minSdk 26; direct-share targets from API 29; iOS target kept, not built

**Project Type**: mobile app

**Performance Goals**: a direct share to an idle room plays the reference track within 5 s (SC-002);
the card shows from the moment the request leaves (SC-007)

**Constraints**: foreground only (Principle V): the decision reads the hub after the share arrives;
shortcuts are republished only while the app reads the hub; one start at a time

**Scale/Scope**: tens of rooms and groups; Android shows 4–8 targets and caps the published set

## Constitution Check

*GATE: checked before research and again after design. Constitution 1.7.1.*

| Principle / rule | Verdict | How |
|---|---|---|
| I. API contract fidelity | PASS | No new call: the hub reads Rooms makes and `POST /api/v2/play` with `uri`, `targetId`, `targetType` (FR-013). Nothing generated is touched. Hub gap already listed (no report before a route plays) |
| II. Truthful UI | PASS | The card says "Starting…" only while the app's own request is unanswered and gives way to the hub's playback. It has no controls and nothing like progress. Busy uses the hub's routes read after the share. The Settings count says how many are chosen, and the screen says why a chosen room that is off is not offered ([R11](research.md#r11-play-from-other-apps-a-settings-row-and-a-screen)) |
| III. Shared-first | PASS | All decisions in `commonMain`, the reading of an intent included (`readIncoming`). `androidApp` holds the manifest's intent filter, `shortcuts.xml`, an entry point that only copies the intent's fields, and the `ShortcutManagerCompat` publisher. The publisher is a platform driver behind a `commonMain` interface, as the storage and HTTP engine drivers are (FR-023) |
| IV. Test-first | PASS | Written test-first in `commonTest`: every function in [data-model.md](data-model.md) (intent reading included), the starter's pending state and owners, `ShareCoordinator`, `ShareTargetSync`, `ShareSelectionStore`, `AppCommands`, `AppBackStack.openShared`, `StartPlaybackViewModel`'s shared draft and pending line, `RoomsViewModel` with a pending start. See "Tests first" below |
| V. Resilient LAN networking | PASS | The decision waits at most 5 s for a fresh read, then falls back to Start Playback (FR-012). Shortcuts are never cleared for an unreachable hub. No background requests: the share brings the app to the foreground, and the coordinator never holds the session itself, so leaving the app ends the read ([R8](research.md#r8-the-share-coordinator-decides-navigates-and-reports-use)) |
| VI. Design and accessibility | PASS | Card, pending line, row and screen are on the canvas and in `design/screens/` (`RoomsStarting`, `StartPlaybackPending`, `SettingsShare`, `ShareTargets`). The card's background is a new token with contrast tests ([R13](research.md#r13-the-starting-cards-colour-is-a-token)). Switches and the row have content descriptions; the card is announced as a status; the pulse stops with animations off |
| VII. Dependencies | PASS | `androidx.core:core-ktx` declared in `androidApp`, version looked up at the time and added to the catalog. `androidx.sharetarget` deliberately not added ([R2](research.md#r2-direct-share-targets-are-sharing-shortcuts-api-29-and-later-only)) |
| Workflow: full app test | TASK | `docs/testing/full-app-test.md` updated as the last task, with the rows of [quickstart.md](quickstart.md) §2 |
| Workflow: version | TASK | The first implementation commit sets `0.11.0-alpha`, `versionCode` 11 |

Re-checked after Phase 1: no change. Two behaviours the spec did not cover were decided in research,
agreed by the user on 2026-12-18 and added to the spec's Assumptions:
- Direct share only from Android 10 ([R2](research.md#r2-direct-share-targets-are-sharing-shortcuts-api-29-and-later-only)).
- The rooms and groups also appear in the launcher's long-press menu and open Start Playback for that
  target ([R4](research.md#r4-launcher-long-press-shows-the-targets-too-tapping-one-opens-start-playback-for-it)).

## Project Structure

### Documentation (this feature)

```text
specs/011-share-link-to-room/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/android-share.md
└── tasks.md             # /speckit-tasks
```

### Source Code (repository root)

```text
composeApp/src/commonMain/kotlin/sonora/multiroom/mobile/
├── domain/SharedLink.kt                  # new: extractSharedLink
├── domain/ShareIntent.kt                 # new: readIncoming (read a share once)
├── domain/PendingStartMatch.kt           # new: startedRoute, moved out of PlaybackStarter
├── domain/ShareTargets.kt                # new: keys, shortcut ids, offeredShareTargets
├── domain/ShareSelectionBuilder.kt       # new: rows of "Play from other apps"
├── domain/DirectShare.kt                 # new: decideDirectShare
├── domain/RoomsBuilder.kt                # + StartingCard, build(snapshot, pending)
├── data/ShareSelectionStore.kt           # new: DataStore, per hub
├── ui/session/PlaybackStarter.kt         # + pending, owners, run() for a direct share
├── ui/session/ShareUse.kt                # new: reportUsed + recordUse
├── ui/session/SharedDrafts.kt            # new: drafts by share id
├── ui/session/ShareCoordinator.kt        # new
├── ui/session/ShareTargetSync.kt         # new, + ShareTargetPublisher interface
├── ui/session/AppCommands.kt             # new: buffered Channel, ShowRooms, OpenStartPlayback
├── ui/rooms/StartingCard.kt              # new composable; RoomsScreen, RoomsViewModel
├── ui/startplayback/…                    # shared draft, pending line, exitOnClose, reportUsed
├── ui/settings/PlayFromAppsRow.kt        # new; SettingsScreen, SettingsViewModel
├── ui/sharetargets/                      # new: screen, view model, text
├── ui/nav/Destinations.kt, AppNavigation.kt   # ShareTargets, share:<n>, openShared, commands
├── ui/theme/Tokens.kt                    # + surfaceSunken; ContrastTest
└── AppGraph.kt                           # wiring; publisher passed in
composeApp/src/commonTest/…               # tests; fakes for the publisher and the store
composeApp/src/iosMain/…/MainViewController.kt   # no-op publisher
androidApp/src/main/AndroidManifest.xml   # singleTask, SEND filter, shortcuts meta-data
androidApp/src/main/res/xml/shortcuts.xml # new
androidApp/src/main/kotlin/…/MainActivity.kt          # intent → IncomingShare, exit on close
androidApp/src/main/kotlin/…/ShortcutSharePublisher.kt   # new
androidApp/src/main/kotlin/…/SonoraApplication.kt     # publisher wiring
androidApp/build.gradle.kts, gradle/libs.versions.toml   # androidx.core
docs/testing/full-app-test.md, AGENTS.md, CHANGELOG.md, docs/backlog/ (close the two items,
  answer playback-shortcuts.md open question 5)
```

**Structure Decision**: the existing layout. Decisions go in `domain/`, app-wide state in
`ui/session/`, and a new screen package `ui/sharetargets/`. The Android part stays in `androidApp`.

## Implementation notes for tasks

- Version bump first (`0.11.0-alpha`, `versionCode` 11), as AGENTS.md says.
- `PlaybackStarter` (R7): the guard moves to `pending`; a screen start passes an owner token and
  `attempt` carries it; `detach(owner)` replaces the global `detached` flag; a direct share uses
  `run()` and never writes `attempt`. `StartPlaybackViewModel` reacts only to its own owner. The
  starter drops a pending start when the session's address changes.
- `RoomsViewModel` combines `starter.pending` with the session and caches on (snapshot, pending).
- `AppCommands` is a buffered `Channel` with `receiveAsFlow()`, so a cold-start share sent before
  the first composition is delivered once.
- `OpenStartPlayback` dismisses the hub-address sheet and any Settings confirmation first (spec edge
  case).
- `ShareCoordinator` waits while any start is pending, for every kind of share, and checks
  `SessionState.NoAddress` before waiting for a snapshot. It never calls `session.acquire()`.
- The "Play from other apps" row is always shown under the Hub row. While the app knows no rooms
  (no address, or nothing read yet) it leaves out the count line, since there is nothing to count;
  the screen it opens is then empty. Decided 2026-12-18 during the analysis.
- `RoomsBuilder.build` gains a parameter: update every caller and `RoomsBuilderTest`.
- The card's pulse follows the platform's "remove animations" setting, as `MarqueeText` does.
- `PlaybackStarterTest`, `StartPlaybackViewModelTest` and `RoomsViewModelControlsTest` build the
  starter and the view models with new parameters (owners, `SharedDrafts`, the starter for Rooms).
  `HubSession` gains only the read-only `isHeld`. Keep `ShareTargetPublisher` and
  `ShareSelectionStore` optional in `AppGraph` for the tests and iOS.
- AGENTS.md: "Project layout" (`ui/sharetargets/`, the new session objects), "Endpoints per screen"
  (Play from other apps: none; direct share: the Rooms reads and the link start), and the agreed
  details (the "Starting…" card; the Settings row). Close the backlog items
  `share-link-to-room.md` and `starting-card-after-close.md` and update `INDEX.md`.
- Check on the phone what the spec leaves to Android: Back from a cold-start share returns to the
  sharing app (R1), a Recents relaunch does not repeat a share, rotation keeps a shared draft, and
  how many targets the POCO shows.
- Check against the hub whether `route.created` can arrive before the `POST /play` answer. The card
  handles both orders (`startedRoute`), but the answer decides how often the second path runs.

### Tests first

Each item has a failing test before its code:
- `extractSharedLink` (the table, balanced brackets), `readIncoming` (restored, from history, wrong
  type, launcher entry), shortcut ids (round trip, `:` in ids, other hub), `offeredShareTargets`,
  `ShareSelectionBuilder` (selected count), `decideDirectShare` (every row of its table),
  `startedRoute`, `RoomsBuilder` with a pending start (shown; hidden once the route is listed by id
  or matched before the answer; another hub's pending start not shown).
- `ShareSelectionStore`: JSON round trip, an unreadable value, recent capped at 50, per hub.
- `ShareTargetSync`: publishes on a set change, not on order alone, truncates to `maxCount`,
  clears only without an address.
- `PlaybackStarter`: two direct shares in a row; Start Playback opened after a direct share is not
  wedged and does not jump to its playback; a direct-share failure while Start Playback is open goes
  only to the coordinator; `detach(owner)` of one screen does not affect another start; address
  change drops the pending start.
- `ShareCoordinator`: waits for a pending start (direct share, share to Sonora, launcher entry);
  a newer waiting share replaces an older one; no address → Start Playback at once; failure →
  Start Playback with the message; `ShareUse.record` called once.
- `AppCommands`: a command sent before anyone collects arrives once.
- `AppBackStack.openShared` replaces a Start Playback on top, else pushes; `share:<n>` encodes and
  decodes equal.
- `StartPlaybackViewModel`: the shared draft (link, target, message), `exitOnClose`, the pending
  line for another start, never consuming another owner's outcome, records use for a share start.
- `RoomsViewModel`: the card appears and leaves with `pending` while the snapshot is unchanged.

## Complexity Tracking

No violations.
