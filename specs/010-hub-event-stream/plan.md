# Implementation Plan: Follow the Hub's Changes as They Happen

**Branch**: `010-hub-event-stream` | **Date**: 2026-12-13 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/010-hub-event-stream/spec.md`

## Summary

While a screen is visible, the app keeps the hub's event stream open and applies each change to the
snapshot every screen already reads. It reads the whole state after each connect and after its own
actions, and polls as today only when the hub cannot offer the stream. Screens do not change.

Technically:
- **Stream**: `HubRepository.events()` reads `GET /api/v2/events` as a streaming request with its own
  line parser, and detects 10 s of silence ([R1](research.md#r1-read-the-stream-as-a-plain-streaming-request-not-with-ktors-sse-plugin),
  [R2](research.md#r2-where-silence-is-detected), [contract](contracts/hub-events.md)).
- **Apply**: a pure `applyChange(snapshot, change)` in `domain/` ([data model](data-model.md)).
- **Session**: `HubSession` gains the modes connecting, following and polling; `refreshSeq` still
  counts full reads only ([R3](research.md#r3-one-session-loop-three-modes),
  [R4](research.md#r4-the-refresh-counter-and-messages)).
- **What relied on the poll**: recent stations, the Extensions tab and the radio offer
  ([R9](research.md#r9-what-relied-on-the-25-s-poll)).
- **One order for playbacks**: started first, so the playback that stands for a room does not switch
  ([R12](research.md#r12-the-order-of-playbacks)).
- **Identity**: a random client identifier outside backups
  ([R8](research.md#r8-the-client-identifier)).
- **No** new dependency, no design change, no hub change.

## Technical Context

**Language/Version**: Kotlin 2.4.21, Compose Multiplatform 1.12.2

**Primary Dependencies**: Ktor 3.6.0, kotlinx.coroutines 1.11.0, DataStore 1.3.0 (all present)

**Storage**: one new preferences file for the client identifier, outside backups

**Testing**: `commonTest` with `kotlinx-coroutines-test` (virtual time) and Ktor `MockEngine`

**Target Platform**: Android (minSdk 26); iOS target kept, not built

**Project Type**: mobile app

**Performance Goals**: another client's change on screen within 1 s; no requests in a quiet house;
current state within 2 s of returning to the app

**Constraints**: foreground only; silent hub shown within 10 s; recovery within 6 s; a hub before
0.1.38 behaves as today

**Scale/Scope**: one hub, tens of rooms, groups and sources; at most 8 stream clients on the hub

## Constitution Check

*GATE: checked before research and again after design. Constitution 1.7.0.*

| Principle / rule | Verdict | How |
|---|---|---|
| I. API contract fidelity | PASS, one deviation (Complexity Tracking) | Only `/api/v2/**`; payloads decoded with the generated models inside `data/`; the hub gap (no report before a route plays) is in the spec and AGENTS.md. See the note below |
| II. Truthful UI | PASS | Nothing invented: state comes from reads and reports; stale state shown as today |
| III. Shared-first | PASS | All logic in `commonMain`; platforms only supply a file path |
| IV. Test-first | PASS | `applyChange`, the parser, the stream reader and the session modes are written test-first |
| V. Resilient LAN networking | PASS | Stream first, then a full read; polling only as fallback; nothing in the background |
| VI. Design and accessibility | PASS | No UI change |
| VII. Dependencies | PASS | None added |
| Workflow: full app test | TASK | `docs/testing/full-app-test.md` updated as the last task |
| Workflow: version | TASK | The first implementation commit sets `0.10.0-alpha`, `versionCode` 10 |

**Note on the contract jump (0.1.34 → 0.1.38)**: besides the stream, `POST /api/v2/play` no longer
lists 502 or 503 (refusals are 422 with a `reason` since 0.1.36), so the app's "link unreachable" and
"service down" messages can no longer appear. This feature does not touch that call; adopting the
reasons is [play-failure-reason](../../docs/backlog/play-failure-reason.md). `InputResponse` gains
`origin`, `playable` and `unplayableReason`, which the app ignores.

## Project Structure

### Documentation (this feature)

```text
specs/010-hub-event-stream/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/hub-events.md
└── tasks.md             # /speckit-tasks
```

### Source Code (repository root)

```text
composeApp/src/commonMain/kotlin/sonora/multiroom/mobile/
├── domain/HubChange.kt                 # new: HubChange, applyChange
├── data/HubRepository.kt               # + events(), StreamSignal
├── data/KtorHubRepository.kt           # + the stream request
├── data/SseParser.kt                   # new: lines -> events
├── data/HubEventMapping.kt             # new: message data -> HubChange
├── data/ClientIdStore.kt               # new
├── ui/session/HubSession.kt            # modes
├── ui/session/RecentStationTracker.kt  # due timer
├── ui/session/RadioAvailability.kt     # asks again after the hub returns
├── ui/settings/SettingsViewModel.kt    # extensions loop
├── ui/startplayback/StartPlaybackViewModel.kt  # the radio retry asks for its read
└── AppGraph.kt                         # client id wiring
androidApp/…/SonoraApplication.kt       # path under noBackupFilesDir
composeApp/src/iosMain/…/MainViewController.kt   # path (stub)
composeApp/src/commonTest/…             # tests; FakeRepository.events()
composeApp/build.gradle.kts             # ignoreFileOverride
composeApp/openapi-generator-ignore     # new: leaves out EventStreamMessage.kt
scripts/hub-proxy.py                    # new: on-device test proxy
docs/testing/full-app-test.md, docs/hub-api-history.md, AGENTS.md
```

**Structure Decision**: the existing layout. The change stays in `data/`, `domain/` and `ui/session/`,
plus two view models.

## Implementation notes for tasks

- After the version bump (the first commit, AGENTS.md), on the branch: `api/openapi.json` 0.1.38 and the `docs/hub-api-history.md` entries for
  0.1.35–0.1.38, with the version in AGENTS.md "API". Cloud sessions cannot refresh the contract.
  It only builds together with the generator ignore file of
  [R11](research.md#r11-the-0138-contract-does-not-compile-as-generated): commit both in one commit.
- Audit every action path for `requestRefresh()`: nothing else will correct the screen if a report
  does not come (a command that changed nothing sends none).
- `HubSessionTest`'s `CountingFactory` implements the repository by hand and needs `events()`.
- Check on the phone that moving between screens does not release the last holder (quickstart row 4);
  if it does, delay the close briefly.
- Check on the phone that cancelling the read closes the socket, and that keep-alives arrive one by
  one through OkHttp (rows 5 and 6).
- The hub's stream is not merged yet (pull request 25). Re-read its contract before the pull request
  for this feature.
- AGENTS.md "Project layout" and "Endpoints per screen" change with the code.

## Complexity Tracking

| Violation | Why needed | Simpler alternative rejected because |
|---|---|---|
| Principle I, "the client MUST be generated": the request for `operationId openEventStream` is written by hand in `KtorHubRepository` (its payload models are generated) | A generated call returns only when the body ends, and this body never ends | Adding the operation's tag to the generator filter gives a function the app cannot use. The path, query and headers are checked by tests (T011) |
