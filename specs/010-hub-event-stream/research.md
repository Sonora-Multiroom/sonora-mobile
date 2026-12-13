# Research: Follow the Hub's Changes as They Happen

Sources: `api/openapi.json` 0.1.38; the hub's own source and `specs/046-sse-event-stream/`
(branch `046-sse-event-stream`, read 2026-12-13, not merged yet); this repository's code; Ktor 3.6.0
sources.

## What the hub does (facts the design relies on)

- `hub.info` is queued before the stream joins the list, so every later change follows it.
- A comment (`:keep-alive`) is sent after 5 s with nothing else.
- A stream with the same `clientId` replaces the old one. At most 8 streams. 503 carries
  `Retry-After: 30`. A switched-off stream answers 404.
- Volume-only changes are coalesced to one per 200 ms. A command that changes nothing sends nothing.
- `route.created` is sent when a route **starts playing**, not when it is reserved. `STARTING` and
  `STOPPING` are never announced. A full read can still return a `STARTING` route.
- A failed route is removed (`route.removed`, cause `FAILED`); it does not stay listed.
- `input.removed` can arrive before the `route.removed` of the route that used it.
- `OutputResponse.available` is fixed while the hub runs, so it needs no report.
- On the wire (production hub, 2026-12-13): chunked, not compressed even when gzip is offered, no
  space after `event:` and `data:`, `:keep-alive` every 5 s.

## R1. Read the stream as a plain streaming request, not with Ktor's SSE plugin

**Decision**: `prepareGet(…).execute { }` on a client without request timeout, reading
lines, with a small parser for `event`, `data`, comments and blank lines.

**Rationale**: `MockEngine` 3.6.0 does not declare `SSECapability`, so a request made with the plugin
fails in a test, and Constitution IV requires the stream to be tested against `MockEngine`. Reading
lines also shows the status, `Retry-After` and every keep-alive directly. No new dependency either
way.

**Alternatives**: the plugin with `showCommentEvents` (cannot be tested with `MockEngine`); OkHttp's
`EventSource` (Android only, hides comments).

## R2. Where silence is detected

**Decision**: in the repository's stream reader. No line for 10 s ends the stream as `Silent`. The
response and `hub.info` must arrive within 3 s (the usual hub timeout). No response is `Failed`. A 200
with no `hub.info` is `NotOffered`: something on the way that holds the stream back must leave the app
polling, not calling an answering hub unreachable (FR-014).

**Rationale**: the reader is the only place that sees keep-alives. It runs apart from the full read,
so a slow read cannot look like silence. The 3 s bound keeps recovery within 6 s (FR-013).

**Socket timeout** (found while implementing, from Ktor 3.6.0's OkHttp engine): cancelling a
streaming request does not interrupt the blocked socket read. The reconnect does not wait for it,
but with a silent hub the socket and its thread would stay. A 15 s socket timeout frees them; it is
past the 10 s silence limit, so it never ends a stream the app still listens to.

## R3. One session loop, three modes

**Decision**: `HubSession` stays the only loop. It is connecting, following the stream, or polling
(table in [contracts/hub-events.md](contracts/hub-events.md)). The full read is the same
`snapshot()` in all modes.

**Rationale**: screens already read one `SessionState`; none of them needs to know how it is filled.

**Alternatives**: a second object for the stream feeding the session (two writers of one state, and
the fence rule would span both).

## R4. The refresh counter and messages

**Decision**: `refreshSeq` advances only on a full read. A change message emits a new snapshot with the
same `refreshSeq`. `requestRefresh()` always does a full read.

**Rationale**: the fence rule means "a read that started after X". A message may describe something
from before X, so it must not pass a fence. Volume settling, Now Playing's "ended elsewhere", settings
removals and start recovery then keep working unchanged.

## R5. Changes that arrive during a full read

**Decision**: the reader feeds an unlimited channel. The loop applies what is buffered after the read
returns, then publishes once. It does the same for messages that are already waiting together.

**Rationale**: replaying a change the read already contains is harmless (the hub's contract), and
publishing once avoids showing the in-between states. It also usually hides the case where
`input.removed` comes just before its `route.removed`, which would otherwise show the source's
identifier for a moment.

## R6. Reconnect spacing

**Decision**: wait 0, then 1 s, then 2.5 s between attempts, staying at 2.5 s, whatever ended the last
one. Reset after a stream has been open for 10 s.

**Rationale**: recovery is at most 2.5 s + 3 s (FR-013: 6 s). A stream the hub closes at once, over
and over, does not spin.

## R7. When polling tries the stream again

**Decision**: after 404 or another refusal that will not change: on the next loop start (return to the
app, new address) and on the first successful read after a failed one. After 503 or another 5xx: the
same, and also once `Retry-After` (else 30 s) has passed.

**Rationale**: FR-016 and FR-017.

## R8. The client identifier

**Decision**: 32 random hex characters, kept in their own preferences file in a directory that backups
skip (`noBackupFilesDir` on Android; the platform supplies the path). If it cannot be stored, a value
kept for the process is used.

**Rationale**: the existing preferences file is backed up (`allowBackup="true"`), and two phones with
one identifier would keep replacing each other's stream (FR-015). A value per process alone would
leave the previous process's dead stream counting against the hub's 8.

**Alternatives**: excluding a key from backup (not possible, the rules work per file).

## R9. What relied on the 2.5 s poll

| Relied on it | Change |
|---|---|
| Recent stations (judged on each refresh) | The tracker asks for one full read when the earliest pending station becomes due |
| Extensions tab (re-read on each refresh) | Its own 2.5 s loop while the tab is open and the hub answers |
| Radio offer (asked when Start Playback opens) | Also asked again after the hub comes back, if it had been asked before |
| Radio offer's one retry after an unanswered request (waits for the next read) | It asks for that read |
| Volume settling, settings switches and removals, start recovery | None: each already calls `requestRefresh()` (confirmed per action path by tests) |
| Now Playing opened on a playback that has just gone, while the session was already connected | It asks for a read on first showing too |
| Start Playback after a failed start (reports are left aside while it runs) | It applies the session's current state again |

## R10. Testing on the phone without touching the hub's settings

**Decision**: a small forwarding proxy for the development PC (`scripts/hub-proxy.py`, Python
standard library). The app's hub address points at it. It logs each request and can answer the stream
with 404 or 503, stop forwarding without closing (silent loss), or close the stream.

**Rationale**: an older hub, a full hub and a silent hub cannot be made on the real one, and the log
is the only direct evidence for "no requests in a quiet house".

## R11. The 0.1.38 contract does not compile as generated

**Found** (2026-12-13): `openApiGenerate` writes `EventStreamMessage.kt`, the `oneOf` of the stream's
messages, as an interface with an `internal` nested class, which Kotlin refuses
(`compileAndroidMain` fails).

**Decision**: leave that one file out, with a generator ignore file
(`composeApp/openapi-generator-ignore`, set as `ignoreFileOverride`). Nothing else refers to it, and
the app reads the payloads with the ordinary response models.

**Verified**: with the line `**/models/EventStreamMessage.kt`,
`./gradlew :androidApp:assembleDebug :composeApp:testAndroidHostTest` succeeds, 930 tests, 0 failures.

**Note**: an ignored file left from an earlier generation is not deleted; remove
`composeApp/build/generated/openapi` once, or clean it in the task.

## R12. The order of playbacks

**Decision**: order by `startedAt`, then id, those without a start last, in the full read and after each
change ([data model](data-model.md)). A room's card shows the first.

**Rationale**: the hub lists routes from a `ConcurrentHashMap`, so their order says nothing, while
`applyChange` adds a new one at the end. Without one order, a room with two playbacks (allowed since
0.1.21) would change its card at the next full read. The owner chose "started first" (2026-12-13): an
announcement or a second source does not take the card.

**Alternatives**: started last (the newest takes the card until it ends); ordering only inside
`occupancy` (the lists of names in Settings and Start Playback would still differ between a report and
a read).

## Not done

- **Showing other clients' `Starting…`**: would need the hub to announce a route when it is reserved.
  Recorded as a hub gap in the spec and AGENTS.md.
- **A periodic safety read**: the hub closes a stream it cannot keep complete (`overload`, full
  queue), and every reconnect reads everything.
