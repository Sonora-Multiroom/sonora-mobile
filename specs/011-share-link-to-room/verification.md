# Verification: Share a Link to a Room from Any App

## Automated, 2026-12-18 (Windows, local session)

```bash
./gradlew :androidApp:assembleDebug :composeApp:testAndroidHostTest :composeApp:allTests :composeApp:check
```

Exit code 0. 1190 Android host tests, 0 failures, 0 errors. iOS targets are not built here, so
nothing in this feature has been compiled for iOS.

## Notes on how the tests were written

- The foundational phase (the pending start and its owner) was not run red before its
  implementation: its tests use types that did not exist yet. Every later phase was run red first.
- The busy-target tests for a direct share passed at their first run, because the busy rule was
  already part of the decision from its first commit.

## Differences from the task list

- "Play from other apps" has the round Back button of the design canvas
  (`design/screens/ShareTargets.dc.html`), not a text link labelled "Settings".
- A shared link that already plays on the chosen target reads "will stop", not "already playing":
  Start Playback never recognised a link as already playing, and the spec allows either line.

## Maestro Settings flows, 2026-12-19

`scripts/full-test/run.sh --device <Pixel 5> --tags settings --skip-build`, build C. The new row
under the Hub row leaves less height for the lists below it, so the flows were rerun.

| Run | Result | Failures |
|---|---|---|
| 02:13 | 10 of 16 | ST01–ST03: the quick settings shade was open on the phone. ST16: the laptop's Wi-Fi adapter restarted, so the restore failed too; the hub was restored by hand from the run's snapshot. ST13, ST14: see below |
| 02:58, all 16 | 14 of 16 | ST01, ST13: see below |
| 03:09, ST01, ST13, ST14 | 3 of 3 | — |

Every one of the 16 flows has passed. Three flows changed; the app did not.

- **ST13**: the list stopped with the last row only just in view, its button under the bottom bar,
  so the tap went to the bar. Likely from the shorter list. It now scrolls to the footer below the
  list, and so does ST14.
- **ST14**: it looked for "Playback …", but the hub names the link "Flickermood — Forss".
- **ST01**: it expected "Build …" in the footer, but a local APK reads "Local build".

## Not checked

- Rows 1–18 were not rerun after the two fixes below. Rows 19, 24 and 25 exercise the changed code.
- A successful direct share from the YouTube app. From the SoundCloud app it was checked on the
  POCO.

## On the phone (quickstart §2), 2026-12-19

**Device**: Pixel 5, Android 14, Nova Launcher, chosen by the user instead of the POCO. The POCO
refuses `input tap` (INJECT_EVENTS).

**Hub**: the real hub, API 0.1.38. Test room Office Speaker, test group Living Room (Office Speaker
and Kitchen Speakers), agreed with the user; every output at volume 1.

**Builds**: local debug APKs, 0.11.0-alpha (versionCode 11).

| Build | Commit | Rows |
|---|---|---|
| A | `5323e67` | 1–18, first run of 19 |
| B | `50c717b` (first fix) | 19 again, 20–24, first runs of 25 |
| C | `98cc1cd` (second fix) | 19 again, 25 |

Shares were sent with `adb shell am start` (quickstart §2) unless a row says "real share sheet".

| # | Result | Evidence |
|---|---|---|
| 1 | Pass | App force-stopped, then shared: Start Playback with only `https://soundcloud.com/forss/flickermood` in the field, no source and no target selected |
| 2 | Pass | Office Speaker, Play: Now Playing "Flickermood — Forss", "Playing on Office Speaker", route active |
| 3 | Pass | `…see https://youtu.be/abc).` gave `https://youtu.be/abc` |
| 4 | Pass | The words in the field, "Enter a web address (https://…)" |
| 5 | Pass | Close returned to the launcher; after a real share from Chrome to the Sonora app entry, Close returned to Chrome |
| 6 | Pass | Shared while on Settings: Start Playback on top, Close returned to Settings |
| 7 | **Partly** | Real share sheet from Chrome. Sonora appears. Direct-share targets carry the app icon, but Android showed **at most 2 of the 5** published rooms and groups, and none on the very first opening, before any use. See "Share sheet" below |
| 8 | Pass | No task: Rooms with the dashed "Office Speaker · Link · Starting…" card, then the playing card within about 3 s. Screen recording: one frame swaps them, no frame shows both or neither |
| 9 | Pass | Same for "Living Room · Group" |
| 10 | Pass, 10/10 | Five with the app warm, five after removing its task: Start Playback with link and room selected and "KissFM will stop in Office Speaker"; route and inputs unchanged |
| 11 | Pass | "KissFM will stop in Living Room" for a room covered by the group; "KissFM will stop in Kitchen Speakers" for the group with one busy room; routes unchanged |
| 12 | Pass | "Starting…" card for about 10 s, then Start Playback with link, room and "The hub couldn't play this link" |
| 13 | Pass | Play, then Close: "Starting…" card on Rooms, the notice after about 10 s |
| 14 | Pass | "Starting link in Office Speaker…", button "Starting…", field and every target disabled, Office Speaker checked (also when opened from another room's "+") |
| 15 | Pass | "2 of 6 rooms and groups offered" (4 rooms, Living Room, the system group Broadcast); `dumpsys shortcut` listed 2 targets and the sheet offered only those |
| 16 | Pass | Office Speaker off: gone from the sheet and from `dumpsys shortcut`; its switch stayed on, dimmed, "Off · not offered while off"; the count did not change. On again: back |
| 17 | Pass | Living Room off: gone; on: back with its name. Office Speaker kept its place |
| 18 | Pass | `hub-proxy.py` on the LAN, frozen. No `POST` reached it. "Connecting…" about 5 s, then "Can't reach the hub", then Start Playback with link and room; no last snapshot was shown. The sheet still listed the targets. After `pass`: "Play link in Office Speaker", nothing had started. No firewall change was needed |
| 19 | Pass (after a fix) | Two refused links to Office Speaker and Kitchen Speakers: the hub got the second `POST` only after answering the first with 422 (00:57:03.859, then 00:57:04.323). The first notice was lost on build A, see bug 1 |
| 20 | Pass | Long press on the launcher: Office Speaker, Living Room, App info. Office Speaker opened Start Playback with it selected, an empty link, Play disabled |
| 21 | Pass | After force-stop still "2 of 6"; all switches on again: "6 of 6", 5 targets published (the Bathroom Speaker, chosen but off, is not offered) |
| 22 | Pass | Reopened from Recents after Back (the start carried the history flag), and after `am kill` (new process): Rooms, `/routes` empty both times |
| 23 | Pass | The link stayed in the field after rotating to landscape and back |
| 24 | Pass | Rooms with the "Starting…" card, then Start Playback with link, room and message. After Close: Rooms, no notice, no stale screen |
| 25 | Pass (after a fix) | Home once the card showed, back 27 s after the share: Rooms with the notice for its full time, no Start Playback; the hub's events showed one `input.created`, so no repeated start. Failed on build B, see bug 2 |

### Share sheet

- The Pixel 5 shows **2** rooms and groups in the direct-share row. Expanding the sheet showed no
  more of them and no "More" for targets.
- So the line FR-017a requires on "Play from other apps", "The share sheet shows the ones you use
  most and puts the rest under More.", is not true on this phone. Not changed: it needs a decision
  on the copy and the design canvas.
- After turning a target off or removing it from the selection (rows 15–17), no cached shortcut
  stayed in the sheet.

### Row 7 on the tablet

Lenovo TB331FC, Android 13, Lenovo's own share sheet (`com.zui.resolver`), build C, checked by the
user from Chrome ("More", then "All").

- Of the 5 published rooms and groups the list showed **only Living Room**, next to the *Sonora*
  app entry, at the bottom of the app list.
- **Tapping Living Room opened Start Playback with the link and no room selected**, both times. The
  share sheet's log records the plain *Sonora* entry as the selected one, so the app got an ordinary
  share without a target.
- The same share sent with `adb` and the Living Room shortcut id gave "Play link in Living Room"
  and "The hub couldn't play this link", as expected. So the app handles the target, and this share
  sheet appears to drop it. On the Pixel 5 a real tap on a target did pass it (row 7 above).

### Row 7 and a direct share on the POCO

POCO (25078PC3EG), HyperOS, build C, checked by the user.

- The share sheet shows **at most 3** rooms and groups, in the order the app publishes them:
  recently used first, then by name. 4 were published; Kitchen Speakers was not among them, likely
  switched off on that phone's "Play from other apps" (not confirmed).
- **A real direct share works**: tapping Living Room opened Sonora and playback started. The phone's
  log shows the share coming from the SoundCloud app (04:06:28).
- The app republishes only when the offered rooms and groups change, not their order, so on a share
  sheet that follows the app's order a used room would move up only after Sonora restarts. Not
  checked.

### `route.created` and the `/play` answer

The proxy log shows `route.created` **before** the answer to `POST /api/v2/play` in both successful
starts: by 10 ms (00:54:38.749, answer .759) and by 30 ms (00:54:48.300, answer .330).

### Bugs found and fixed

1. **The message of a refused direct share was lost when another share was waiting** (row 19). Start
   Playback opened for the first share and the second share covered it within about 0.4 s. Now the
   message is a notice on Rooms when a share waits. Test first:
   `aFailureWithAnotherShareWaitingBecomesTheNoticeOnly`; fix `50c717b`.
2. **A Rooms notice expired while the app was in the background** (row 25): back after 13 s showed
   only its end, back after 26 s showed nothing. Now the notice waits until the screen is visible.
   Test first: `ShowWhenVisibleTest` (3 tests); fix `98cc1cd`.

After the fixes, the full command above passed again (exit code 0, 1194 Android host tests,
0 failures).

### Observations (not changed)

- Chrome shares `https://m.soundcloud.com/…`. The hub refuses that host (422, "Unsupported audio
  format"), and the app correctly showed "The hub couldn't play this link". A hub limitation; noted
  in the hub's backlog (`soundcloud-mobile-host-link`).
- Start Playback reopened while a start is pending gets no message when that start is refused: its
  field empties, and the notice appears on Rooms after Close.
- Snackbars on Start Playback, Now Playing and Settings may expire in the background the same way
  as in bug 2. Not checked.

### State after the run

No routes; volumes back to Office 30, Kitchen 30, Bedroom 50, Bathroom 50; the Bathroom Speaker off
as before; master mute off. On the phone: the hub address, share selection ("6 of 6"), screen
timeout, Do Not Disturb and rotation are as before. The app stays at build C.

## Row 16 on the Pixel 5, 2026-12-26 (build dc5fe73)

Pixel 5, Android 14, the local debug APK of `dc5fe73` (0.11.0-alpha, versionCode 11) installed over
the earlier build C. The row was rerun because `dc5fe73` drew a turned-off selected switch undimmed
(FR-018), so build C's dimmed switch no longer applies. Test room: **Bedroom Speakers**, not Office
Speaker, which was playing a radio station for the user at the time (a route created 11:38 UTC, not
started by this run) and would have been stopped by turning it off. Bedroom Speakers was idle and
in no group playback. Do Not Disturb and the screen timeout were restored at the end.

| # | Result | Evidence |
|---|---|---|
| 16 | Pass | Bedroom off in Settings → Rooms: it left the share sheet (`dumpsys shortcut` lost `room:bedroom`). On "Play from other apps" its switch stayed on, undimmed (screenshot), with "Off · not offered while off"; the row still read "6 of 6 rooms and groups offered". Bedroom on again: the hub reports it enabled and the shortcut is back |

### Row 7 accepted, 2026-12-26

Row 7 is accepted as a platform limit: Android decides how many direct-share targets it shows
(2 on the Pixel 5, up to 3 on the POCO, 1 on the Lenovo tablet's own share sheet). The app publishes
the targets and cannot make a share sheet show more. The "Play from other apps" copy promised a
"More" list that no test phone showed, so it now says that Android decides how many the share sheet
shows and that the ones used most come first (`ShareTargetsText.RANKING`, the design canvas, and
FR-017a and its scenario in the spec). The Lenovo share sheet's dropped target stays a known limit.
