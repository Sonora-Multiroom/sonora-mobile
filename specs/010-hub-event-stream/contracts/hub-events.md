# Contract: following the hub's event stream

Wire contract: `GET /api/v2/events` in `api/openapi.json` (0.1.38). This file is the app's side.

## `HubRepository.events(clientId: String): Flow<StreamSignal>`

A cold flow; one collection is one stream. Cancelling it closes the connection. It never throws except
`CancellationException`, and always ends with exactly one `Ended`.

**Request**: `?clientId=…`, `Accept: text/event-stream`, `Accept-Encoding: identity`. Connect timeout
3 s; no request or socket timeout.

| Answer | Signals |
|---|---|
| 200 `text/event-stream` | `Opened` on `hub.info`, then `Change`…, then `Ended(Closed)` when the body ends or an IO error breaks it |
| no response or no `hub.info` within 3 s; an IO error before `Opened` | `Ended(Failed)` |
| no line, comments included, for 10 s after `Opened` | `Ended(Silent)` |
| 503, or another 5xx | `Ended(Refused(Retry-After × 1000, else 30 000))` |
| any other status, or 200 with another content type | `Ended(NotOffered)` |

**Parsing**: `event:` and `data:` lines are gathered until a blank line; one leading space is dropped;
several `data:` lines join with a newline. `id:` and comments are not used beyond resetting the silence
timer. A block without `event` is ignored.

## `HubSession`

Runs while a screen holds it (`acquire`/`release`) and an address is saved. Releasing the last holder
cancels everything, the stream included.

| Mode | Does | Leaves to |
|---|---|---|
| **Connecting** | opens a stream | `Opened` → full read → **Following**. `NotOffered` / `Refused` → **Polling**. `Failed` → `Unreachable`, wait, **Connecting** |
| **Following** | applies changes; full read on `requestRefresh()` or `Unreadable` | `Closed` → **Connecting**, state unchanged. `Silent` / `Failed` → `Unreachable`, **Connecting**. A failed read → `Unreachable`, drop the stream, wait, **Connecting** |
| **Polling** | full read every 2.5 s and on `requestRefresh()` | first success after a failure → **Connecting**. After `Refused(t)`, also when `t` has passed → **Connecting** |

"Wait" is 0, 1 s, then 2.5 s, reset after a stream stayed open 10 s; `requestRefresh()` cuts it short.

Rules kept from today: at most one full read at a time; a result for an old address is dropped;
`awaitFreshSnapshot` accepts only a read that started after the call.

## Test doubles

`FakeRepository.events()` answers `Ended(NotOffered)` unless a test scripts it, so tests written for
polling keep their meaning.
