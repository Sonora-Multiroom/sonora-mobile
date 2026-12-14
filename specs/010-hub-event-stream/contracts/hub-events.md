# Contract: following the hub's event stream

Wire contract: `GET /api/v2/events` in `api/openapi.json` (0.1.38). This file is the app's side.

## `HubRepository.events(clientId: String): Flow<StreamSignal>`

A cold flow; one collection is one stream. Cancelling it closes the connection. It never throws except
`CancellationException`, and always ends with exactly one `Ended`.

**Request**: `?clientId=…`, `Accept: text/event-stream`, `Accept-Encoding: identity`. Connect timeout
3 s; no request timeout. A socket timeout of 15 s, past the silence limit, only frees the socket of a
silent hub: with OkHttp, cancelling the request does not interrupt a read that is blocked.

| Answer | Signals |
|---|---|
| 200 `text/event-stream` | `Opened` on `hub.info`, then `Change`…, then `Ended(Closed)` when the body ends or an IO error breaks it |
| no response within 3 s; the body ends or an IO error breaks it before `hub.info` | `Ended(Failed)` |
| 200 `text/event-stream`, but no `hub.info` within 3 s of the request | `Ended(NotOffered)`: the hub answers, its reports do not arrive |
| no line, comments included, for 10 s after `Opened` | `Ended(Silent)` |
| 503, or another 5xx | `Ended(Refused(Retry-After × 1000, else 30 000))` |
| any other status, or 200 with another content type | `Ended(NotOffered)` |

**Parsing**: `event:` and `data:` lines are gathered until a blank line; one leading space is dropped;
several `data:` lines join with a newline. `id:` and comments are not used beyond resetting the silence
timer. A block without `event` is ignored.

## `HubSession`

Runs while a screen holds it (`acquire`/`release`) and an address is saved. The last release cancels
everything, the stream included, after 1 s: the screen being left can let go before the next one takes
hold (seen on a phone going from Settings to Rooms), and that must not open a new stream.

| Mode | Does | Leaves to |
|---|---|---|
| **Connecting** | opens a stream | `Opened` → full read → **Following**. `NotOffered` / `Refused` → **Polling**. `Failed` → `Unreachable`, **Connecting** |
| **Following** | applies changes; full read on `requestRefresh()` or `Unreadable` | `Closed` → **Connecting**, state unchanged. `Silent` / `Failed` → `Unreachable`, **Connecting**. A failed read → `Unreachable`, drop the stream, **Connecting** |
| **Polling** | full read every 2.5 s and on `requestRefresh()` | first success after a failure → **Connecting**. After `Refused(t)`, also when `t` has passed → **Connecting** |

Every return to **Connecting**, whatever ended the last stream (`Closed`, `Silent`, `Failed`, a failed
read), first waits: 0, then 1 s, then 2.5 s and no longer. The sequence restarts after a stream stayed
open 10 s, and `requestRefresh()` cuts a wait short. So a hub that closes every stream at once is asked
at most every 2.5 s. `acquire()` after the last release, and a new address, start the sequence again, so
they connect at once.

Rules kept from today: at most one full read at a time; a result for an old address is dropped;
`awaitFreshSnapshot` accepts only a read that started after the call.

## Test doubles

`FakeRepository.events()` answers `Ended(NotOffered)` unless a test scripts it, so tests written for
polling keep their meaning.
