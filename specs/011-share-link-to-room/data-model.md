# Data model: MOB-011

App-side types only; the hub's contract does not change. "Key" below is the app's own name for a room
or a group, independent of the hub: `room:<id>` or `group:<id>`.

## Shared text → link (`domain/SharedLink.kt`)

`extractSharedLink(text: String): String`

| Input | Result |
|---|---|
| Text containing `http://` or `https://` (scheme in any case) | The first such address, up to the first whitespace, with trailing `.` `,` `;` `:` `)` `]` `}` removed (repeatedly) |
| No such address | The whole text, trimmed |
| Empty or blank | `""` |

The result goes through `checkLink` unchanged (MOB-003). Nothing in the address is rewritten
(FR-003).

## Share target key and shortcut id (`domain/ShareTargets.kt`)

```kotlin
data class ShareTargetKey(val target: Target)          // Target.Room or Target.Group only
fun ShareTargetKey.storeKey(): String                  // "room:<id>" / "group:<id>"
fun shareTargetId(hubKey: String, key: ShareTargetKey): String   // "<hubKey>|room|<id>"
fun parseShareTargetId(id: String?, hubKey: String): ShareTargetKey?
fun hubKeyOf(address: HubAddress): String              // short, stable hash of the base URL
```

`parseShareTargetId` returns null for a null id, the wrong hub key, an unknown kind, an empty id or
fewer than three parts. The id part is everything after the second `|` (ids may contain `|` and `:`).

## Offered targets (`domain/ShareTargets.kt`)

```kotlin
data class ShareTarget(val key: ShareTargetKey, val name: String)
fun offeredShareTargets(snapshot: HubSnapshot, excluded: Set<String>, recent: List<String>): List<ShareTarget>
```

- In: every room and group with `enabled = true` whose `storeKey()` is not in `excluded`. A room that
  is not connected stays in, since it may reconnect. A group with no rooms stays in.
- Out: turned-off ones, even when selected (FR-006).
- Order: keys in `recent` first, in that order; then the rest by name (case-insensitive), then by key.
- Equality of two lists (same keys, names and order) decides whether `ShareTargetSync` republishes.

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
                                 val offered: Int, val total: Int)
```

- Rooms and groups are each sorted by name, then id.
- `offered` = rows that are selected and not turned off; `total` = all rows (the Settings row's
  "<offered> of <total> rooms and groups offered").
- A row that is `selected && turnedOff` draws the switch on and dimmed, with "Off · not offered while
  off" (FR-018). A row that is not selected and turned off draws the switch off with the name muted.

## Pending start (`ui/session/PlaybackStarter.kt`)

```kotlin
enum class StartOrigin { StartPlayback, Share, DirectShare }
data class PendingStart(
    val what: StartWhat,
    val target: Target,
    val names: StartNames,          // names.source null for a link
    val origin: StartOrigin,
    val routeId: String? = null,    // set when the hub answered with a route
    val answeredAfterSeq: Long? = null,
)
```

State transitions (one at a time, `pending` is null between them):

```
start() ──> Sending ──ok──> Answered(routeId) ──snapshot lists routeId or refreshSeq > fence──> null
               │                                   (Rooms shows the playback's own card)
               ├──error──> null + failure (notice, or back to the coordinator for DirectShare)
               └──timeout / lost answer──> recovery (MOB-003): found → Answered, else → failure
```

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

- Shown when `pending != null` and the snapshot lists no route with `pending.routeId`.
- Shown with any cards the target already has, first in the "Now playing" list.
- The rooms it covers leave the Idle list but do not count in `inUse` (design: "2 of 5 rooms in use").
- No action, no volume and no member line.
- When the connection is stale it is drawn stale like the rest of the screen.

## Direct-share decision (`domain/DirectShare.kt`)

```kotlin
sealed interface DirectShareDecision {
    data class StartNow(val target: Target, val link: String, val names: StartNames) : DirectShareDecision
    data class OpenStartPlayback(val link: String, val target: Target?) : DirectShareDecision
}
fun decideDirectShare(snapshot: HubSnapshot?, key: ShareTargetKey?, sharedText: String): DirectShareDecision
```

| Case | Decision |
|---|---|
| `snapshot == null` (unreadable, no address) | Open, target kept when the key parsed |
| key null (unparsable, another hub) | Open, no target |
| target not in snapshot | Open, no target |
| turned off / not connected / group with no playable room | Open, no target (the tile shows dimmed) |
| link not valid (`checkLink` not `Valid`) | Open, target |
| room or any covered room has a live route (any status but Stopped, announcements included) | Open, target |
| otherwise | StartNow |

## Incoming share and navigation (`ui/session/ShareCoordinator.kt`, `ui/nav/`)

```kotlin
data class IncomingShare(val text: String, val shortcutId: String?, val coldStart: Boolean, val fromLauncher: Boolean = false)
data class SharedDraft(val link: String, val target: Target?, val message: String?, val exitOnClose: Boolean)
sealed interface AppCommand {
    data object ShowRooms : AppCommand
    data class OpenStartPlayback(val draft: SharedDraft) : AppCommand
}
```

`Destination.StartPlayback` gains `shared: SharedDraft? = null`, and the new `Destination.ShareTargets`
(saved as `share-targets`).

A launcher shortcut (R4) arrives as `IncomingShare(text = "", shortcutId, coldStart, fromLauncher =
true)`. It becomes `OpenStartPlayback(SharedDraft("", target, null, exitOnClose = false))` with
no decision and no start.
