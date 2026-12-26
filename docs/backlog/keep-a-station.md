# Keep a station, and show kept sources as such (HUB-041)

**Status:** Proposed, not started. Written 2026-12-26.

**Origin:** HUB-041 (API 0.1.35): the hub keeps an input across restarts and says when one cannot play. The app's part comes
from the hub's backlog item `clients-adopt-stored-inputs.md`.

**Depends on:** nothing. `api/openapi.json` is at 0.1.38, which has the fields.

**Related:** [Shortcuts: one-tap playback](playback-shortcuts.md), whose *what* can point at a kept station;
[Say why a source from the list could not start](source-start-link-reasons.md), about the same list after a refused
start; `sonora-radio/docs/backlog/favourite-stations.md`, the radio extension's side of a favourite; the hub's
`sonora-multiroom/docs/backlog/clients-adopt-stored-inputs.md`.

**Effort:** Small–Medium.

## Problem

- `ApiMapping.kt` reads `source`, not `origin`, so a source the hub keeps shows as "Configured". Production has two.
- The app cannot keep the station that is playing.
- A source that cannot play looks like any other in the list. The app says so only after a start is refused
  (`INPUT_UNPLAYABLE`).

## Proposal

- Read `origin` (`CONFIGURATION`, `STORED`, `RUNTIME`); treat an unknown value as "not `RUNTIME`".
- Add "Keep this station" to a playing source (`PUT /api/v2/inputs/{id}/persistent`), with messages for `INPUT_ID_TAKEN` and
  `INPUT_STORE_FULL`.
- Show `playable: false` with its reason in the source list.
- For a favourite radio station, follow the rules in the hub's item (id `radio-<station uuid>`, look for the same address
  first).

## Open questions

1. Should a station started from "Pick a source" count for "Recent"? Today only starts from the radio screen do.
2. Where does "Keep this station" go? Needs a design pass.
