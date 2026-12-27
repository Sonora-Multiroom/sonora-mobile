# Data model: MOB-011

App-side types only; the hub's contract does not change. The spec's *pending share* is
`IncomingShare` while it waits for the coordinator, then a `SharedDraft` once it is handed to Start
Playback. Its *pending start* is `PendingStart`. "Key" below is the app's own name for a room
or a group, independent of the hub: `room:<id>` or `group:<id>`.

## Shared text → link (`domain/SharedLink.kt`)

`extractSharedLink(text: String): SharedLink` with
`data class SharedLink(val text: String, val explicit: Boolean)`. `explicit` is true when an
`http(s)` address was found; only then may a direct share start without a tap.

| Input | Result |
|---|---|
| Text containing `http://` or `https://` (scheme in any case) | `explicit = true`; `text` = the first such address, up to the first whitespace, with trailing punctuation removed (repeatedly): `.` `,` `;` `:` always; `)` `]` `}` only while the address holds more of it than of its opening bracket |
| No such address | `explicit = false`; the whole text, trimmed |
| Empty or blank | `explicit = false`; `""` |

Examples: `(see https://x.org/a).` → `https://x.org/a`; `https://en.wikipedia.org/wiki/Foo_(bar)` stays
whole.

`text` goes through `checkLink` unchanged (MOB-003). Nothing in the address is rewritten
(FR-003).

## Share target key and shortcut id (`domain/ShareTargets.kt`)

```kotlin
data class ShareTargetKey(val target: Target)          // Target.Room or Target.Group only
fun ShareTargetKey.storeKey(): String                  // "room:<id>" / "group:<id>"
fun shareTargetId(hubKey: String, key: ShareTargetKey): String   // "<hubKey>:room:<id>"
fun parseShareTargetId(id: String?, hubKey: String): ShareTargetKey?
fun hubKeyOf(address: HubAddress): String              // short, stable hash of the base URL, lowercase hex
```

`parseShareTargetId` returns null for a null id, the wrong hub key, an unknown kind, an empty id or
fewer than three parts. The id part is everything after the second `:` (ids may contain `:`); the
hub key is hex and never contains one.

## Offered targets (`domain/ShareTargets.kt`)

```kotlin
data class ShareTarget(val key: ShareTargetKey, val name: String)
fun offeredShareTargets(snapshot: HubSnapshot, excluded: Set<String>, recent: List<String>): List<ShareTarget>
```

- In: every room and group with `enabled = true` whose `storeKey()` is not in `excluded`. A room that
  is not connected stays in, since it may reconnect. A group with no rooms stays in.
- Out: turned-off ones, even when selected (FR-006).
- Order: keys in `recent` first, in that order; then the rest by name (case-insensitive), then by key.
- `ShareTargetSync` truncates the list to the publisher's `maxCount`. It republishes only when the
  *set* of (key, name) pairs in that prefix changes; a new order alone does not republish (R5).

## Recording a use (`ui/session/ShareUse.kt`)

`ShareUse.record(target)` calls `ShareTargetPublisher.reportUsed(shortcutId)` and
`ShareSelectionStore.recordUse(address, key)`. Callers: the coordinator before a direct start, and
`StartPlaybackViewModel` for a start from a share-opened screen (FR-020).

## Reading the intent (`domain/ShareIntent.kt`)

```kotlin
data class IntentFields(
    val action: String?, val type: String?, val text: CharSequence?, val shortcutId: String?,
    val targetExtra: String?, val launchedFromHistory: Boolean, val restored: Boolean,
    val coldStart: Boolean,
)
fun readIncoming(fields: IntentFields): IncomingShare?
```

Null when `restored` (onCreate with a saved state) or `launchedFromHistory`; for an action other
than `SEND` / `DEFAULT`; for a `SEND` whose type is not `text/*`. Otherwise it gives the share, or the
launcher entry (`DEFAULT` with `targetExtra`). It is pure and tested first; `MainActivity` only fills
`IntentFields`.

## Share selection (`data/ShareSelectionStore.kt`)

```kotlin
data class ShareSelection(val excluded: Set<String>, val recent: List<String>)
interface ShareSelectionStore {
    fun selection(address: HubAddress): Flow<ShareSelection>
    suspend fun setSelected(address: HubAddress, key: ShareTargetKey, selected: Boolean)
    suspend fun recordUse(address: HubAddress, key: ShareTargetKey)   // to the front, at most 50
}
```

It is stored as JSON under `share_selection` in the app's preferences file, keyed by `HubAddress.baseUrl`.
An unreadable value counts as `ShareSelection(emptySet(), emptyList())`. Keys of rooms and groups the
hub no longer lists stay stored and harmless: a room that comes back keeps its choice.

## "Play from other apps" rows (`domain/ShareSelectionBuilder.kt`)

```kotlin
data class ShareSelectionRow(
    val key: ShareTargetKey,
    val name: String,
    val memberNames: List<String>,   // groups only; empty for rooms
    val selected: Boolean,           // not in `excluded`
    val turnedOff: Boolean,          // enabled = false
)
data class ShareSelectionContent(val rooms: List<ShareSelectionRow>, val groups: List<ShareSelectionRow>,
                                 val selectedCount: Int, val total: Int)
```

- Rooms and groups are each sorted by name, then id.
- `selectedCount` = rows whose switch is on, turned off or not; `total` = all rows. This gives the
  Settings row's "<selectedCount> of <total> rooms and groups offered" (FR-017, canvas "6 of 7").
- A row that is `selected && turnedOff` draws the switch on, not dimmed, with "Off · not offered while
  off" (FR-018). A row that is not selected and turned off draws the switch off with the name muted.

## Pending start (`domain/PendingStartMatch.kt`; the starter in `ui/session/PlaybackStarter.kt`)

```kotlin
enum class StartOrigin { StartPlayback, Share, DirectShare }
data class PendingStart(
    val what: StartWhat,
    val target: Target,
    val names: StartNames,          // names.source null for a link
    val origin: StartOrigin,
    val address: HubAddress,        // the hub it was sent to
    val owner: Any?,                // the Start Playback entry's destination key; null for a direct share
    val routeId: String? = null,    // set when the hub answered with a route
    val answeredAfterSeq: Long? = null,
)

// a screen start reports through attempt, tagged with its owner
sealed interface StartAttempt { val owner: Any
    data class Starting(override val owner: Any) : StartAttempt
    data class Done(override val owner: Any, val route: Route, val seq: Long) : StartAttempt
    data class Failed(override val owner: Any, val failure: StartFailure) : StartAttempt
}
fun start(what, target, names, origin, owner: Any)        // StartPlayback / Share
suspend fun run(what, target, names): StartOutcome       // DirectShare; never writes attempt, never waits
sealed interface StartOutcome { Started(route, seq); Failed(failure); Busy; Dropped }
fun consume(owner: Any); fun detach(owner: Any)
```

The guard is `pending != null`: a second start of any origin is refused while one is pending.

State transitions (one at a time, `pending` is null between them):

```
start()/run() ──> Sending ──ok──> Answered(routeId) ──snapshot lists routeId or refreshSeq > fence──> null
                    │                                   (Rooms shows the playback's own card)
                    ├──error──> null + Failed(owner) / StartOutcome.Failed for a direct share
                    ├──timeout / lost answer──> recovery (MOB-003): found → Answered, else → failure
                    └──session address changes──> null, outcome dropped
```

A detached screen start's failure becomes the Rooms notice, as today. A direct share's failure goes
only to the coordinator.

## Has the pending start appeared? (`domain/PendingStartMatch.kt`)

`fun startedRoute(snapshot: HubSnapshot, pending: PendingStart): Route?` returns the route with
`pending.routeId`. Before the answer, it returns a live route on `pending.target` that plays what is
starting. For a source, that is the same input id. For a link or station, it is a runtime input with
the same address (`sameLink` / `sameStation`). This is the rule
`PlaybackStarter.findStarted` uses today, moved and tested first. The starter's recovery and the
"Starting…" card both use it.

## "Starting…" card (`domain/RoomsBuilder.kt`)

`RoomsBuilder.build(snapshot, pending: PendingStart?)`. `RoomsContent.Rooms` gains
`starting: StartingCard?`:

```kotlin
data class StartingCard(
    val title: String,        // the target's name (describeTarget); for a gone target, names.target
    val isGroup: Boolean,
    val what: String,         // source or station name, or "Link"
    val kind: SourceKind,     // Link for a link, Radio for a station, the source's kind otherwise
)
```

- Shown when `pending != null` and `startedRoute(snapshot, pending)` is null. The builder takes
  `build(snapshot, pending)`. `RoomsViewModel` passes `pending` only when `pending.address` equals
  the session's address, and null otherwise.
- `RoomsViewModel` combines the session with `starter.pending` and caches the build on the pair.
- Shown with any cards the target already has, first in the "Now playing" list.
- The rooms it covers leave the Idle list but do not count in `inUse` (design: "2 of 5 rooms in use").
- No action, no volume and no member line.
- When the connection is stale it is drawn stale like the rest of the screen.

## Direct-share decision (`domain/DirectShare.kt`)

```kotlin
sealed interface DirectShareDecision {
    data class StartNow(val target: Target, val uri: String, val names: StartNames) : DirectShareDecision
    data class OpenStartPlayback(val link: String, val target: Target?) : DirectShareDecision
}
fun decideDirectShare(snapshot: HubSnapshot?, key: ShareTargetKey?, link: SharedLink): DirectShareDecision
```

`link` is the output of `extractSharedLink`; `OpenStartPlayback.link` is its `text`. `StartNow.uri` is `LinkCheck.Valid.uri`, the address
that is sent.

| Case | Decision |
|---|---|
| `snapshot == null` (unreadable, no address) | Open, target kept when the key parsed |
| key null (unparsable, another hub) | Open, no target |
| target not in snapshot | Open, no target |
| turned off / not connected / group with no playable room | Open, no target (the tile shows dimmed) |
| link not valid (`checkLink` not `Valid`), or not `explicit` (a single word, `youtu.be/abc`) | Open, target |
| room or any covered room has a live route (any status but Stopped, announcements included) | Open, target |
| otherwise | StartNow |

## Incoming share and navigation (`ui/session/ShareCoordinator.kt`, `ui/nav/`)

```kotlin
data class IncomingShare(val text: String, val shortcutId: String?, val coldStart: Boolean, val fromLauncher: Boolean = false)
data class SharedDraft(val link: String, val target: Target?, val message: String?, val exitOnClose: Boolean)
sealed interface AppCommand {
    data object ShowRooms : AppCommand
    data class OpenStartPlayback(val shareId: Long) : AppCommand   // the draft waits in SharedDrafts
}
```

`AppCommands` is a buffered `Channel<AppCommand>` read through `receiveAsFlow()`: each command is
delivered once, also when it was sent before `AppNavigation` started collecting.

`Destination.StartPlayback` gains `shareId: Long? = null`, saved as `share:<n>`. The draft waits in
`SharedDrafts` (graph scope, `take(shareId): SharedDraft?`) until the view model takes it into its
`SavedStateHandle`. The new `Destination.ShareTargets` is saved as `share-targets`.
`AppBackStack.openShared(d)` replaces a Start Playback on top, or pushes `d`.

A launcher shortcut (R4) arrives as `IncomingShare(text = "", shortcutId, coldStart, fromLauncher =
true)`. Its draft is `SharedDraft("", target, null, exitOnClose = coldStart)`, followed by
`OpenStartPlayback(shareId)`, with no decision and no start.
