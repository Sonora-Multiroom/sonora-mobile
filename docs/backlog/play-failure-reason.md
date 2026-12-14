# Say why a play or a move was refused

- **Status:** Proposed, not started. Written 2026-12-06.
- **Origin:** HUB-042 (API 0.1.36) and HUB-044 (API 0.1.37). Replaces the hub item `clients-adopt-play-failure-reason.md`.
- **Depends on:** nothing. Related: `start-failure-above-play.md` (where the line is shown).
- **Effort:** Small.

## Problem

The hub tells a client what to do next (API 0.1.37):

- **422 with a `reason` on a link that could not be resolved** (HUB-042, extended by HUB-044): `INVALID_INPUT`
  (a YouTube link with no video id), `UNSUPPORTED_RESOURCE` (a playlist, channel, profile or page, or an unknown
  SoundCloud track), `PRIVATE_RESOURCE`, `BLOCKED_RESOURCE` (including a SoundCloud track the region may only
  preview), `UPSTREAM_AUTH_FAILED`, `UPSTREAM_UNAVAILABLE`, `UPSTREAM_PROTOCOL_ERROR`. The first four mean correct or
  drop the link; the last three mean try later.
- **409 on a refused request** (HUB-044): `OUTPUT_UNREACHABLE` (a configuration change and a restart clear it),
  `ROUTE_ENDED`, `ROUTE_NOT_LIVE` (retry once the route is live) and `STOPPED_BY_COMMAND` (a command stopped or
  replaced the request). A transfer of a route that no longer exists is 404.

The rule for a 409: a client retries none automatically, except `ROUTE_CHANGING_OUTPUTS`. Not `ROUTE_NOT_LIVE`
either: its caller retries once the route is live. Any other reason, `OUTPUT_UNREACHABLE` and `STOPPED_BY_COMMAND`
included, and an unknown one, is shown to the person, because a retry can undo a newer command or fail for good.

Start Playback and the move sheet show a generic failure. A person cannot tell a link to fix from a hub to wait
for, and a played link no longer appears before it is ready, so a pending play needs a "Starting…" state.

## Proposal

- Re-fetch `api/openapi.json` at API 0.1.37 and note the version it was fetched at.
- Map each `reason` to a short message in the person's words. An unknown reason shows the hub's `detail`.
- Never retry a 409 automatically, except `ROUTE_CHANGING_OUTPUTS`; show the reason and let the person act.
- Show "Starting…" while a play is pending.

## Open questions

- Should a give-way (`STOPPED_BY_COMMAND`) be shown at all, since the person's newer command is what stopped it?
