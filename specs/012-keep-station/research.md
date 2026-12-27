# Research: MOB-012 Keep a station

Decisions for the plan: what was chosen, why, and what else was considered. Sources, read 2026-12-27:
this repository, `api/openapi.json` 0.1.38, the hub's code and its HUB-041 spec, and
`GET /api/v2/inputs` on the production hub.

## R1. Reading `origin`, and telling an old hub from an unknown origin

**Decision**: `SourceOrigin` gains `Kept`. `toSource()` decides in this order:

1. `origin` is readable: `CONFIGURATION` → Configured, `STORED` → Kept, `RUNTIME` → Runtime.
2. `origin` is null but `playable` is not: the hub has HUB-041 and named an origin this app does not
   know → Unknown.
3. Both are null: an older hub → the old `source` field, as today.

**Rationale**: `HubJson` coerces an unrecognised enum value to null, so "unknown" and "absent" look the
same in the generated type. `playable` came with `origin` in API 0.1.35, and the hub always sends it.
Without rule 2, a runtime-like unknown origin would fall back to `EPHEMERAL` and be listed under "Added
from apps" with a remove action, against the spec's edge case.

**Alternatives**: read the raw JSON for `origin` (a second parse of every input, also on the event
stream); turn coercion off (one new value would fail a whole response, against Principle V).

## R2. When keeping is offered

**Decision**: `Source` gains `canBeKept`, true only when the hub itself said `origin = RUNTIME` (rule 1).
One function, `keepState(snapshot, source)`, answers `None`, `Offer` or `Kept`
([data model](data-model.md#keepstate)).

**Rationale**: a hub that names an origin has `PUT …/persistent`, both being API 0.1.35. So the app
needs neither a version check nor another request, and an older hub offers nothing by itself.

**Alternatives**: compare the hub's API version (the app reads none today); try and hide the action on a
404 (the hub also answers 404 for a source that is gone).

## R3. The same station

**Decision**: `stationId(uri)` gives the part after `radiobrowser://` up to a `#`, trimmed, in lower
case, or null. `sameStation(a, b)` compares these. Every existing caller gets the new rule.

**Rationale**: production has `radiobrowser://44ad083f-…#djfm`; the radio screen gives the address
without the label. Today's comparison is exact, so the two count as different. The callers (Recent, the
hiding of listed stations, "already playing", matching a pending start) all mean "the same station".

**Consequence**: a configured labelled station that is among the three "Recent" rows now leaves the
source list, as the spec says.

## R4. The request, its time limit and a lost answer

**Decision**: `keepSource(id)` calls the generated `InputsApi.persistInput`. The three requests that can
write the hub's store (`keepSource`, `setSourceEnabled`, `removeSource`) use a client that waits 6 s for
the answer; connecting still fails after 3 s. Reads keep 3 s.

After `Unreachable` or `Unexpected`, the app reads the state with `session.awaitFreshSnapshot()` and
reports a failure only if no kept source carries the station there. A refusal (any HTTP error status) is
final and needs no read.

**Rationale**: the hub gives a store write up to 5 s (`multiroom.store.write-timeout`). With 3 s the app
would give up first, and a read made right then could still show the station as not kept, so the read
alone does not prevent a false failure. Turning a kept source on or off and removing it write to the
same store and had the same problem. The radio requests already use this pattern (6 s over the hub's
5 s, MOB-009).

**Alternatives**: read again after a delay (slower, and still a guess); keep 3 s for the switch and the
removal (a slow store would say "Couldn't reach the hub").

## R5. The keep request outlives Now Playing

**Decision**: an app-scoped `StationKeeper` in `ui/session/`, with the owner idiom of `PlaybackStarter`.
`keep(source, owner)` runs in the app's scope. `keeping` is the set of source ids whose request runs or
whose confirmation is awaited. A failure goes to `failure` while the owner is attached; after
`detach(owner)` it goes to `AppMessages`, which Rooms shows.

On success the id stays in `keeping` until the first read that started after the answer (or 5 s without
one). The label changes to "Kept" only through the snapshot. The event stream's `input.updated`, which
the hub sends for a promotion, normally shows it at once.

An answer for a hub whose address has since changed is dropped.

**Rationale**: the spec says the request finishes and a failure is still said after the user leaves.
Rooms cannot say "this station", so there the message names it.

**Alternatives**: `viewModelScope` (cancelled on leaving); putting it into `SettingsActions` (its
messages belong to Settings, and its optimistic values are the opposite of what FR-008 asks).

## R6. A source from the list counts for "Recent"

**Decision**: when a start of a listed source is sent, `PlaybackStarter` looks the source up in the
snapshot and, if it is a station, remembers a `Station` made by `stationOf(source)`: the id as `uuid`,
the address without its label, the source's name, no details. On success it is tracked like a station
from the radio screen, so the 30-second rule is the same code.

`addRecent` keeps an existing entry's name and details when the new one carries none (no country, codec
or bitrate): the entry only moves to the top.

**Rationale**: the lookup happens at sending because the source may be gone when the answer arrives. The
address without the label is what `POST /api/v2/play` gets when the "Recent" row is used later.

**Alternatives**: ask `GET /api/radio/stations/{uuid}` for the details (the app must not call it).

## R7. Whether a source can play

**Decision**: `Source.playable` is `playable ?: true`. `cannotPlay(source)` answers null,
`RadioNotRunning` (a station) or `Other`. The hub's `unplayableReason` is not mapped at all, so it
cannot reach the screen. The two lines are "Radio isn't running on the hub" and "The hub can't play this
right now".

Start Playback keeps an unplayable source listed and keeps it selected if it already was. It cannot be
chosen, Play is off, and the reason stands where the "will stop" line would be.

**Rationale**: for a kept source the hub decides this once per run and caches it (`PlayabilityRule`), so
it changes only with a restart. The app then loses the stream, reconnects and reads everything, which
updates an open screen without new code. Extension states are not consulted: `playable` is the hub's own
answer to exactly this question.

**A way to test without touching the hub's setup**: `POST /api/v2/inputs` accepts a run-time input with
an address nothing plays, and reports `playable: false` for it (HUB-041, FR-004). That covers the `Other`
line on a phone. The `RadioNotRunning` line needs the radio extension off and a hub restart.

## R8. The Sources tab

**Decision**: `ConfiguredSourceRow` becomes `HubSourceRow`, used by both the configured and the kept
section, and gains `cannotPlay`. `SettingsContent` and `SettingsLists` gain `keptSources`. The switch row
gets an optional trailing slot for the trash button, left of the switch, as drawn. A run-time row shows
the reason in place of its "Added…" line when the source cannot play.

The second line shows, in this order: "Removing…", the reason, "Playing in …", kind and address.

**Removal**: `Confirmation.Remove` gains `kept`. For a kept source `removeConfirmation` always returns
one, with an empty `where` when nothing plays. The dialog's cancel button reads "Keep playing" when
something plays and "Cancel" otherwise; today it is fixed to "Keep playing".

**Rationale**: a kept source behaves as a configured one apart from its removal, so the row is shared.
An open question is rebuilt from each snapshot already, so it follows a playback that ends meanwhile.

## R9. The chip on the art panel

**Decision**: `KindPanel` stays decorative and silent; the chip is laid over it by a wrapping box, because
the panel clears the semantics of everything inside it. The chip's touch area is 44 dp high, 6 dp from
the panel's bottom, so its drawing is level with "Live stream". "Kept" is a polite live region, not a
button. One icon is added (a bookmark); the check mark exists. No new colour is needed: `accent`,
`warningText`, `positive` and `badgeScrim` match the artboard.

**Departure from the artboard**: it draws the failure notice light on dark; the app shows it in its
existing notice, as every other failure on this screen.

## R10. Dependencies and hub gaps

No new dependency and no hub change. No new hub gap: the hub reports a promotion on the event stream.
