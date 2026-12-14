# Verification: MOB-010, follow the hub's changes as they happen

## Automated checks

| Date | Command | Result |
|---|---|---|
| 2026-12-14 | `./gradlew :androidApp:assembleDebug :composeApp:testAndroidHostTest :composeApp:allTests :composeApp:check` | exit 0, 1013 host tests, 0 failures (before the fix below) |
| 2026-12-14 | `./gradlew :androidApp:assembleDebug :composeApp:testAndroidHostTest` at `25cb432` | exit 0, 1015 host tests, 0 failures |
| 2026-12-14 | `./gradlew :androidApp:assembleDebug :composeApp:testAndroidHostTest :composeApp:allTests :composeApp:check` at `daefc91` | exit 0, 1015 host tests, 0 failures |

`scripts/hub-proxy.py` was checked against a stand-in hub on the PC: forwarding, the stream passed line
by line, `drop`, `404`, `503`, `freeze` and `pass`.

The live hub's `/api-docs` (0.1.38) equals `api/openapi.json`. Hub pull request 25 was still open; its
stream (message names, `hub.info` first, 5 s keep-alives, 503 with `Retry-After: 30`, the client id
pattern) matches [contracts/hub-events.md](contracts/hub-events.md).

## On-device run, 2026-12-14 (quickstart §2)

- **Build**: `0.10.0-alpha`, local debug build of `25cb432`.
- **Device**: Pixel 5, driven over wireless adb. **Hub**: API 0.1.38.
- **Test rooms**: Office Speaker and the Living Room group. **Sources**: KissFM, KissFM 2.0 Deep,
  `oceanwavescrushing` (turned on for pause and resume, then off).
- **Proxy**: the app's hub address was the proxy on the PC for the whole run. No firewall change was
  needed.
- **Timing**: the phone sent the change and captured its own screen until it differed. The figures are
  from sending to the start of the first differing capture.

| # | Status | Evidence |
|---|---|---|
| 1 | passed | Volume, mute, master mute, pause, resume and stop: 0.2–0.8 s. Starts: 1.2–1.9 s, at most 0.5 s after the hub answered. Group member's volume and changes on Now Playing: 0.2–0.5 s. Volume and mute are evidenced by the screen changing; the values were not read from it |
| 2 | passed | Settings: a room, a group and a source off and on, a runtime source added, renamed and removed: 0.2–0.6 s. Start Playback: a room and a group off and on: 0.2–0.5 s (sources were not repeated there) |
| 3 | passed | 605 s on Rooms: no request at all, one open connection |
| 4 | passed after a fix | See "Issues found" 1. With the fix: Rooms, Settings, Sources, Now Playing and Start Playback open and close with no new stream |
| 5 | passed | The phone closed the stream 1.0–1.8 s after Home (`netstat` on the PC); no request in 62 s away; a volume changed meanwhile showed 2 s after returning. The proxy logs a close late, when it next writes |
| 6 | passed | Banner and disabled controls 9.2 s after `freeze`; live 2.2 s after `pass` |
| 7 | passed | `drop`: a new stream 0.2 s later, one full read, no banner |
| 8 | passed | `404` and a restart: the stream asked for once, a read every 2.6 s, no message; a change showed in 2.0 s; volume and Stop worked |
| 9 | passed | `503`: polled, asked for the stream every 32 s, took it at the first ask after `pass` and stopped polling |
| 10 | passed | Extensions read every 2.6 s while the tab was open, not after leaving it |
| 11 | passed | MANGORADIO started from the app; one full read 31 s later, and it was listed under Recent. Removed from Recent afterwards |
| 12 | passed | Run by the user: "Can't reach the hub" appeared at once when Wi-Fi went off; live data came back by itself within a few seconds of turning it on |
| 13 | passed | Run by the user with KissFM playing in Office: the banner appeared 1–2 s after the restart began and went after a little over 60 s, leaving Rooms with nothing playing. Hub side: a new `startedAt`, no routes; outputs, groups, inputs and master mute as before |
| 14 | passed, expectation corrected | A card for each playback, in the same order before and after mute and unmute on Now Playing (`muted` followed on the hub); each Stop ended its own playback. See "Issues found" 2 |

**Restored afterwards**: outputs, groups and inputs equal to the snapshot taken before; no routes;
the app's hub address back to the hub; the phone's screen timeout and Do Not Disturb mode. The build
under test is left installed.

## Issues found

1. **Fixed (`25cb432`)**: going from Settings back to Rooms closed the stream, opened a new one and
   read everything again, because Settings released the session before Rooms took it. The last release
   now closes after 1 s.
2. **Wording, fixed (`da3a32a`)**: the spec assumed one card per room. Rooms has always shown a card for
   each playback, ordered by name and then id, so the playback that started first is not necessarily the
   upper one. Tracked in
   [rooms-with-several-playbacks](../../docs/backlog/rooms-with-several-playbacks.md).

**Observations**

- Idle keep-alive connections left by the reads (not the stream) stay open for a while after Home. No
  request is made on them.
- Hub: the radio catalogue answered 503 once; the app showed "The station catalogue isn't answering"
  with Retry, and the same search answered a moment later.
- Tooling: a tap meant for a mute button landed on a volume bar and set Office to 7 for a few seconds.
  Rooms cards have no mute button.

## Reviews

| Mode | Date | Commit | Verdict | Notes |
|---|---|---|---|---|
| code | 2026-12-14 | 8982eea | PASS | Missing full run after the last code change and two wordings fixed in `daefc91`. Left as they are: a `hub.info` later than 3 s means polling until the next visit (allowed by the spec); the radio offer's extra read has no test that tells it apart from the read on connect |
