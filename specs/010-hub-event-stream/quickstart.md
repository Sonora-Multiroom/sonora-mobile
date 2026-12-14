# Quickstart: validating MOB-010

## 1. Cloud / CI checks (no hub, no emulator)

```bash
./gradlew :androidApp:assembleDebug
./gradlew :composeApp:testAndroidHostTest
./gradlew :composeApp:allTests
./gradlew :composeApp:check          # includes verifyLayering
```

Expected: all green. New tests cover applying each change, the parser, every row of the two tables in
[contracts/hub-events.md](contracts/hub-events.md), and the three items of
[research R9](research.md#r9-what-relied-on-the-25-s-poll).

## 2. On-device checks (local session, real hub)

Follow AGENTS.md "On-device verification": set every output's volume to 1 before the first start, stop
test routes before restoring volumes, and check the foreground app before every input.

Rows 1, 2 and 14 change the real hub. Agree the test room, group and source with the user first, and
ask before starting on a busy room (the start replaces what it plays). Volume values stay between 1 and
3. Turning a source off stops every playback of it. Note each name before renaming and put it back.

**Proxy**: run `python scripts/hub-proxy.py --hub http://multiroom.lan:8080 --port 8081` on the PC and
set the app's hub address to the PC. It logs every request and takes the commands `404`, `503`,
`freeze`, `drop` and `pass`. Restore the hub address at the end. The PC's firewall must let the phone
reach port 8081; ask the user before changing it.

| # | Do | Expect |
|---|---|---|
| 1 | From the PC: start, pause, resume, stop; change a room's volume and a group member's; mute a room; master mute on and off | Each shows on the open screen within 1 s (time with a `screencap` loop) |
| 2 | From the PC: turn a room, a group and a source off and on; add, rename and remove a runtime source (in the test room) | Settings and Start Playback follow within 1 s |
| 3 | Leave Rooms open and the house quiet for 10 minutes | The proxy log shows one open stream and no other request (a station started within 30 s before causes one read) |
| 4 | Move between Rooms, Now Playing, Start Playback and Settings | No new stream is opened |
| 5 | Press Home; wait 1 minute; change something from the PC; return | Stream closed within 5 s of leaving, no requests while away; current state within 2 s of returning |
| 6 | Proxy `freeze`; later `pass` | Banner and disabled controls within 10 s; live data within 6 s of `pass` |
| 7 | Proxy `drop` | A new stream opens; no banner |
| 8 | Proxy `404`, restart the app | No message; a read about every 2.5 s; changes shown within 3 s; Stop and volume work |
| 9 | Proxy `503` with a stream to open | Polls; asks for the stream again after 30 s; takes it after `pass` |
| 10 | Keep the Extensions tab open | The extensions are read about every 2.5 s, and only while the tab is open |
| 11 | Start a station not in "Recent", keep the house quiet for 40 s | It is in "Recent" |
| 12 | User: Wi-Fi off 30 s, then on (wireless adb drops) | Banner, then live data without any action |
| 13 | User, if willing: restart the hub | Banner, then the restarted hub's state with no leftover playbacks |
| 14 | In the test room start a source, then from the PC mix a second playback into it; mute the room on Now Playing and unmute it | A card for each playback, in the same order before and after each action |

Record build, device and evidence per row in `verification.md`.
