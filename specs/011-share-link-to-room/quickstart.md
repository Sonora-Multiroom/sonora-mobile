# Quickstart: validating MOB-011

## 1. Cloud / CI checks (no hub, no emulator)

```bash
./gradlew :androidApp:assembleDebug
./gradlew :composeApp:testAndroidHostTest
./gradlew :composeApp:allTests
./gradlew :composeApp:check          # includes verifyLayering
```

Expected: all green. The new tests cover every row of the tables in [data-model.md](data-model.md):
link extraction, intent reading (a restored or Recents intent is ignored), shortcut ids, offered
targets, the share selection rows and store, the direct-share decision, the "Starting…" card and the
starter's pending start (owners, direct shares in a row), and `ShareTargetSync` publishing only on
change (FR-021). A rename of a room on the hub is covered there too: the hub has no rename request,
so it is not checked on the phone.

## 2. On-device checks (local session, real hub)

Follow AGENTS.md "On-device verification": note every output's volume and set them to 1 before the
first start, stop the test routes before restoring the volumes, and check the foreground app before
every input. A direct share starts playback on the real hub: agree the test room and group with the
user first, and ask before any step that starts on a busy room.

**Sharing from adb.** The SoundCloud and YouTube apps may not be installed. A share can be sent as
those apps send it:

```bash
# To Sonora (the app entry):
adb shell am start -a android.intent.action.SEND -t text/plain \
  --es android.intent.extra.TEXT "'Flickermood by Forss https://soundcloud.com/forss/flickermood'" \
  -n sonora.multiroom.mobile/.android.MainActivity
# A direct share also needs --es android.intent.extra.shortcut.ID "'<id>'" (the inner quotes keep
# the id one argument on the phone's shell); read the ids with
adb shell dumpsys shortcut | grep -A3 sonora.multiroom.mobile
```

Check the real share sheet (rows 6, 7, 12) with the phone's own browser: Share on a SoundCloud page
link. The user taps where the POCO refuses `input tap`.

| # | Do | Expect |
|---|---|---|
| 1 | Share "Flickermood by Forss https://soundcloud.com/forss/flickermood" to Sonora (app closed) | Start Playback with only the link in the field, no source and no target |
| 2 | Pick the idle test room, Play | Plays; Now Playing opens (as MOB-003) |
| 3 | Share `…see https://youtu.be/abc).` to Sonora | Field holds `https://youtu.be/abc` |
| 4 | Share plain words to Sonora | The words in the field, "Enter a web address (https://…)" |
| 5 | Row 1 again, then Close | Back in the app that shared (adb: the launcher or the previous app) |
| 6 | With Sonora open on Settings, share to Sonora | Start Playback on top; Close returns to Settings |
| 7 | Open the share sheet from the browser | Sonora and the turned-on rooms and groups appear, each with the app icon |
| 8 | With no Sonora task (Back out of Sonora, then remove it from Recents), direct share the reference track to the idle test room | Sonora opens on Rooms with a "Starting…" card for that room (dashed, link icon, "Link"); within 5 s it becomes the room's playing card, with no frame showing both or neither (`screencap` loop) |
| 9 | Direct share to the idle test group | Same, the card names the group |
| 10 | Start a stream in the test room, then direct share to it; Close; repeat ten times (SC-003) | Each time Start Playback with link and room selected and the "will stop" line; `/routes` unchanged after all ten |
| 11 | A group playback covers the test room; direct share to the room. Then a room of the test group plays alone; direct share to the group | Both open Start Playback prefilled |
| 12 | Direct share `http://10.255.255.1/stream.mp3` to the idle test room | "Starting…" card for about 10 s, then Start Playback with link, room and the refusal message |
| 13 | In Start Playback choose `http://10.255.255.1/stream.mp3` and the idle room, Play, Close at once | "Starting…" card on Rooms, then the usual notice after ~10 s |
| 14 | During row 13, open Start Playback again | "Starting link in <room>…" with link and room locked; Play disabled |
| 15 | Settings → "Play from other apps": turn off every room except the test room and every group except the test group | The row shows "2 of N rooms and groups offered"; the share sheet offers only those two |
| 16 | Turn the test room off in Settings → Rooms | It leaves the share sheet; on "Play from other apps" its switch stays on, dimmed, with "Off · not offered while off", and the row's count does not change. Turn it on again: back in the sheet |
| 17 | Turn the test group off in Settings → Groups, then on | It leaves the share sheet and comes back, with its name; no other target moves (no republish on order alone) |
| 18 | Start `scripts/hub-proxy.py` in `pass` mode and set it as the hub address. Open Sonora so it publishes the targets (the ids now carry the proxy's hub key; the test room is selected). Close Sonora, type `freeze`, direct share to the test room. Restore the hub address afterwards | Nothing starts; after ~5 s Start Playback opens prefilled with the link and the test room, showing the hub as unreachable (it may first show the last snapshot until the session notices the frozen hub: record what is seen); the share sheet still lists the targets |
| 19 | Share twice quickly to two idle rooms | The second waits for the first start to finish; never two starts at once |
| 20 | Long-press the Sonora icon on the launcher, tap a room | Start Playback with that room selected and an empty link |
| 21 | Restart the app, then turn every switch on "Play from other apps" back on | The selection from row 15 was kept; afterwards everything is offered again |
| 22 | After row 8 (which made the share the task's first intent), stop the test route. Press Back until Sonora closes, then open it from Recents. Repeat after `am kill sonora.multiroom.mobile` with Sonora in the background | Rooms opens; nothing starts again (`/routes` shows no new route) |
| 23 | Row 1 (share to Sonora), then rotate the phone on Start Playback | The link stays in the field; the screen does not reset |
| 24 | Open Start Playback, direct share `http://10.255.255.1/stream.mp3` to the idle test room from the browser | Rooms with the "Starting…" card; after ~10 s Start Playback with that link, the room and the refusal message. The Start Playback opened before is not left with a stale "Starting…" line, and no notice appears |
| 25 | Direct share `http://10.255.255.1/stream.mp3`; press Home as soon as the "Starting…" card appears; return after 15 s | The refusal arrives while Sonora is in the background: on return, Rooms with the usual failure notice, not a Start Playback; no start was repeated |

Record the build, the device and the evidence per row in `verification.md`. Rows 7–12, 15–20 and 22–25 need
Android 10 or later ([research R2](research.md#r2-direct-share-targets-are-sharing-shortcuts-api-29-and-later-only)).
