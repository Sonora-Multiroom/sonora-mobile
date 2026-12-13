# Follow the hub's event stream instead of polling

**Status:** Specified as MOB-010: [specs/010-hub-event-stream](../../specs/010-hub-event-stream/spec.md)
(2026-12-13)

**Origin:** HUB-046 (API 0.1.38): the hub streams its state changes as Server-Sent Events
([multiroom-ai pull request 25](https://github.com/tiger-seo/multiroom-ai/pull/25), open on 2026-12-13).

**Depends on:** HUB-046 merged and running on the hub, and `api/openapi.json` refreshed to 0.1.38 or later.

**Effort:** Medium

## Problem

`HubSession` asks for outputs, groups, routes, inputs and master mute every 2.5 s while a screen is
visible. A change made elsewhere shows up to 2.5 s late, and every poll wakes the radio although the
house is usually quiet.

## Proposal

While the app is in the foreground, keep `GET /api/v2/events?clientId=…` open and apply its messages to
the `HubSnapshot`. Screens keep reading `SessionState`; the change stays in the data and session layers.

**Connect, then fetch** (on every connect, because nothing missed is replayed):

1. Open the stream and wait for `hub.info`, always the first message. A new `startedAt` means the hub
   restarted and every route is gone.
2. Fetch the full snapshot as today. Hold the messages that arrive meanwhile and apply them afterwards.
3. Apply each later message by replacing the item it names.

**Messages.** `data` has the shape of the REST v2 GET item, so it maps through the same code as a poll.

| `event` | `data` |
|---|---|
| `output.updated`, `group.updated` | the output or group |
| `input.created`, `input.updated`; `input.removed` | the input; `{inputId}` |
| `route.created`, `route.updated`; `route.removed` | the route; `{routeId, cause}` |
| `master-mute.updated` | `{muted}` |
| `output.route.updated` | `{outputId, route}`: duck state, which the app does not show; ignore it |

- Ignore an unknown event type or `cause`, and a removal of an ID the app does not hold.
- A group volume or mute change arrives as one `output.updated` per member.
- Volume-only changes are sent at most once per 200 ms. The drag rule (the local value wins until the
  interaction ends) still applies.
- A command that changes nothing sends no message. Confirm the app's own actions from the answer, and
  keep `requestRefresh()` as a full fetch where an action waits for a fresh snapshot
  (`awaitFreshSnapshot`, the `refreshSeq` fence).

**Connection**

- The stream needs its own HTTP client settings. `createHubHttpClient` sets 3 s request and socket
  timeouts, which would cut the stream: the hub sends its keep-alive comment only every 5 s. Use no
  request timeout, and treat 10 s of silence (two intervals) as a lost hub.
- Ktor's SSE client plugin is in `ktor-client-core`, so this should need no new dependency.
- `clientId` is new: 1 to 64 letters, digits, `-` or `_`, generated once and stored. With it, a
  reconnect replaces the app's own dead stream instead of waiting behind it.
- Close the stream in the background. When it ends, reconnect with back-off.
- **Keep polling as the fallback:** 404 means an older hub or a switched-off stream. 503
  (`EVENT_STREAM_LIMIT_REACHED`, the hub allows 8 streams, or `HUB_STOPPING`): poll and try again
  after `Retry-After` (30 s).

**Not on the stream:** extension state (keep reading `GET /api/v2/extensions` when Settings or Start
Playback opens, and after a reconnect) and which route is an output's main one
([rooms-with-several-playbacks.md](rooms-with-several-playbacks.md) needs it).

**Also to change:** the constitution says to poll because the hub has no push channel ("Platform &
Technology Constraints"), as does the first "Hub gaps" bullet in AGENTS.md. Amend both, and update
the full app test.

## Open questions

- A silent loss of the hub would show after about 10 s, against about 5.5 s with polling today. Is that
  acceptable, or should the app check the hub sooner (for example one request after 5 s of silence)?
- Should `route.removed` with `cause: FAILED` tell the person that playback failed? The app cannot
  know this today. It could be a separate item.
