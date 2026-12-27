# Implementation Plan: Keep a Station, and Show Kept Sources as Such

**Branch**: `012-keep-station` | **Date**: 2026-12-27 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/012-keep-station/spec.md`

## Summary

Settings lists the sources the hub keeps in a section of their own, with a removal that always asks. Now
Playing can keep the station that plays. A source the hub cannot play says so before anyone taps Play. A
station started from the source list counts for "Recent".

Technically:
- **Reading**: `origin` and `playable` are mapped, with the old `source` field only for older hubs
  ([R1](research.md#r1-reading-origin-and-telling-an-old-hub-from-an-unknown-origin)).
- **Decisions** (test-first, `domain/`): `stationId`, `keepState`, `cannotPlay`, `stationOf`,
  `addRecent`, the Settings rows and the removal question ([data model](data-model.md)).
- **One new request**, `PUT /api/v2/inputs/{id}/persistent`, run by an app-scoped `StationKeeper`
  ([R4](research.md#r4-the-request-its-time-limit-and-a-lost-answer),
  [R5](research.md#r5-the-keep-request-outlives-now-playing)).
- **Screens**: the chip on Now Playing, the kept section, the unplayable rows
  ([UI contract](contracts/keep-ui.md)).
- **No** hub change, no new dependency, nothing new stored on the phone.

## Technical Context

**Language/Version**: Kotlin 2.4.21, Compose Multiplatform 1.12.2

**Primary Dependencies**: Ktor 3.6.0, kotlinx.coroutines 1.11.0, DataStore 1.3.0, Navigation 3 1.2.0 (all
present)

**Storage**: none new; "Recent" keeps its format

**Testing**: `commonTest` with `kotlinx-coroutines-test`, Ktor `MockEngine` and the existing `FakeHub`

**Target Platform**: Android, minSdk 26; iOS target kept, not built

**Project Type**: mobile app

**Performance Goals**: "Kept" appears as soon as the hub reports it on the event stream

**Constraints**: keeping never touches the playback; "Kept" is shown from the hub's state only; the three
requests that write the hub's store wait 6 s

**Scale/Scope**: at most 200 kept sources, the hub's cap

## Constitution Check

*GATE: checked before research and again after design. Constitution 1.7.1.*

| Principle / rule | Verdict | How |
|---|---|---|
| I. API contract fidelity | PASS | One new call, in the contract since 0.1.35, through the generated `InputsApi`. The generated types stay in `data/`. No version guess: a hub that names an `origin` can keep ([R2](research.md#r2-when-keeping-is-offered)) |
| II. Truthful UI | PASS | "Kept" comes from the snapshot only (FR-008); the request is never shown as done early. An unreadable origin is Unknown, never kept. Station identity, keep state and playability each have one function |
| III. Shared-first | PASS | Everything is in `commonMain`; no platform code |
| IV. Test-first | PASS | See "Tests first" below |
| V. Resilient LAN networking | PASS | 3 s to connect, 6 s for the answer; no retry; a lost answer is checked against the hub's state. An absent or unknown field never fails a response. Hub text is never shown. No new polling |
| VI. Design and accessibility | PASS | Three artboards. One departure, the notice's colours, is in the spec's Assumptions ([R9](research.md#r9-the-chip-on-the-art-panel)). 44 dp targets; content descriptions; disabled rows are announced; existing colour tokens, with contrast tests for the chip's two texts on the panel |
| VII. Dependencies | PASS | None |
| Workflow: full app test | TASK | `docs/testing/full-app-test.md` updated as the last task, with the rows of [quickstart.md](quickstart.md) §2 |
| Workflow: version | TASK | The first implementation commit sets `0.12.0-alpha`, `versionCode` 12 |

Re-checked after Phase 1: no change.

## Project Structure

### Documentation (this feature)

```text
specs/012-keep-station/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/hub-repository.md
├── contracts/keep-ui.md
└── tasks.md             # /speckit-tasks
```

### Source Code (repository root)

```text
composeApp/src/commonMain/kotlin/sonora/multiroom/mobile/
├── domain/Models.kt                      # SourceOrigin.Kept, Source.canBeKept, Source.playable
├── domain/SourceKind.kt                  # stationId; sameStation ignores the label
├── domain/KeepState.kt                   # new: KeepState, keepState
├── domain/CannotPlay.kt                  # new: CannotPlay, cannotPlay
├── domain/Radio.kt                       # stationOf; addRecent keeps details
├── domain/NowPlayingBuilder.kt           # + sourceId, keep
├── domain/StartPlaybackBuilder.kt        # SourceOption.cannotPlay
├── domain/SettingsBuilder.kt             # HubSourceRow, keptSources
├── domain/SettingsConfirm.kt             # Confirmation.Remove.kept
├── data/ApiMapping.kt                    # origin, playable
├── data/HubRepository.kt, KtorHubRepository.kt, HttpClients.kt   # keepSource, 6 s, INPUT_STORE_FULL
├── ui/Messages.kt                        # KeepFailure copy, cannotPlayText
├── ui/session/StationKeeper.kt           # new
├── ui/session/PlaybackStarter.kt         # tracks a station source
├── ui/nowplaying/KeepChip.kt             # new; NowPlayingScreen, UiState, ViewModel
├── ui/settings/…                         # kept section, trailing slot, cancel label
├── ui/startplayback/…                    # unplayable row, reason above Play
├── ui/nav/AppNavigation.kt               # detach the keeper on Back
├── ui/theme/Icons.kt                     # + Bookmark
└── AppGraph.kt                           # wiring
composeApp/src/commonTest/…               # tests; FakeRepository and HubSessionTest's fake
gradle.properties, CHANGELOG.md, AGENTS.md, docs/hub-api-history.md, docs/backlog/,
docs/testing/full-app-test.md
```

**Structure Decision**: the existing layout. Decisions go in `domain/`, the request that outlives its
screen in `ui/session/`. No new screen package.

## Implementation notes for tasks

- Version bump first. Then the mapping and the domain functions, which all three stories share; then the
  stories in the spec's order. Story 1 must be complete before story 2 is offered.
- `SourceOrigin.Kept` is a new enum value: check every use. `SettingsBuilder` filters on
  `!= Runtime` today and would list kept sources as configured. `PendingStartMatch` rightly looks at
  Runtime only: a station start always makes a new run-time source.
- `sameStation` changes for all callers at once; `StartConsequenceTest` pins the old rule only for
  addresses without a label, so it stays green.
- `KtorHubRepository` needs a second `InputsApi` on the 6 s client, as `RadioApi` has; `listInputs` stays
  on the 3 s one.
- `PlaybackStarter.send` reads the source from the session's snapshot and keeps the `Station` in its
  `Flight`. The comment "one picked from the sources never does" in `succeed` goes.
- `NowPlayingViewModel` gets the keeper; its owner token is the entry's destination key, as for Start
  Playback. The detach on Back must be synchronous, in `AppNavigation`'s `onBack`: Navigation 3 clears a
  view model only after the exit animation, and a failure answered meanwhile would show on the vanishing
  screen. The view model also detaches when the screen is over (stopped or ended) and in `onCleared`.
- `KindPanel` clears the semantics below it: put the chip beside it in a wrapping box, not inside.
- `StartPlaybackViewModel`: `onSelectSource` refuses an unplayable source, and `derive` decides Play and the
  reason. `rebuild` must not drop the selection because of it. While another start is pending the reason is
  hidden, as the consequence is.
- `SettingsViewModel.listsOf`: kept rows need `removing` and the `removed` filter as well as the pending
  switch value.
- `ConfirmDialog` gets the cancel label as a parameter.
- AGENTS.md: "Project layout" (`StationKeeper`), "Endpoints per screen" (Now Playing's keep; Settings), "API"
  (the 6 s limit), "Domain rules" (the `source = EPHEMERAL` rule becomes `origin`; playability), "Agreed
  details" (the chip). `docs/hub-api-history.md`: 0.1.35 is adopted. Delete the backlog item
  `keep-a-station.md` and its index row; check the items that link to it.

### Tests first

Each item has a failing test before its code:
- `toSource`: every row of the origin table, `playable` absent, false and true; the same through
  `HubEventMapping`.
- `stationId` and `sameStation` (the table), `stationOf`, `keepState` (every row, a turned-off kept source,
  a label), `cannotPlay`, `addRecent` (details kept, name kept, new entry, limit).
- `NowPlayingBuilder` (`keep`, `sourceId`), `StartPlaybackBuilder` (`cannotPlay`, order unchanged),
  `hideListedStations` with a label, `SettingsBuilder` (three sections, Unknown with the configured ones),
  `removeConfirmation` and its texts, the second-line order.
- `KtorHubRepository.keepSource`: path and method, 200, 409 with the reason, 404, 500, a timeout; that the
  store requests wait longer than 3 s and reads do not.
- `StationKeeper`: success holds `keeping` until a later read; both failures; a lost answer that was kept,
  that was not, and with no read; a second tap ignored; detach before and after the failure; an address
  change; no retry.
- `PlaybackStarter`: a station source is tracked without its label, another source is not, a source gone
  before the answer still is, a recovered start is.
- `NowPlayingViewModel`: offer, keeping, kept; the failure message and the action offered again; no request
  while the hub is unreachable.
- `StartPlaybackViewModel`: an unplayable source cannot be selected; a selected one that becomes unplayable
  stays, disables Play and gives the reason; it recovers; nothing is sent.
- `SettingsViewModel`: a kept source asks although idle; removal hides the row; the switch as configured.

## Complexity Tracking

No violations.
