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

## Not checked

- The Maestro Settings flows were not rerun. The new row under the Hub row leaves less height for
  the lists below it, so a flow that does not scroll to its element could now miss it.

## On the phone (quickstart §2)

Not run yet: it starts playback on the real speakers, and no phone was connected.
