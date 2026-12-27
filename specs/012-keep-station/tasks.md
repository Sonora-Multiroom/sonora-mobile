# Tasks: Keep a Station, and Show Kept Sources as Such (MOB-012)

**Input**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/hub-repository.md](contracts/hub-repository.md),
[contracts/keep-ui.md](contracts/keep-ui.md), [quickstart.md](quickstart.md), constitution 1.7.1

**Tests**: required (constitution IV). Write each test task first and see it fail before its
implementation task.

**Paths**: `MAIN` = `composeApp/src/commonMain/kotlin/sonora/multiroom/mobile`,
`TEST` = `composeApp/src/commonTest/kotlin/sonora/multiroom/mobile`.

**(local)** marks a task that needs the development PC, the hub or the phone. A cloud session cannot
do it.

**Story order**: US1 must be complete before US2 ships, so that a kept station can be removed. US3 needs
only Phase 2 and US1's rows.

## Phase 1: Setup

- [X] T001 In `gradle.properties` set `sonora.versionName=0.12.0-alpha` and `sonora.versionCode=12`, and commit that alone (AGENTS.md "Bump the app version first")

## Phase 2: Foundational (blocks every story)

- [X] T002 Write the mapping tests in `TEST/data/KtorHubRepositorySnapshotTest.kt` and `TEST/data/HubEventMappingTest.kt`: every row of the table in [data-model.md](data-model.md#origin), an unrecognised `origin` string with `playable` present giving `Unknown` and `canBeKept = false` even when `source` is `EPHEMERAL`, `playable` absent (true), true and false. A kept `http` source has kind `Stream`, a kept station `Radio`. In `HubEventMappingTest` an `input.updated` with `origin: STORED` gives a source with origin `Kept`
- [X] T003 In `MAIN/domain/Models.kt` add `SourceOrigin.Kept`, `Source.canBeKept: Boolean = false` ("the hub itself said it is a run-time source, so it can keep it") and `Source.playable: Boolean = true`. In `MAIN/data/ApiMapping.kt` make `toSource()` follow [research R1](research.md#r1-reading-origin-and-telling-an-old-hub-from-an-unknown-origin). Do not map `unplayableReason`. In the same commit, keep kept sources in `SettingsBuilder`'s configured list, as today, until T010. Makes T002 pass
- [X] T004 [P] Write station identity tests: `stationId` and the `sameStation` table of [data-model.md](data-model.md#station-identity) in `TEST/domain/SourceKindTest.kt`; in `TEST/domain/StartPlaybackBuilderTest.kt`, `hideListedStations` leaves out a source at `radiobrowser://u1#label` when the station `u1` is shown; in `TEST/domain/RadioTest.kt`, `judgeRecent` accepts an input whose address has a label
- [X] T005 In `MAIN/domain/SourceKind.kt` add `stationId(uri)` ("the part after the scheme up to `#`, trimmed, lower case; null when that is empty") and make `sameStation` compare the ids. Every caller gets the rule. Makes T004 pass; `StartConsequenceTest` stays green

**Checkpoint**: all tests pass; the only visible change is that a label no longer makes a station different.

## Phase 3: User Story 1 - See kept sources as kept, and remove them (P1) 🎯 MVP

**Goal**: the Sources tab has a "Kept on the hub" section, with a switch and a removal that always asks.

**Independent test**: quickstart rows 1 and 8–10, with a station kept by `curl`.

- [X] T006 [P] [US1] Write `keptSources` tests in `TEST/domain/SettingsBuilderTest.kt`: configured, kept, run-time and unknown sources each appear once; Unknown is with the configured ones; kept rows are A→Z, carry kind, detail, `enabled` and `playingIn` (empty when off), as configured rows do; no kept source gives an empty list
- [X] T007 [P] [US1] Write removal tests in `TEST/domain/SettingsConfirmTest.kt`: a kept source that nothing plays gives `Remove(source, where = [], kept = true)`; one that plays names each room or group once; a run-time one is unchanged (null when idle, `kept = false`)
- [X] T008 [P] [US1] Write copy tests in `TEST/ui/settings/SettingsTextTest.kt` from the "Removal question" table of [contracts/keep-ui.md](contracts/keep-ui.md#removal-question): the two kept texts and `confirmCancelLabel` ("Keep playing" when something plays, for every turn-off and removal; "Cancel" for a kept source that nothing plays). The run-time text is unchanged
- [X] T009 [P] [US1] Write time limit tests in `TEST/data/KtorHubRepositorySettingsTest.kt`: `setSourceEnabled` and `removeSource` accept an answer after 5 s and give `Unreachable` after 6 s; `snapshot` still gives up after 3 s. Follow how `KtorHubRepositoryRadioTest` checks its 6 s limit
- [X] T010 [US1] In `MAIN/domain/SettingsBuilder.kt` rename `ConfiguredSourceRow` to `HubSourceRow`, add `SettingsContent.keptSources: List<HubSourceRow>` (origin `Kept`), and take kept sources out of the configured list. Rename `configuredLine` and `configuredLinePlaying` in `MAIN/ui/settings/SettingsText.kt` to `hubSourceLine` and `hubSourceLinePlaying`. Update their users (`SettingRows.kt`, `SettingsUiState.kt`, both tests). Makes T006 pass
- [X] T011 [US1] In `MAIN/domain/SettingsConfirm.kt` add `kept: Boolean` to `Confirmation.Remove` and make `removeConfirmation` always return one for a kept source. In `MAIN/ui/settings/SettingsText.kt` add the kept texts and `confirmCancelLabel`. Give `ConfirmDialog` in `MAIN/ui/settings/ConfirmDialog.kt` a `cancelLabel` parameter in place of the fixed "Keep playing", passed from `SettingsScreen.kt`. Makes T007 and T008 pass
- [X] T012 [US1] In `MAIN/data/HttpClients.kt` add `STORE_TIMEOUT_MILLIS = 6000L` ("the hub gives a store write up to 5 s"). In `MAIN/data/KtorHubRepository.kt` add a second `InputsApi` on a client with that request and socket limit and the 3 s connect limit, as `RadioApi` has, and use it for `setSourceEnabled` and `removeSource`. `listInputs` stays on the 3 s client. Makes T009 pass
- [X] T013 [US1] Write view model tests in `TEST/ui/settings/SettingsViewModelTest.kt`: `keptSources` items carry the pending switch value, `inFlight` and `removing`, and an id in `removed` is hidden; `onRemove` on an idle kept source opens the question and sends nothing; confirming sends the DELETE; turning off a playing kept source asks as for a configured one; an open removal question changes to the idle text when the playback ends; a source that becomes kept in a new snapshot moves between the lists
- [X] T014 [US1] Add `keptSources: List<Item<HubSourceRow>>` to `SettingsLists` in `MAIN/ui/settings/SettingsUiState.kt` and fill it in `listsOf` in `MAIN/ui/settings/SettingsViewModel.kt`, with the pending value, `removing` and the `removed` filter. Correct the comments that say only run-time sources are removed (`SettingsActions.remove`, `HubRepository.removeSource`). Makes T013 pass
- [X] T015 [US1] In `MAIN/ui/settings/SettingRows.kt` give `SwitchRow` an optional trailing slot left of the switch and add `KeptSourceSettingRow`, from `design/screens/SettingsKept.dc.html`: min height 64 dp, tile 38 dp, a 44 dp trash button with `removeLabel(name)`, 4 dp before the switch. While removing, the row is dimmed, its line reads "Removing…", and both controls are off. The trash must stay its own button for accessibility, not part of the switch. Share the trash button with `RuntimeSourceSettingRow`. In `MAIN/ui/settings/SettingsScreen.kt` add the section "Kept on the hub" between the other two, absent when empty

**Checkpoint**: US1 works alone. Run the build and tests.

## Phase 4: User Story 2 - Keep the station that is playing (P2)

**Goal**: "Keep station" on Now Playing, "Kept" once the hub shows it, and "Recent" for listed stations.

**Independent test**: quickstart rows 2–7 and 15–17.

- [X] T016 [P] [US2] Write `TEST/domain/KeepStateTest.kt` for every row of [data-model.md](data-model.md#keepstate): null source; not a station; the source itself kept; another kept source with the same station, turned off, and with a label; a configured one with a label, turned off; an unknown one; both a kept and a configured one (`Kept`); a run-time station with `canBeKept` (`Offer`, whatever the state of its playback) and without (`None`)
- [X] T017 [P] [US2] Write "Recent" tests in `TEST/domain/RadioTest.kt`: `stationOf` (label dropped, id in lower case, `uri = radiobrowser://<id>`, name kept, country, codec and bitrate null; null for another source); `addRecent` with a station that has no country, codec or bitrate moves an existing entry to the top with its name and details unchanged, and adds a new one when there is none; the limit of 10 stays; a station with details still replaces the entry
- [X] T018 [P] [US2] Write `keepSource` tests in `TEST/data/KtorHubRepositorySettingsTest.kt`: `PUT /api/v2/inputs/{id}/persistent` without a body; 200 is `Ok`; 409 keeps the reason `INPUT_STORE_FULL`; 400, 404 and 500 are `Rejected`; an answer after 5 s is accepted, after 6 s it is `Unreachable`
- [X] T019 [P] [US2] Write copy tests in `TEST/ui/MessagesTest.kt` for `keepFailure(error, name)` and its two messages: `INPUT_STORE_FULL` gives "The hub has no room for more kept sources. Remove one in Settings." everywhere; anything else gives "Couldn't keep this station" on its screen and "Couldn't keep <station>" elsewhere
- [X] T020 [US2] Create `MAIN/domain/KeepState.kt` with `enum class KeepState { None, Offer, Kept }` and `keepState(snapshot, source)`. Makes T016 pass
- [X] T021 [US2] In `MAIN/domain/Radio.kt` add `stationOf(source)` and the new `addRecent` rule. Makes T017 pass
- [X] T022 [US2] Add `keepSource(sourceId): HubResult<Unit>` to `MAIN/data/HubRepository.kt` with the comment of [contracts/hub-repository.md](contracts/hub-repository.md#new-method), and `RefusalReason.INPUT_STORE_FULL`. Implement it in `MAIN/data/KtorHubRepository.kt` with `InputsApi.persistInput` on the 6 s client. Add it to `FakeRepository` in `TEST/ui/rooms/FakeHub.kt` (recorded, with a settable answer) and to the fake in `TEST/ui/session/HubSessionTest.kt`. Makes T018 pass
- [X] T023 [US2] In `MAIN/ui/Messages.kt` add `KeepFailure` (`NoRoom`, `CouldNotKeep(name)`), `keepFailure` and the message functions. Makes T019 pass
- [X] T024 [US2] Write `TEST/ui/session/StationKeeperTest.kt` for the state diagram in [data-model.md](data-model.md#stationkeeper-uisession):
  - success holds the id in `keeping` until a read that started after the answer, at most 5 s, and reports nothing;
  - each HTTP error clears the id, reports its failure and asks for a refresh, and the request is sent once only;
  - no usable answer: a fresh read that shows a kept source with the same station reports nothing; one that does not, or no read within 5 s, reports `CouldNotKeep`;
  - a second `keep` for an id in `keeping` sends nothing;
  - a failure waits in `failure` for its owner until `consume(owner)`; another owner cannot consume it;
  - `detach(owner)` before the answer, and with a failure not consumed yet, posts the message that names the station to `AppMessages`;
  - a change of the hub address empties `keeping` and drops the late answer.
- [X] T025 [US2] Create `MAIN/ui/session/StationKeeper.kt`: `keep(source: Source, owner: Any)`, `keeping: StateFlow<Set<String>>`, `failure`, `consume(owner)`, `detach(owner)`, run in the app's scope and using `session.awaitFreshSnapshot()` ([research R5](research.md#r5-the-keep-request-outlives-now-playing)). Create it in `MAIN/AppGraph.kt`. Makes T024 pass
- [X] T026 [US2] Write starter tests in `TEST/ui/session/PlaybackStarterTest.kt`: starting a listed station source, configured with a label or kept, tracks `stationOf(source)` with the route, the send time and the fence; another kind of source tracks nothing; a source gone from the snapshot before the answer is still tracked; a recovered start is tracked; a failed one is not. In `TEST/ui/session/RecentStationTrackerTest.kt`: such a station is recent after 30 s of play
- [X] T027 [US2] In `MAIN/ui/session/PlaybackStarter.kt` look the source up in the session's snapshot in `send`, keep its `Station` in `Flight`, and track it in `succeed`. Remove the comment "one picked from the sources never does". Makes T026 pass
- [X] T028 [P] [US2] Write `TEST/domain/NowPlayingBuilderTest.kt` cases: `sourceId` is the route's input id; `keep` is `Offer`, `Kept` and `None` for a run-time station, a kept one and a stream; `None` when the hub no longer lists the source
- [X] T029 [US2] In `MAIN/domain/NowPlayingBuilder.kt` add `sourceId` and `keep` to `NowPlayingContent.Playback`. Makes T028 pass
- [X] T030 [US2] Write view model tests in `TEST/ui/nowplaying/NowPlayingViewModelTest.kt`: `onKeep` sends one request for the playing source and sets `keeping`; nothing is sent when `keep` is not `Offer`, while keeping, or while the hub is unreachable; `Kept` in the snapshot wins over `keeping`; a failure becomes the screen's message once and the action is offered again; after the screen ended or was detached, the failure is not shown on it; a failure of another owner is not taken; a failure that arrives while Start Playback covers the screen (after `onHidden`) is shown once the screen is visible again
- [X] T031 [US2] In `MAIN/ui/nowplaying/NowPlayingUiState.kt` add `keeping: Boolean`. In `MAIN/ui/nowplaying/NowPlayingViewModel.kt` take the keeper and the owner (the entry's destination key), add `onKeep()`, and detach when the screen is over and in `onCleared()`. Wire it in `MAIN/AppGraph.kt` and `MAIN/ui/nav/AppNavigation.kt`, where both ways back detach the keeper synchronously before `pop()`: the system Back in `NavDisplay`'s `onBack`, beside the starter's detach, and the "Rooms" control's `onBack` of the `NowPlaying` entry. Makes T030 pass
- [X] T032 [P] [US2] In `TEST/ui/theme/ContrastTest.kt` check `warningText` and `positive` at 4.5:1, and the `accent` outline at 3:1, on `badgeScrim` over `streamPanel` (blend the scrim first) and add the `Bookmark` icon (`M6 4h12v16l-6-4-6 4z`) to `MAIN/ui/theme/Icons.kt`
- [X] T033 [US2] Create `MAIN/ui/nowplaying/KeepChip.kt` from `design/screens/NowPlayingKeep.dc.html`, with the states and announcements of [contracts/keep-ui.md](contracts/keep-ui.md#now-playing-the-chip): 44 dp touch height, 16 dp from the right, 6 dp from the bottom, 11 sp semibold capitals, 14 dp icon, `chip` shape on `badgeScrim`. In `MAIN/ui/nowplaying/NowPlayingScreen.kt` lay it over `KindPanel` in a wrapping `Box`, not inside it, because the panel clears the semantics below it. Update `KindPanel`'s comment if it no longer holds

**Checkpoint**: US2 works on top of US1. Run the build and tests.

## Phase 5: User Story 3 - See that a source cannot play before trying (P3)

**Goal**: an unplayable source says why in Start Playback and Settings, and cannot be started.

**Independent test**: quickstart rows 11–13; row 14 only with the user's yes.

- [X] T034 [P] [US3] Write `TEST/domain/CannotPlayTest.kt`: null when `playable`; `RadioNotRunning` for a station, whatever its origin; `Other` for any other source. In `TEST/ui/MessagesTest.kt`: "Radio isn't running on the hub" and "The hub can't play this right now"
- [X] T035 [US3] Create `MAIN/domain/CannotPlay.kt` (`enum class CannotPlay { RadioNotRunning, Other }`, `cannotPlay(source)`) and add `cannotPlayText` to `MAIN/ui/Messages.kt`. Makes T034 pass
- [X] T036 [P] [US3] Write row tests: in `TEST/domain/StartPlaybackBuilderTest.kt`, `SourceOption.cannotPlay` is set and the A→Z order is unchanged; in `TEST/domain/SettingsBuilderTest.kt`, all three row types carry it, turned off or not; in `TEST/ui/settings/SettingsTextTest.kt`, the reason comes before "Playing in …" and the kind, and replaces a run-time row's "Added…" line
- [X] T037 [US3] Add `cannotPlay: CannotPlay?` to `SourceOption` in `MAIN/domain/StartPlaybackBuilder.kt` and to `HubSourceRow` and `RuntimeSourceRow` in `MAIN/domain/SettingsBuilder.kt`, and use it in the lines in `MAIN/ui/settings/SettingsText.kt`. Makes T036 pass
- [X] T038 [US3] Write view model tests in `TEST/ui/startplayback/StartPlaybackViewModelTest.kt`: an unplayable source cannot be selected; a selected one that becomes unplayable stays selected, turns Play off with its label unchanged, sets the reason and clears the consequence; `onPlay` then sends nothing; when it is playable again Play works without a new selection; the same in Change source mode; while another start is pending the reason is hidden
- [X] T039 [US3] In `MAIN/ui/startplayback/StartPlaybackUiState.kt` add `cannotPlay: CannotPlay?` (the selected source's), and in `MAIN/ui/startplayback/StartPlaybackViewModel.kt` decide it in `derive` and refuse the selection in `onSelectSource`. `rebuild` keeps the selection. Makes T038 pass
- [X] T040 [US3] Draw it from `design/screens/StartPlaybackUnplayable.dc.html`. `MAIN/ui/startplayback/SourceRow.kt`: tile, name and dot at 0.5 alpha, the reason at full strength in place of the kind, disabled, described as "<name>, <reason>". `MAIN/ui/startplayback/StartPlaybackScreen.kt`: the reason above Play with the info icon in `warningText`. `MAIN/ui/settings/SettingRows.kt`: the reason in `warningText`, tile at 0.5 alpha and the name in `textMuted`, in the configured, kept and run-time rows; the switch and the trash keep working

**Checkpoint**: all three stories work.

## Phase 6: Polish

- [ ] T041 [P] Update `AGENTS.md`:
  - "Project layout": `StationKeeper` in `ui/session/`; `RecentStationTracker` also counts station sources started from a list;
  - "Endpoints per screen": Now Playing's `PUT /api/v2/inputs/{id}/persistent`; removal in Settings covers kept sources;
  - "API": the three requests that write the hub's store wait 6 s;
  - "Domain rules": replace the `source = EPHEMERAL` rule with `origin` (`source` only for older hubs; run-time and kept sources can be removed), and add that `playable` is decided once per hub run for a kept source;
  - "Agreed details": the "Keep station" chip, and that removing a kept source always asks.
- [ ] T042 [P] Add `## [0.12.0-alpha] - Unreleased` to `CHANGELOG.md`, with a link to `specs/012-keep-station/`: keep the playing station; "Kept on the hub" in Settings, with removal; a source that cannot play says so; stations started from the source list count for "Recent"
- [ ] T043 [P] In `docs/hub-api-history.md` say what the app adopted of 0.1.35 since 0.12.0-alpha, and that `INPUT_ID_TAKEN` and `unplayableReason` are not used. Delete `docs/backlog/keep-a-station.md` and its row in `docs/backlog/INDEX.md`; point the links in `docs/backlog/playback-shortcuts.md`, `docs/backlog/source-start-link-reasons.md` and the Input line of `specs/012-keep-station/spec.md` to the spec or drop them
- [ ] T044 Run `./gradlew :androidApp:assembleDebug :composeApp:testAndroidHostTest :composeApp:allTests :composeApp:check`, read its own exit code, and fix what fails. Run it again after any later code change
- [ ] T045 (local) Run [quickstart.md](quickstart.md) §2 on the POCO against the real hub, following AGENTS.md "On-device verification". Agree rows 2–10 with the user first, and ask for row 14 by name. Record the build, device and evidence per row in `specs/012-keep-station/verification.md`, and check afterwards that the hub's inputs and volumes are as before
- [ ] T046 Update `docs/testing/full-app-test.md` for this feature, as its "Keeping this script current" says:
  - Now Playing: rows for quickstart 2–5, 7 and 15–17;
  - Start Playback: rows 6 and 11–13; correct any row that says a listed station does not reach "Recent";
  - Settings: rows 1 and 8–10; correct any row that expects a kept source under "From configuration";
  - the fixture: a station to keep, and the temporary `nothing://` input; the teardown removes both;
  - row 14 as an optional **User** row, since it restarts the hub;
  - the header: `0.12.0-alpha`, hub API 0.1.38 and the date.

## Dependencies

```
T001 → Phase 2 (T002–T005) → US1 (T006–T015) → US2 (T016–T033) → US3 (T034–T040)
all stories → T041–T044 → T045; T044 → T046
```

- Phase 2: T002–T003 and T004–T005 are independent of each other.
- US1: T010 and T011 before T013; T014 before T015. T012 stands alone.
- US2: T012 before T022; T020 before T029; T022 and T023 before T024; T025 before T031; T021 before T026;
  T029, T031 and T032 before T033.
- US3 needs US1's rows (T010, T015) but nothing from US2.
- T046 needs no hub: a cloud session may do it right after T044.

## Parallel examples

- Phase 2: T002 beside T004.
- US1: T006, T007, T008 and T009 (four test files).
- US2: T016, T017, T018 and T019; later T028 and T032, beside T024.
- US3: T034 first; T036 can be written beside it.
- Polish: T041, T042 and T043.

## Implementation strategy

1. Setup, Phase 2 and US1: Settings tells the truth about the two sources kept in production, and they can
   be removed. This is the MVP and can ship alone.
2. US2: keeping, once its undo exists.
3. US3: the rarest case, and the smallest gain.
4. Polish, the build gate, the on-device run, and the full app test as the last task.
