# Show a start that is still pending after Start Playback closes

- **Status:** Part of MOB-011 ([spec](../../specs/011-share-link-to-room/spec.md), User Story 4):
  the same card confirms a direct share. Written 2026-12-18.
- **Origin:** the "Starting…" proposal of the former `play-failure-reason` item, which
  [the tinyspec](../../specs/tiny/play-failure-reason.md) left out.
- **Depends on:** nothing.
- **Effort:** Small–Medium.

## Problem

A start outlives its screen (MOB-003): after Close or Back the request carries on, and Rooms shows
only its outcome. Until the hub answers, Rooms shows nothing: the hub resolves a link before it makes
a route, and its event stream reports a route only once it plays. A good link takes a couple of
seconds, an unreachable address about 10 s, and the app waits up to 30 s.

Only one start runs at a time (MOB-003), so Start Playback opened again in that time shows
"Starting…" with its choices locked, for whichever room was chosen before and without saying what is
starting.

Read from the code; neither was timed or tried on a device.

## Proposal

Rooms shows the app's own pending start on the room or group it was sent to, from `PlaybackStarter`,
until the outcome arrives. Another client's start cannot be shown this way (see "Hub gaps" in
[AGENTS.md](../../AGENTS.md)). A design pass is needed first.

## Open questions

- A card like a playback's, or a line on the idle room?
- Should Start Playback, opened again, say what is starting, or allow a second start to another room?
