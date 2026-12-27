# Verification: MOB-012

## Automated checks

2026-12-27, local Windows session, commit `b687629` (no source changes since).

```bash
./gradlew :androidApp:assembleDebug :composeApp:testAndroidHostTest :composeApp:allTests :composeApp:check
```

Exit code 0. 1268 Android host tests, 0 failures, 0 errors, 0 skipped. iOS targets are not built on
this machine.

Test-first: the Foundational and US2 tests were run and seen to fail before the implementation. The
US1 and US3 tests were written before it but not run on their own.

After the code review, the same day: six findings fixed on top of `108c5de`. The same command exited 0 with
1274 Android host tests, 0 failures. Five of the new tests were seen to fail before the fix. The on-device
rows below ran before these fixes. With the fixed build on the Pixel 5, the chip was checked at font scale 1.0
(where it was before, level with "Live stream") and 2.0 (the badge and the chip stacked, no overlap). The trash
button change has not been seen on a phone.

Not from this feature, seen at font scale 2.0: the Now Playing action row clips "Move to room…".

## On-device checks

2026-12-27, Pixel 5 (chosen by the user), local debug build `0.12.0-alpha` of commit `278bd64`, production
hub. Test room: Office Speaker at volume 1. `STATION`: SomaFM Groove Salad (128k MP3). Evidence: screen
dumps, screenshots and `GET` answers of the hub.

| # | Result | Evidence |
|---|---|---|
| 1 | Pass | Ibiza Global Radio and Traxx FM - Ambient under "Kept on the hub", each with switch and trash; neither under "From configuration" |
| 2 | Pass | "Keep station" on the art panel, level with "Live stream" |
| 3 | Pass, two things not observed | "Kept"; route id and `startedAt` unchanged; input `STORED`. "Keeping…" was over before the first frame. Audio gap: nobody listened |
| 4 | Pass | After the stop: under "Kept on the hub", first under "Recent" |
| 5 | Pass | Removed from "Recent", started from "Pick a source": "Kept", no action |
| 6 | Pass | First under "Recent"; in Start Playback there and not in the source list |
| 7 | Pass | The hub made a `RUNTIME` input; Now Playing said "Kept" |
| 8 | Pass | `enabled` false, then true, on the hub |
| 9 | Pass | Question names Office Speaker, offers "Keep playing"; route and input unchanged |
| 10 | Pass | No room name, "Cancel"; after Remove the row left, the input answers 404, "Recent" kept the station |
| 11 | Pass | "No player" under "Added from apps" with "The hub can't play this right now" |
| 12 | Pass | Dimmed, same line, `enabled="false"`; Play stayed disabled after a tap |
| 13 | Pass | The row left the open list after the `DELETE` |
| 14 | Pass | Run later the same day, on the user's yes. `multiroom.radio.enabled: false` and a hub restart: Traxx FM stayed selected on the open screen, both kept stations disabled with "Radio isn't running on the hub", Play off; Settings the same. Config restored and restarted: both `playable`, Traxx FM chosen, started with no search, "Kept" |
| 15 | Pass | No keep action or "Kept" for KissFM, a file, a SoundCloud link, DJ FM, Kraina FM. The file was played by its `file:` address (the only enabled configured file is an air-raid alert) |
| 16 | Pass | "Країна FM 100.0" from the radio screen: `RUNTIME` input, no action, no "Kept" |
| 17 | Pass | `PUT …/persistent` from `curl`: "Kept" appeared on the open screen; source removed afterwards |
| 18 | Not run | For the user (TalkBack) |

After: inputs and outputs equal the saved lists, except a YouTube run-time source that was playing
before the run and ended by itself. Office volume back to 30, Bedroom to 50; Do Not Disturb and screen
timeout restored; the two test stations removed from the phone's "Recent".

Row 14 afterwards: `multiroom.yml` identical to the original (same SHA-256), inputs equal to the list saved
before the row, all extensions `ACTIVE`, volumes 30 / 30 / 50 / 50.

## Issues found

None in this feature.

Observation: a run-time source with a `file:` address is shown on Now Playing as "Link", with the path.

Hub-side observations from row 14:

- After a restart every output came back at volume 75; set back by hand.
- With radio off, `GET /extensions` still lists `radio` as `ACTIVE`, the radio search answers 404, and the
  configured DJ FM and Kraina FM are absent from the inputs. The Start Playback screen that was already open
  kept its "Find a radio station" entry; a reopened one did not show it.
