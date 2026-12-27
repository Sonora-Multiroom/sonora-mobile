# Say why a source from the list could not start

- **Status:** Proposed, not started. Written 2026-12-18.
- **Origin:** the review of [play-failure-reason](../../specs/tiny/play-failure-reason.md), which gives
  the link reasons to pasted links only.
- **Depends on:** nothing.
- **Related:** [MOB-012](../../specs/012-keep-station/spec.md) marks a source that cannot play before a start.
- **Effort:** Small.

## Problem

`POST /api/v2/routes` answers 422 with a `reason` when the source's link could not be resolved (the
same reasons as `POST /api/v2/play`, HUB-042 and HUB-044). The app says "Couldn't start playback", so
for a source picked from the list, configured or stored, a person cannot tell a source to fix from a
service to wait for. Saved radio stations in that list are sources too.

Seen in the contract and the code, not on a hub: it is unchecked which sources the hub refuses this
way.

## Proposal

Map the reasons for a source start as for a link start, with copy that fits a source. "That link isn't
complete" and "this kind of link" speak of a link the person did not type, so they need their own
words, probably with the source's name.

## Open questions

- Should the message name the source, as a station's does?
- A station chosen on the radio screen keeps "Couldn't start <station>". Should a saved station from
  the list read the same?
