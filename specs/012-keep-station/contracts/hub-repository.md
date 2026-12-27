# Contract: Hub repository (additions in MOB-012)

Against `api/openapi.json` **0.1.38**. Existing methods keep their signatures.

## New method

```kotlin
/**
 * Keeps a run-time source across hub restarts (HUB-041). Its playback is not touched. Already kept
 * is Ok. The body of the answer is ignored; the hub's state confirms.
 */
suspend fun keepSource(sourceId: String): HubResult<Unit>
```

| Method | Generated call | HTTP | Body |
|---|---|---|---|
| `keepSource` | `InputsApi.persistInput` | `PUT /api/v2/inputs/{inputId}/persistent` | none |

New constant: `RefusalReason.INPUT_STORE_FULL`.

## Answers

| Hub | `HubResult` | Message on that Now Playing | Message elsewhere |
|---|---|---|---|
| 200 | `Ok` | none; "Kept" once the state shows it | none |
| 409 `INPUT_STORE_FULL` | `Rejected` | "The hub has no room for more kept sources. Remove one in Settings." | the same |
| 400, 404, 500, any other status or reason | `Rejected` | "Couldn't keep this station" | "Couldn't keep <station>" |
| no answer, or an unreadable one | `Unreachable`, `Unexpected` | none if a fresh read shows it kept, else as above | as above |

Never retried. The hub's `detail` is never shown.

## Time limits

| Requests | Connect | Answer |
|---|---|---|
| `keepSource`, `setSourceEnabled`, `removeSource` | 3 s | 6 s: the hub gives a store write up to 5 s |
| everything else | unchanged | unchanged |

## Reading a source

`InputResponse.origin` and `.playable` are now read; see [data-model.md](../data-model.md#origin).
`.unplayableReason` is deliberately not.

Still **absent**: `POST /api/v2/inputs` (the app creates no inputs), the display-name request, group
volume, `GET /api/radio/stations/{uuid}`.
