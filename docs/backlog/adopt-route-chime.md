# Adopt HUB-040: a chime before a playback

**Status:** Proposed, not started.

**Origin:** HUB-040 (API 0.1.34) lets a route start with a short sound; the hub's backlog item
`route-chime.md` lists the app among the clients.

**Depends on:** `api/openapi.json` at 0.1.34 or later: done, committed 2026-11-15 (see
[hub-api-history.md](../hub-api-history.md)). The app reads and sends no chime yet.

**Effort:** Small–Medium. No contract refresh left; domain mapping, one new hub call, a Start Playback
row, a label on Rooms, and tests.

## Problem

The app cannot start a playback with a chime or show that a room, group or source has one.

## Proposal

- Adopt `chime` on the play request, `chime` on outputs and groups, and
  `defaultChime` on inputs; `GET /api/v2/chimes` lists the ids (absent means no setting, `none` means no
  chime).
- Start Playback (MOB-003): an optional "Chime" row, shown only when the hub lists chimes, defaulting to
  "Room's setting".
- Show a room's or group's configured chime as a small label; setting it stays in the hub's configuration.

## Open questions

1. Is a per-playback chime wanted at all, or only the labels? Needs a design pass.
