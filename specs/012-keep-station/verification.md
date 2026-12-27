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

## On-device checks

Not run yet ([quickstart.md](quickstart.md) §2, task T045). Nothing was sent to the real hub or to a
phone.
