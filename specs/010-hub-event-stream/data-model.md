# Data Model: Follow the Hub's Changes as They Happen

No new domain entity for the screens. `HubSnapshot` stays what they read.

## `HubChange` (domain)

One thing to apply to a snapshot. Built from a stream message by the data layer.

| Variant | From `event` | Applying it |
|---|---|---|
| `RoomUpdated(room)` | `output.updated` | replace the room with that id, else add |
| `GroupUpdated(group)` | `group.updated` | replace, else add |
| `SourceUpdated(source)` | `input.created`, `input.updated` | replace, else add |
| `SourceRemoved(id)` | `input.removed` | remove; unknown id: no change |
| `RouteUpdated(route)` | `route.created`, `route.updated` | replace, else add |
| `RouteRemoved(id)` | `route.removed` | remove; unknown id: no change. The cause is not used |
| `MasterMute(muted)` | `master-mute.updated` | set `masterMuted` |
| `Unreadable` | a known event whose data cannot be read | not applied; the session does a full read |

`applyChange(snapshot, change): HubSnapshot` is pure and tested first. For rooms, groups and sources,
replacing keeps the item's place in the list; screens sort those by name themselves.

**Playbacks have one order**: earliest `startedAt` first, those without one last, ties by id. The full
read and `applyChange` both produce it. Rooms and Now Playing take a room's first playback, so the
card keeps the one that started first when another joins the room (decided 2026-12-13). The hub's own
order cannot be used: `GET /api/v2/routes` has no stable order. The hub sets `startedAt` once; pausing
and moving keep it.

`output.route.updated`, `hub.info` after the first, and unknown events produce no `HubChange`.

Data is mapped with the same `toRoom()`, `toGroup()`, `toSource()`, `toRoute()` as a full read, so a
message and a read give the same object (FR-003). An item those functions reject (no id) is
`Unreadable`.

## `StreamSignal` (data)

What `HubRepository.events()` emits. See [contracts/hub-events.md](contracts/hub-events.md).

| Signal | Meaning |
|---|---|
| `Opened` | `hub.info` arrived: read the whole state now |
| `Change(change: HubChange)` | one change |
| `Ended(end: StreamEnd)` | last signal of the flow |

`StreamEnd`: `Closed` (the hub ended it), `Silent`, `Failed` (no connection), `NotOffered`,
`Refused(retryAfterMillis)`.

## Session state

`SessionState` and `Connection` keep their shape.

| Field | Rule now |
|---|---|
| `connection` | `Live` after a successful full read; `Unreachable` after a failed read, a failed stream open, or silence. A stream the hub closes changes nothing |
| `snapshot` | replaced by a full read; changed by `applyChange` while following |
| `refreshSeq` | advances only with a full read |

## Client identifier (on the phone)

One string, `[0-9a-f]{32}`, in its own file outside backups. Written once, never shown, not tied to
the hub address.
