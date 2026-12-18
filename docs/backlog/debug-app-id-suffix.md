# Install the debug and release builds side by side

- **Status:** Proposed, not started. Written 2026-11-16.
- **Origin:** The release workflow (`.github/workflows/android-release.yml`, PR #23) produces an APK
  signed with the release key. The debug build uses the committed debug key and the same
  application ID, so a phone can hold only one of them.
- **Depends on:** Nothing. No hub change.
- **Effort:** Small. Two lines in `androidApp/build.gradle.kts`, a debug-only app label, and the
  package name in the `adb` commands of the docs.

## Problem

Both build types use `sonora.multiroom.mobile`. Android refuses to install a release APK over a
debug one (different signing keys, `INSTALL_FAILED_UPDATE_INCOMPATIBLE`) and the other way round, so
trying a release build means uninstalling the debug app and losing its saved hub address. A tester
cannot keep a stable release on the phone while a debug build of a feature branch runs next to it.

## Proposal

- `debug { applicationIdSuffix = ".debug"; versionNameSuffix = "-debug" }`, giving
  `sonora.multiroom.mobile.debug` as a separate app with its own storage.
- A different launcher label for debug ("Sonora Debug") through a debug-only string resource, so the
  two apps can be told apart on the home screen.
- Update the places that name the package for debug installs: the on-device sections of
  [AGENTS.md](../../AGENTS.md) (`dumpsys package`, `topResumedActivity`, `adb install`) and
  [docs/testing/full-app-test.md](../testing/full-app-test.md).
- The release application ID does not change.

## Open questions

- AGENTS.md says the package changes only if the user asks. This leaves the release ID alone and
  only adds a debug suffix; confirm that is acceptable.
- Existing debug installs need one uninstall, because the ID changes, and a first-run hub address
  entry in the new debug app.
- Whether the debug app should show its suffix in the Settings footer, which already shows the
  version name and the CI build number.
- Whether the `.worktrees/` and scripts that install the APK (`scripts/`) name the package.
