# sonora-mobile Constitution

sonora-mobile is the Android (later iOS) remote control for the Multiroom Audio Hub, built with
Kotlin Multiplatform and Compose Multiplatform. It talks only to the hub on the home LAN: its REST
API v2 and, as the one exception named in Principle I, the radio extension's read-only requests.

## Core Principles

### I. API Contract Fidelity (NON-NEGOTIABLE)

- `api/openapi.json` is the single source of truth for every hub interaction. The app MUST use
  only `/api/v2/**`, with the one exception in the next rule; v1 paths (`/api/*` without `v2`) and
  every other extension namespace in the spec (`/api/tts/*`) are out of bounds.
- The one exception (since 1.6.0): the app MAY call the radio extension's read-only requests under
  `/api/radio/**` (RADIO-002, in the spec since API 0.1.34, operations tagged `Radio`). Every other
  rule of this principle applies to them unchanged. Radio is optional: the app MUST offer it only
  while `GET /api/v2/extensions` lists the extension `radio` as `ACTIVE`, and MUST work fully
  without it. Any other extension namespace needs a new amendment.
- The Kotlin client MUST be generated from the spec at build time. Generated code MUST NOT be
  hand-edited or committed.
- Screens and view-state logic MUST NOT use generated types directly; all hub access goes through
  one hand-written repository layer that maps generated types to app domain types.
- No guessed endpoints or fields. When the API lacks something, the feature spec MUST record it as
  a hub gap (and AGENTS.md "Hub gaps" MUST list it), and the app works around it visibly. A gap
  MUST NOT be filled with invented behaviour or data.
- Refreshing `openapi.json` is a local task (cloud sessions cannot reach the hub). When the spec's
  API version changes, every affected call and its tests MUST be reconciled before further work
  touches those calls.
- This repository MUST NOT change the hub; backend changes belong to `multiroom-ai`.

Rationale: the hub is the only authority on audio state. A client that drifts from the contract
fails silently on a device the developer cannot debug from the cloud. The radio exception exists
because the extension is the single place that holds the radio-browser.info catalogue logic; a
hub-side `/api/v2` wrapper would duplicate it.

### II. Truthful UI

- The UI MUST show only what the hub actually knows. No progress bars, playback position, track
  metadata or artwork (the hub provides none). The only sliders are volume.
- Pause/Resume MUST appear only when `RouteResponse.pauseable` is true; "Move to room…" only when
  `transferable` is true. Non-pauseable routes show Stop and no Pause/Resume. A route is a live
  stream when it is not pauseable and its input address is `http(s)`, whatever its origin
  (decided in one function, hub gap: no kind field). On Now Playing a live stream also shows the
  line "Live streams can't be paused"; compact Rooms cards show the status "Live stream" instead.
  Other non-pauseable sources (e.g. line-in) are never labelled as live streams.
- States the hub distinguishes MUST be visually distinct: disabled (`enabled = false`, shown as
  "Off") vs unavailable (`available = false`, hardware not connected) vs idle vs playing vs paused
  vs failed (route `status = FAILED`).
- Every user action's outcome MUST be confirmed by hub state. While the user is interacting with
  a control, its local value wins; after the interaction ends and the request completes, the next
  hub state the app reads or is sent reconciles it. Volume changes are sent throttled, not on every
  drag event.
- Values the hub does not provide but the UI needs (e.g. input kind inferred from `uri`) MUST be
  derived in exactly one documented function, never re-derived ad hoc in screens.

Rationale: a remote control that lies about what is playing is worse than none; users act on what
they see.

### III. Shared-First Multiplatform

- Domain logic, state, networking and UI MUST live in `commonMain`.
- Platform source sets (`androidMain`, `iosMain`) MUST contain only what the platform requires:
  entry points, manifest, network security config, storage and engine drivers.
- Android is the shipping target. The iOS target MUST stay in the build configuration, and nothing
  Android-only (AndroidX, `android.*`, JVM-only APIs) may appear in `commonMain`, so that enabling
  iOS later is a CI job, not a refactor.

Rationale: the cost of keeping code shared is low today and prohibitive once Android-only
assumptions spread.

### IV. Test-First for Logic (NON-NEGOTIABLE)

- Logic that turns hub data into UI state MUST be written test-first in `commonTest`: joining
  outputs, groups, routes and inputs; group membership and "what plays on output X"; input-kind
  inference; enabled/available/status mapping; error mapping; applying the event stream's messages
  to that state; choosing between the stream and polling. Tests are written and seen failing before
  the implementation.
- The repository layer MUST be tested against a fake HTTP engine (Ktor `MockEngine`) with
  responses shaped by `api/openapi.json`, including RFC 7807 error bodies and network failures.
  Its reading of the event stream MUST be tested the same way, including silence and a stream that
  ends.
- Compose UI tests are optional until a feature spec asks for them.
- A change is done only when `./gradlew :androidApp:assembleDebug` succeeds and all tests pass
  (`:composeApp:testAndroidHostTest`, `:composeApp:allTests`).

Rationale: there is no emulator or hub in the cloud; unit tests are the only verification an
implementing session has before the user installs the APK.

### V. Resilient LAN Networking

- The hub may be offline, restarting or unreachable. The app MUST NOT crash or hang on that; it
  MUST show a clear connection state and recover on its own when the hub returns.
- Requests MUST use short timeouts. The one exception is the event stream (`GET /api/v2/events`,
  HUB-046, API 0.1.38), which stays open: it has no request timeout, and 10 s with nothing from the
  hub (two of its 5 s keep-alives) MUST count as a lost hub.
- While the app is in the foreground it MUST follow the event stream. The hub replays nothing, so
  on every connect the app MUST open the stream first and then read the whole state.
- The app MUST poll (~2.5 s) the whole state only while the hub cannot offer the stream (no such
  endpoint, switched off or refused) or its messages do not arrive (the hub answers the request, but
  the first message does not come within 3 s), and MUST try the stream again later. State the stream
  does not carry (extension states) MAY be re-read at that rate while a screen shows it.
- In the background the app MUST keep no connection to the hub and make no requests.
- The client MUST tolerate a newer hub: ignore unknown JSON fields, map unknown enum values to an
  explicit Unknown, and never fail a whole response because of one unrecognised value.
- RFC 7807 problem details MUST be shown to the user in plain words, never as raw messages, codes
  or stack traces.
- Plain HTTP without authentication on the LAN is intentional. The hub address is a user setting
  with no default; cleartext is allowed app-wide because the address is user-entered.

Rationale: a home LAN hub restarts, sleeps and changes address; the app must treat that as normal.
The house is usually quiet, so being told about changes keeps the phone's radio asleep, and reading
everything on each connect keeps a missed change from staying on screen.

### VI. Design Fidelity & Accessibility

- The Claude Design canvas linked in AGENTS.md (offline copies in `design/screens/`) is the visual
  source of truth. Colours and typography MUST come from theme tokens; spacing and radii MUST use
  tokens where one exists.
- A UI change that departs from the design MUST either update the design first or be called out
  explicitly in the feature spec.
- Agreed details (volume pill that never resembles a progress bar, "Move to room…" label, "will
  stop" notice when starting on a busy target) MUST be kept.
- Touch targets MUST be ≥ 44 dp, text contrast ≥ 4.5:1 against its background, and every
  icon-only control MUST have a content description.
- The contrast rule applies to active content. Text of disabled or inactive controls and of
  unselectable list rows, dimmed as the design draws them (e.g. opacity 0.5), is exempt, as
  inactive UI components are in WCAG 2.x SC 1.4.3. Such controls MUST still carry their content
  description and be announced as disabled.

Rationale: the design was agreed deliberately; drift and inaccessible controls are both defects.

### VII. Minimal, Justified Dependencies

- Prefer Kotlin, JetBrains and AndroidX libraries (AndroidX only in platform source sets unless
  multiplatform). Every new dependency MUST be justified in the feature plan.
- All versions MUST live in `gradle/libs.versions.toml`, using current stable releases looked up
  at the time, not recalled from memory.

Rationale: each dependency is a multiplatform compatibility risk and a future iOS blocker.

## Platform & Technology Constraints

- Stack: Kotlin Multiplatform + Compose Multiplatform, Ktor client, kotlinx.serialization, client
  generated by OpenAPI Generator (`kotlin`, `library=multiplatform`) or an equivalent build-time
  generator.
- Package / applicationId: `sonora.multiroom.mobile`, changed only at the user's request.
- Project layout follows the JetBrains KMP wizard layout described in AGENTS.md.
- Fonts (Sora, DM Sans) are bundled under `composeResources/font`; their OFL licences live in
  `docs/licenses/`.
- Architectural decisions recorded in AGENTS.md ("Decisions") MUST NOT be revisited without asking
  the user.

## Development Workflow & Quality Gates

- Specs are written locally, where the hub and `multiroom-ai` are reachable, with Spec Kit
  (specify → clarify → plan → tasks) on a feature branch `NNN-short-name` with sequential
  numbering, then pushed.
- Cloud sessions implement with `/speckit-implement` on that same branch and keep commits there.
  When a task needs a decision the spec does not cover, the session MUST stop and ask rather than
  invent behaviour.
- Every plan MUST pass the Constitution Check against these principles; any deviation is recorded
  in the plan's complexity tracking with its justification.
- Small changes MAY instead take the tinyspec path (`/speckit-tinyspec-classify` →
  `/speckit-tinyspec-tinyspec` → `/speckit-tinyspec-implement`): one file,
  `specs/tiny/<name>.md`, committed. It is allowed only when the change adds no screen, no hub call
  and no new dependency, touches about five files or fewer, and fits one user story. Anything
  else, or anything `/speckit-tinyspec-classify` rates Medium or Large, MUST use the full workflow
  above; when unsure, use the full workflow.
- A tinyspec MUST still carry: a short Constitution Check against every principle, as plans have;
  test-first tasks for any logic that turns hub data into UI state (Principle IV), seen failing
  before the implementation; and the Principle IV build-and-tests gate as its last task. If the
  change alters user-visible behaviour, the full app test rule below applies to it as to a
  feature (a task updating `docs/testing/full-app-test.md`), and an on-device check is run and its
  result recorded in the tinyspec itself, in place of a `quickstart.md` and `verification.md`.
- A tinyspec has no feature number. It is built on a branch `tiny/<short-name>`, and its first
  commit raises the patch version of the current feature (`sonora.versionName` `0.N.P-alpha` →
  `0.N.(P+1)-alpha`) and keeps `sonora.versionCode` at N, so its APK installs over the feature's
  and the next feature's `versionCode` still rises. `CHANGELOG.md` lists it under its own
  version. One pull request per tinyspec, squash-merged as for features.
- Rationale for the tinyspec path: the full workflow costs more than a copy fix or a one-file bug
  fix is worth, but the guarantees that matter (test-first logic, the build gate, a current full
  app test, on-device evidence) must not depend on which path a change took.
- GitHub Actions CI (`.github/workflows/android-apk.yml`) builds the debug APK and runs the
  Android host tests on every pull request and every push to `main`, except documentation-only
  changes: when every changed file matches its `paths-ignore` list (`**.md`, `specs/**`,
  `docs/**`, `design/**`), the workflow is skipped. It can always be run by hand
  (`workflow_dispatch`). Uploading the APK to Appetize.io is a manual option only. Dependabot
  proposes dependency updates as pull requests that go through the same CI.
- The merge gate is a green CI run on the pull request plus all the Principle IV checks green in
  a local or cloud session (CI does not run `:composeApp:allTests` or `:composeApp:check`). A
  documentation-only pull request has no CI run; its gate is review alone. Changes reach `main`
  only through pull requests.
- If branch protection ever makes the CI check required, the documentation-only skip MUST move
  inside the job (a path-filter step that skips the Gradle steps), so the check always reports
  and documentation-only pull requests are not blocked.
- A feature is finished only when the full app test, `docs/testing/full-app-test.md`, covers what
  it delivered. In the feature's branch, before its pull request, the script MUST be updated: rows
  added for every user-visible behaviour in the feature's `quickstart.md` §2, rows whose behaviour
  the feature changes or removes updated or deleted, the fixture extended where a row needs it,
  and the header (features covered, app version, hub API, date) bumped. Every plan's Constitution
  Check MUST list this rule, and every `tasks.md` MUST end its final phase with the task "Update
  docs/testing/full-app-test.md for this feature".
- A feature pull request that leaves the full app test unchanged is a blocking review finding,
  unless the pull request states why the feature has no on-device behaviour. The same applies when
  a hub API upgrade changes behaviour: the affected rows MUST be updated in the change that
  records the new API version.
- Rationale for the full app test rule: each feature's quickstart describes the app as it was when
  that feature shipped; the full app test is the only check of the app as it is now, and it goes
  stale unless every feature keeps it current.
- iOS builds will run on a separate GitHub Actions macOS runner once the iOS target is enabled.
- Commits use Conventional Commit messages that explain why, not just what.

## Governance

- This constitution overrides other project practice. Where AGENTS.md, a spec or a plan conflicts
  with it, the constitution wins until amended.
- Amendments go through `/speckit-constitution`, carry a version bump and MUST be accompanied by a
  sync of AGENTS.md in the same change.
- Versioning follows semver: MAJOR for removed or redefined principles, MINOR for added principles
  or materially expanded guidance, PATCH for wording and clarifications.
- Reviews of specs, plans and implementations MUST check compliance with every principle;
  unjustified complexity or deviation is a blocking finding.

**Version**: 1.7.1 | **Ratified**: 2026-10-01 | **Last Amended**: 2026-12-13
