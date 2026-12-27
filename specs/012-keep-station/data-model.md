# Data model: MOB-012 Keep a station

Types and pure functions in `domain/`, written test-first. Nothing new is stored on the phone.

## Source (changed)

| Field | Type | From the hub | Rule |
|---|---|---|---|
| `origin` | `Configured`, `Kept` (new), `Runtime`, `Unknown` | `origin`, `playable`, `source` | [Origin](#origin) |
| `canBeKept` | Boolean, default false | `origin` | true only for an explicit `RUNTIME` |
| `playable` | Boolean, default true | `playable` | absent means true |

`unplayableReason` is not mapped. `inferSourceKind` is unchanged: only `Runtime` gives "Link", so a kept
`http` source is a "Stream" and a kept station "Radio".

### Origin

| `origin` | `playable` | `source` | Result | `canBeKept` |
|---|---|---|---|---|
| `CONFIGURATION` | any | any | Configured | no |
| `STORED` | any | `STATIC` | Kept | no |
| `RUNTIME` | any | any | Runtime | yes |
| null | present | any | Unknown | no |
| null | null | `STATIC` | Configured | no |
| null | null | `EPHEMERAL` | Runtime | no |
| null | null | null | Unknown | no |

The same mapping serves the full read and the event stream (`input.created`, `input.updated`).

## Station identity

- `stationId(uri: String?): String?`: null unless a station address; else the part after the scheme up
  to `#`, trimmed, lower case; null when that is empty.
- `sameStation(a, b)`: both ids are non-null and equal.
- `stationOf(source: Source): Station?`: null unless a station. `uuid` = the id, `uri` =
  `radiobrowser://<id>`, `name` = the source's name, the rest null.

| a | b | Same |
|---|---|---|
| `radiobrowser://ABC#djfm` | `radiobrowser://abc` | yes |
| `radiobrowser://abc#x` | `radiobrowser://abc#y` | yes |
| `radiobrowser://abc` | `radiobrowser://abd` | no |
| `radiobrowser://#x` | `radiobrowser://#x` | no |
| `http://x` | `http://x` | no |

## KeepState

`keepState(snapshot: HubSnapshot, source: Source?): KeepState`; the first matching row wins.

| # | Condition | Result |
|---|---|---|
| 1 | no source, or not a station | `None` |
| 2 | any Kept source, on or off, carries the same station (it may be `source` itself) | `Kept` |
| 3 | any Configured or Unknown source, on or off, carries the same station | `None` |
| 4 | `source.canBeKept` | `Offer` |
| 5 | otherwise | `None` |

The playback's own state (starting, playing, failed) plays no part.

`NowPlayingContent.Playback` gains `sourceId` (the route's input id) and `keep: KeepState`.

## CannotPlay

`cannotPlay(source: Source): CannotPlay?`: null when `playable`; `RadioNotRunning` for a station;
`Other` for anything else. Carried by `SourceOption` (Start Playback), `HubSourceRow` and
`RuntimeSourceRow` (Settings).

## Recent (changed)

`addRecent(list, station)`: when `station` has no country, codec or bitrate and the list holds the same
`uuid`, the existing entry moves to the top unchanged. Otherwise as today. The limit of 10 stays.

## Settings (changed)

- `HubSourceRow` (was `ConfiguredSourceRow`): + `cannotPlay`.
- `SettingsContent.keptSources: List<HubSourceRow>`: origin Kept, A→Z. `configuredSources`: Configured
  and Unknown. `runtimeSources`: Runtime.
- `Confirmation.Remove(source, where, kept)`: for a kept source always built, `where` possibly empty; for
  a run-time one null when nothing plays, as today.

## StationKeeper (`ui/session/`)

State per source id:

```text
idle ──keep()──▶ sent ──2xx──▶ awaiting a read that started after the answer ──▶ idle
                  │                                   (at most 5 s)
                  ├──HTTP error──▶ failure ──▶ idle
                  └──no usable answer──▶ fresh read ──kept there──▶ idle
                                                    └─not kept, or no read──▶ failure ──▶ idle
```

- `keeping: StateFlow<Set<String>>`: every id that is not idle. A second `keep` for such an id is
  ignored.
- `KeepFailure`: `NoRoom` (reason `INPUT_STORE_FULL`) or `CouldNotKeep(name)`.
- "Kept there" means a Kept source carries the same station in that read.
- A failure for an attached owner is held until consumed; after `detach(owner)` it is posted to
  `AppMessages`, also one not consumed yet.
- A change of the hub address empties the state; late answers are dropped.
- After any HTTP error it asks the session for a refresh (the source may be gone).
