# A rotation can reset screens whose destination has unsaved fields

- **Status:** Proposed. Found by the MOB-011 design review on 2026-12-18; not yet checked on a phone.
- **Origin:** [MOB-011 research R10](../../specs/011-share-link-to-room/research.md).
- **Depends on:** nothing.
- **Effort:** Small.

## Problem

The back stack is saved as strings (`encodeDestination` in `ui/nav/Destinations.kt`). Some fields of a
destination are not in that string:
- `StartPlayback.fixedName` ("Change source…", MOB-008);
- `NowPlaying.startedAfterSeq` and `NowPlaying.targetName` (MOB-003).

Navigation 3 (navigation3-runtime 1.2.0) keys an entry's view model and saved state by the
destination's `toString()`. After a configuration change the restored destination lacks those
fields, so its key differs from the old one. The screen can then get a new, empty view model: Change
source… might lose the playback's name, and a Now Playing opened just after a start might say
"ended" too early. The comments in `Destinations.kt` assume that the view model keeps the values, and
that holds only while the key stays the same.

## Proposal

1. Confirm on a phone: open Change source… and rotate; open Now Playing from a start and rotate at
   once.
2. If it happens, save those fields in the string, or give the destination a stable saved id and
   keep the extra values in the view model's `SavedStateHandle`, as MOB-011 does for a shared draft
   (`share:<n>`).
3. Add an `encodeDestination`/`decodeDestination` round-trip test asserting that every destination
   restores *equal* to itself.

## Open questions

- None. The manifest declares no `configChanges`, so a rotation recreates the activity.
