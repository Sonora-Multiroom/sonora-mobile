# Say when a playback fails

- **Status:** Proposed, not started. Written 2026-12-13.
- **Origin:** MOB-010, which leaves it out of scope; HUB-046 (API 0.1.38) reports why a playback ended.
- **Depends on:** MOB-010 ([specs/010-hub-event-stream](../../specs/010-hub-event-stream/spec.md)): the
  reason arrives only on the event stream. Related: [play-failure-reason](../../specs/tiny/play-failure-reason.md)
  (a play or move the hub refuses, which is a different case).
- **Effort:** Small.

## Problem

When a playback fails, for example a station stops answering, the hub removes it. On Rooms the card
just disappears. Now Playing returns to Rooms with the notice it gives for any playback that ended. A
person cannot tell a failure from someone else pressing Stop, so they do not know whether to start it
again or pick another source.

## Proposal

- On `route.removed` with `cause: FAILED`, say that playback failed, naming the source and the room or
  group, both taken from the playback as the app knew it before removing it.
- Say nothing new for the other causes. `SOURCE_ENDED` (a track or file finished) is a normal end, and
  stops and replacements are commands.
- Keep the cause on the change MOB-010 applies (`HubChange.RouteRemoved`), which drops it.

## Open questions

1. **What can be said without the stream?** A hub that offers no event stream, and a full read after a
   reconnect, show only that the playback is gone. Should the app stay silent then, as it does today?
2. **Failed while starting.** `FAILED` also covers a playback that never started. A start made on
   this phone may already report that, and the person must not be told twice.
3. **Someone else's playback.** Should every phone with the app open be told, or only when the failed
   playback is on the screen being looked at?
4. **Where it shows.** A notice that leaves after a few seconds is easy to miss (see
   [start-failure-above-play.md](start-failure-above-play.md)). Is it enough here?
