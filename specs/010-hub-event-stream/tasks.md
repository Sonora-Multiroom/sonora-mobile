# Tasks: Follow the Hub's Changes as They Happen (MOB-010)

**Input**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/hub-events.md](contracts/hub-events.md),
[quickstart.md](quickstart.md), constitution 1.7.0

**Tests**: required. Constitution IV: write each test task first and see it fail before its
implementation task.

**Paths**: `MAIN` = `composeApp/src/commonMain/kotlin/sonora/multiroom/mobile`,
`TEST` = `composeApp/src/commonTest/kotlin/sonora/multiroom/mobile`.

**(local)** marks a task that needs the development PC, the hub or the phone. A cloud session cannot
do it.

**Before handing the branch to a cloud session**: a local session does T001–T003 and pushes. Without
T002 the branch has no 0.1.38 contract, and every later phase needs it.

## Phase 1: Setup

- [X] T001 In `gradle.properties` set `sonora.versionName=0.10.0-alpha` and `sonora.versionCode=10`, and commit that alone (AGENTS.md "Bump the app version first")
- [X] T002 (local) Add `composeApp/openapi-generator-ignore` with the single line `**/models/EventStreamMessage.kt`; in the `openApiGenerate` block of `composeApp/build.gradle.kts` set `ignoreFileOverride.set(layout.projectDirectory.file("openapi-generator-ignore").asFile.absolutePath)` ([research R11](research.md#r11-the-0138-contract-does-not-compile-as-generated)); delete `composeApp/build/generated/openapi`; run `./gradlew :androidApp:assembleDebug :composeApp:testAndroidHostTest`; commit both files **in one commit with** `api/openapi.json` (0.1.38, uncommitted in the local working tree; if it is not there, run `./gradlew refreshOpenApi` and check `info.version` is 0.1.38)
- [X] T003 Add these rows to the table in `docs/hub-api-history.md`, newest last, and in `AGENTS.md` "API" set the contract's version to 0.1.38 and its fetch date to 2026-12-13. **0.1.35** (HUB-041): stored inputs; `PUT /api/v2/inputs/{id}/persistent`; `InputResponse` gains `origin`, `playable`, `unplayableReason`; 409 reasons `INPUT_UNPLAYABLE`, `INPUT_ID_TAKEN`, `INPUT_STORE_FULL`; not adopted. **0.1.36** (HUB-042): a link `POST /api/v2/play` cannot resolve answers 422 with a `reason`; 502 and 503 are no longer listed, so the app's "link unreachable" and "service down" messages cannot appear; not adopted (backlog item `play-failure-reason`). **0.1.37** (HUB-044): 409 reasons `OUTPUT_UNREACHABLE`, `ROUTE_ENDED`, `ROUTE_NOT_LIVE`, `STOPPED_BY_COMMAND`; a transfer of a route that is gone answers 404; not adopted. **0.1.38** (HUB-046): `GET /api/v2/events`; followed since 0.10.0-alpha (MOB-010)

## Phase 2: Foundational (blocks every story)

- [X] T004 [P] Write `TEST/domain/HubChangeTest.kt` for `applyChange(snapshot, change)` as in [data-model.md](data-model.md): each `…Updated` replaces the item with that id **in place**, else appends it; each `…Removed` removes it and leaves the snapshot equal when the id is unknown; `MasterMute` sets `masterMuted`; `Unreadable` changes nothing; after every change the playbacks are ordered by `startedAt`, those without one last, ties by id. Add to `TEST/data/KtorHubRepositorySnapshotTest.kt` that `snapshot()` returns them in that order whatever order the hub lists them in
- [X] T005 Create `MAIN/domain/HubChange.kt`: `sealed interface HubChange` with `RoomUpdated(room)`, `GroupUpdated(group)`, `SourceUpdated(source)`, `SourceRemoved(id)`, `RouteUpdated(route)`, `RouteRemoved(id)`, `MasterMute(muted)`, `Unreadable`, the pure `applyChange`, and `List<Route>.inStartOrder()` ([research R12](research.md#r12-the-order-of-playbacks)), used by `applyChange` and by `snapshot()` in `MAIN/data/KtorHubRepository.kt`; adjust any existing expectation that relied on the hub's order; change "hub order" and "first live route" in the comments of `MAIN/domain/PlaybackRules.kt` to say start order (makes T004 pass)
- [X] T006 [P] Write `TEST/data/SseParserTest.kt` for a line-fed parser: `event:` and `data:` with and without one space after the colon (the hub sends none); several `data:` lines join with a newline; a blank line emits `SseEvent(event, data)` and resets; lines starting `:` and `id:` lines emit nothing; a block without `event` emits nothing
- [X] T007 Create `MAIN/data/SseParser.kt`: `internal class SseParser { fun feed(line: String): SseEvent? }` (makes T006 pass)
- [X] T008 Write `TEST/data/HubEventMappingTest.kt` for `toHubChange(event: String, data: String): HubChange?`, with bodies shaped by `api/openapi.json`: `output.updated`→`RoomUpdated`, `group.updated`→`GroupUpdated`, `input.created`/`input.updated`→`SourceUpdated`, `input.removed` `{"inputId"}`→`SourceRemoved`, `route.created`/`route.updated`→`RouteUpdated`, `route.removed` `{"routeId","cause"}`→`RouteRemoved` (any cause), `master-mute.updated` `{"muted"}`→`MasterMute`; `output.route.updated`, `hub.info` and an unknown event → `null`; broken JSON, a missing id or a missing `muted` in a known event → `Unreadable`; unknown fields and unknown enum values are tolerated; each mapped object equals the one a full read gives for the same JSON
- [X] T009 Add `toHubChange` in `MAIN/data/HubEventMapping.kt`, decoding with `HubJson` into the generated `OutputResponse`, `GroupResponse`, `InputResponse`, `RouteResponse`, `MasterMuteResponse`, `InputRemovedPayload`, `RouteRemovedPayload` and reusing `toRoom()`, `toGroup()`, `toSource()`, `toRoute()` from `MAIN/data/ApiMapping.kt` (makes T008 pass)
- [X] T010 In `MAIN/data/HubRepository.kt` add `fun events(clientId: String): Flow<StreamSignal>` with `StreamSignal` (`Opened`, `Change(change)`, `Ended(end)`) and `StreamEnd` (`Closed`, `Silent`, `Failed`, `NotOffered`, `Refused(retryAfterMillis)`), documented from [contracts/hub-events.md](contracts/hub-events.md). Keep the build green: `KtorHubRepository` emits `Ended(NotOffered)` for now; `FakeRepository` in `TEST/ui/rooms/FakeHub.kt` emits `Ended(NotOffered)` by default and gains `followStream()`, after which each `events()` call opens a new channel-backed flow the test can send signals to, records the client id, and counts open and cancelled streams; `CountingFactory` in `TEST/ui/session/HubSessionTest.kt` gets `events()` that counts a call and emits `Ended(Failed)`
- [X] T011 Write `TEST/data/KtorHubRepositoryEventsTest.kt` with `MockEngine` (set its `dispatcher` to the test dispatcher so time is virtual) answering with a `ByteReadChannel` the test writes into. Cover: the request is `GET /api/v2/events?clientId=…` with `Accept` containing `text/event-stream` (ContentNegotiation may add `application/json`) and `Accept-Encoding: identity`; `Content-Type: text/event-stream;charset=UTF-8` is accepted; a multi-byte name split across two writes arrives whole; `hub.info` → `Opened`; later events → `Change`; body end after `Opened` → `Ended(Closed)`; IO error after `Opened` → `Ended(Closed)`; connect failure, no response within 3 s, or a body that ends before `hub.info` → `Ended(Failed)`; a 200 event stream with no `hub.info` within 3 s → `Ended(NotOffered)`; 10 s without any line after `Opened` → `Ended(Silent)`, while a `:keep-alive` every 5 s keeps it open for minutes; 503 with `Retry-After: 30` → `Ended(Refused(30000))`, 500, or 503 without the header or with a `Retry-After` that is not a number → `Refused(30000)`; 404, 400, 406, or 200 `application/json` → `Ended(NotOffered)`; cancelling the collection cancels the request
- [X] T012 Implement `events()` in `MAIN/data/KtorHubRepository.kt` ([research R1, R2](research.md#r1-read-the-stream-as-a-plain-streaming-request-not-with-ktors-sse-plugin)): a client from `client.config { install(HttpTimeout) { … } }` with `HttpTimeoutConfig.INFINITE_TIMEOUT_MS` for request and socket and `HUB_TIMEOUT_MILLIS` to connect; a `channelFlow` whose reader does `prepareGet(…).execute { }` and passes the status, headers and each line of `bodyAsChannel()` to the consumer, which applies the 3 s and 10 s limits, feeds `SseParser` and `toHubChange`, and emits exactly one `Ended`. Rethrow `CancellationException`; no other exception leaves the flow. Do not use Ktor's SSE plugin (`MockEngine` cannot run it) (makes T011 pass)
- [X] T013 [P] Write `TEST/data/ClientIdStoreTest.kt` (set up DataStore as `HubAddressStoreTest.kt` does): the id matches `[0-9a-f]{32}`; it is the same on a second call and from a second store on the same file; a stored value that does not match `[A-Za-z0-9_-]{1,64}` is replaced; if the file cannot be written, one value is kept for the life of the object
- [X] T014 Create `MAIN/data/ClientIdStore.kt` (`interface ClientIdStore { suspend fun clientId(): String }`, `DataStoreClientIdStore` with key `client_id` and 16 bytes from `kotlin.random.Random` as hex). In `MAIN/AppGraph.kt` take a `clientIdPath` next to `dataStorePath` and build the store on its **own** file. In `androidApp/src/main/kotlin/sonora/multiroom/mobile/android/SonoraApplication.kt` pass `noBackupFilesDir.resolve("client.preferences_pb").absolutePath`. In `composeApp/src/iosMain/kotlin/sonora/multiroom/mobile/MainViewController.kt` pass a file next to the existing one, with a comment that it must be excluded from backup when iOS is enabled (makes T013 pass)

**Checkpoint**: all tests pass; the app still behaves as before.

## Phase 3: User Story 1 - Changes made elsewhere show at once (P1)

**Goal**: while the stream works, changes appear as they are reported and nothing is polled.

**Independent test**: quickstart rows 1–3, 10 and 11.

- [X] T015 [US1] Add following-mode tests to `TEST/ui/session/HubSessionTest.kt` using `followStream()`: no `snapshot()` before `Opened`; exactly one after it, then none for 10 minutes; a `Change` updates `snapshot` and leaves `refreshSeq` as it was; `Change(Unreadable)` causes one full read; `requestRefresh()` causes one read and `awaitFreshSnapshot()` returns it; changes sent while a delayed read runs are applied on top of its result and published once; the client id reaches `events()`
- [X] T016 [US1] Rework the loop in `MAIN/ui/session/HubSession.kt` as in [contracts/hub-events.md](contracts/hub-events.md) "Connecting" and "Following" ([research R3–R5](research.md#r3-one-session-loop-three-modes)): collect `events()` into a `Channel(UNLIMITED)`; on `Opened` do a full read; then `select` between `refreshNow` and the signals; drain all waiting changes before publishing once; `refreshSeq` advances only with a read; clear `refreshNow` when a read starts; never two reads at once; drop anything for a repository that is no longer current. A stream that ends before `Opened` falls back to today's polling; one that ends after it reconnects after 2.5 s (T023 refines both). Add a `clientId: suspend () -> String` constructor parameter (default: one random value per process) and pass `ClientIdStore::clientId` from `MAIN/AppGraph.kt`. Update the class comment (makes T015 pass, existing tests stay green)
- [X] T017 [US1] Prove that nothing waits for a poll that no longer comes, in every place that waits on `refreshSeq`. With `followStream()` and **no** `Change` sent, add tests that each action's pending state settles and the screen shows the read's result: master mute, pause and stop in `TEST/ui/rooms/RoomsViewModelControlsTest.kt`; stop, move and pause in `TEST/ui/nowplaying/NowPlayingViewModelTest.kt`, plus "a `RouteRemoved` change returns to Rooms with the usual notice"; a switch and a removal in `TEST/ui/session/SettingsActionsTest.kt`; a released volume drag in `TEST/ui/session/VolumeDragControllerTest.kt`, plus "a `RoomUpdated` change during a drag does not move the pill"; a start in `TEST/ui/session/PlaybackStarterTest.kt` (the new playback is in the snapshot after the read the start asks for). Fix any action path that does not end in `session.requestRefresh()`. One wait has no request in front of it: the radio offer's retry in `onVisible()` of `MAIN/ui/startplayback/StartPlaybackViewModel.kt`. Add to `TEST/ui/startplayback/StartPlaybackViewModelTest.kt` that radio is offered when `extensions()` is unreachable once and then answers, with `followStream()` and no changes; make it pass by calling `session.requestRefresh()` after taking the fence
- [X] T018 [P] [US1] Add to `TEST/ui/session/RecentStationTrackerTest.kt`, with `followStream()` and no changes: a playing station becomes recent after 30 s because the tracker asks for one read; a pending route that is past due but not `Active` causes no repeated reads
- [X] T019 [US1] In `MAIN/ui/session/RecentStationTracker.kt`, after judging, schedule one `session.requestRefresh()` for the earliest `playingSince + RECENT_AFTER_MILLIS` (from `MAIN/domain/Radio.kt`) that is still in the future, cancelling the previous timer; schedule nothing for a due time already past. Update the class comment (makes T018 pass)
- [X] T020 [P] [US1] In `TEST/ui/settings/SettingsViewModelTest.kt` replace `extensionsAreFetchedOnceWhenTheTabIsShownAndAfterEachRefresh` with: on the Extensions tab with `followStream()` they are fetched when shown and every 2.5 s; not on other tabs, when hidden or while the hub is unreachable; at once when it is back
- [X] T021 [US1] In `MAIN/ui/settings/SettingsViewModel.kt` change `followExtensions()` to follow "connection is `Live`" (`map`, `distinctUntilChanged`, `collectLatest`) and, while live, fetch then `delay(2500)` in a loop (makes T020 pass)

**Checkpoint**: live updates work on a steady network. **Do not ship here**: without US2 a
reconnect can leave the screen wrong.

## Phase 4: User Story 2 - The picture is right after every interruption (P2)

**Goal**: every reconnect reads everything; a lost hub shows as unreachable and recovers by itself.

**Independent test**: quickstart rows 4–7, 12 and 13.

- [X] T022 [US2] Add to `TEST/ui/session/HubSessionTest.kt`: `Ended(Closed)` → a new stream and a full read, never `Unreachable`; `Ended(Silent)` → `Unreachable` at once with the snapshot kept, then reconnect; repeated `Failed` waits 0, 1 s, 2.5 s, 2.5 s, and the sequence restarts after a stream stayed open 10 s; a stream that answers `Opened` then `Ended(Closed)` every time is opened with the same waits, not in a tight loop; a failed read while following → `Unreachable`, that stream cancelled, a new one after the wait; `requestRefresh()` cuts a wait short; data is live within 6 s of the hub answering again; releasing the last holder cancels the stream and nothing is asked until `acquire()`, which opens a new one and reads; that `acquire()`, and a new address, open it at once even when the wait had reached 2.5 s; a new address cancels the old stream and ignores its changes
- [X] T023 [US2] Implement those rules in `MAIN/ui/session/HubSession.kt` ([research R6](research.md#r6-reconnect-spacing), contract "Connecting" and "Following"); use the injected `now()` to see how long a stream stayed open (makes T022 pass)
- [X] T024 [P] [US2] Add to `TEST/ui/session/RadioAvailabilityTest.kt`: after `Unreachable` → `Live` the extensions are asked again if they had been asked before, and not asked if the state is still `Unknown`
- [X] T025 [US2] Implement that in `MAIN/ui/session/RadioAvailability.kt` and update its class comment (makes T024 pass)

**Checkpoint**: US1 and US2 together are the smallest thing worth shipping.

## Phase 5: User Story 3 - A hub without live updates works as before (P3)

**Goal**: an older, switched-off or full hub is polled, silently, and the stream is taken when it
becomes available.

**Independent test**: quickstart rows 8 and 9.

- [X] T026 [US3] Add to `TEST/ui/session/HubSessionTest.kt`: after `NotOffered` reads run every 2.5 s with `connection` `Live` and `events()` is not called again while reads succeed; after `release`/`acquire` or a new address it is; after a failed read followed by a good one it is; after `Refused(30000)` polling runs and `events()` is called again once 30 s passed, and when that answers `Opened` polling stops; when a retry ends `NotOffered` or `Refused` again, reads stay 2.5 s apart (no extra read)
- [X] T027 [US3] Implement the "Polling" row of [contracts/hub-events.md](contracts/hub-events.md) in `MAIN/ui/session/HubSession.kt` ([research R7](research.md#r7-when-polling-tries-the-stream-again)); polling resumed after a retry waits one interval before its first read (makes T026 pass)

**Checkpoint**: all three stories pass their tests.

## Phase 6: Polish

- [X] T028 [P] Create `scripts/hub-proxy.py` (Python 3 standard library only, `--hub URL --port 8081`, `ThreadingHTTPServer` on all interfaces): forwards GET, PUT, POST and DELETE to the hub, passes `/api/v2/events` through line by line without buffering, and logs time, method, path and status of each request. Commands typed on stdin: `pass`; `404` (the stream path answers 404); `503` (it answers 503 with `Retry-After: 30`); `freeze` (stop sending on open connections and leave new requests unanswered, without closing); `drop` (close open streams once). `404` and `503` also close open streams
- [X] T029 [P] In `AGENTS.md` update "Project layout" (`HubSession` follows the stream and polls as a fallback) and "Endpoints per screen" (add `GET /api/v2/events`; extensions are read every 2.5 s while their tab is open) and in "Domain rules" say that the one playback a room shows is the one that started first
- [X] T030 [P] Add to `CHANGELOG.md` `## [0.10.0-alpha] - Unreleased` with a link to `specs/010-hub-event-stream/`: changes made elsewhere show at once; the phone stops asking while nothing happens; older hubs work as before; a silently lost hub shows after up to 10 s; on a hub with live updates another client's start shows once it plays
- [X] T031 Run `./gradlew :androidApp:assembleDebug :composeApp:testAndroidHostTest :composeApp:allTests :composeApp:check`, read its own exit code, and fix what fails. Run it again after any later code change
- [X] T032 (local) Run [quickstart.md](quickstart.md) §2 on the phone against the real hub, following AGENTS.md "On-device verification", and record build, device and evidence per row in `specs/010-hub-event-stream/verification.md`. If row 4 shows a new stream on each screen change, delay the close in `HubSession.release()` by 1 s, with a test
- [X] T033 (local) Before the pull request, compare `/api-docs` and pull request 25 of `tiger-seo/multiroom-ai` with `api/openapi.json` and [contracts/hub-events.md](contracts/hub-events.md); if the stream changed, refresh the contract and adjust. Delete `docs/backlog/hub-event-stream.md` and its row in `docs/backlog/INDEX.md`, and drop the link to it in spec.md
- [X] T034 Update docs/testing/full-app-test.md for this feature: add a section `## LU. Live updates` after `ST` with rows for quickstart rows 1–3, 5–11 and 14 (fixture: `scripts/hub-proxy.py` for 6–9); in `X1` and `X2` allow up to 10 s for the banner; adjust any row that expects a refresh every 2.5 s, including the meaning of "Within a refresh" under "How to run it" and R3's count of polls in Loki; set the header to `0.10.0-alpha`, hub API 0.1.38 and the date

## Dependencies

```text
T001 → T002 → T003
T002 → Phase 2 → US1 (T015–T021) → US2 (T022–T025) → US3 (T026–T027) → T031 → T032 → T033
T031 → T034
```

- In Phase 2: T005 before T009 and T010; T007 and T009 before T012; T010 before T011.
- US1 to US3 all change `HubSession.kt` and `HubSessionTest.kt`, so they run in this order.
- T024–T025 need only T016.
- T028 is needed by T032.
- T034 needs no hub: a cloud session may do it right after T031.

## Parallel examples

- Phase 2: T004, T006 and T013 (three new test files).
- US1: T018 and T020 (different test files), after T016.
- US2: T024 beside T022.
- Polish: T028, T029 and T030.

## Implementation strategy

1. Setup and Foundational; the app behaves as before.
2. US1, then US2, and stop to try it on the phone: this is the first shippable state.
3. US3, then Polish.

Commit after each pair of test and implementation, with a Conventional Commit message.
