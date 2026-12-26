# Tasks: Share a Link to a Room from Any App (MOB-011)

**Input**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/android-share.md](contracts/android-share.md),
[quickstart.md](quickstart.md), constitution 1.7.1

**Tests**: required. Constitution IV and FR-021: write each test task first and see it fail before
its implementation task.

**Paths**: `MAIN` = `composeApp/src/commonMain/kotlin/sonora/multiroom/mobile`,
`TEST` = `composeApp/src/commonTest/kotlin/sonora/multiroom/mobile`,
`DROID` = `androidApp/src/main/kotlin/sonora/multiroom/mobile/android`.

**(local)** marks a task that needs the development PC, the hub or the phone. A cloud session cannot
do it.

**Story order**: the phases follow what each story needs, not only its priority.
- US4 (the "Starting…" card) comes before US2: a direct share is confirmed by that card.
- US6 (publishing the targets) comes before US2: without published targets there is nothing to
  share to.
- US2 and US3 ship together, and the busy guard (US3's rule) is written into the decision in the
  same tasks as the idle rule (T034, T035). So no commit, and no CI build of one, can start a direct
  share on a room that plays.

## Phase 1: Setup

- [X] T001 In `gradle.properties` set `sonora.versionName=0.11.0-alpha` and `sonora.versionCode=11`, and commit that alone (AGENTS.md "Bump the app version first")
- [X] T002 Look up the current stable `androidx.core:core-ktx`. Add it to `gradle/libs.versions.toml` (`androidx-core-ktx`, version `androidx-core`) and as `implementation(libs.androidx.core.ktx)` in `androidApp/build.gradle.kts`. It is already on the classpath transitively; check with `./gradlew :androidApp:dependencies --configuration releaseRuntimeClasspath` that the declared version does not lower it ([research R12](research.md#r12-dependencies)). Run `./gradlew :androidApp:assembleDebug`

## Phase 2: Foundational (blocks US1, US2 and US4)

`PlaybackStarter` today has one global `attempt` and a global `detached` flag, and only an open
Start Playback consumes `Done`. A start with no screen would wedge it
([research R7](research.md#r7-the-pending-start-lives-in-playbackstarter)).

- [X] T003 [P] Write `TEST/domain/PendingStartMatchTest.kt` for `startedRoute(snapshot, pending)` ([data-model.md](data-model.md) "Has the pending start appeared?"). With `routeId` set: the route with that id, or null when it is not listed. Without `routeId`: a live route (status not `Stopped`) whose `target == pending.target`, for a source with `inputId == what.id`, for a link or station with an input of origin `Runtime` whose `uri` matches by `sameLink` / `sameStation`. A route on another target, a stopped one, or a static input with the same address does not count. When several match, the last one listed is returned, as `findStarted` does today
- [X] T004 Create `MAIN/domain/PendingStartMatch.kt` with `PendingStart`, `StartOrigin { StartPlayback, Share, DirectShare }` and `startedRoute`. `PendingStart` fields, verbatim from the data model: `what: StartWhat`, `target: Target`, `names: StartNames` ("names.source null for a link"), `origin: StartOrigin`, `address: HubAddress` ("the hub it was sent to"), `owner: Any?` ("the screen waiting for it; null for a direct share"), `routeId: String? = null` ("set when the hub answered with a route"), `answeredAfterSeq: Long? = null`. Move the matching of `findStarted` out of `MAIN/ui/session/PlaybackStarter.kt` into `startedRoute`, and have the starter's recovery call it (makes T003 pass, `PlaybackStarterTest` stays green)
- [X] T005 Write the starter tests in `TEST/ui/session/PlaybackStarterTest.kt`; update the existing ones to pass an owner:
  - `pending` is set when a start is sent. It holds what, target, names, origin, the session's address and the owner. It gains the `routeId` when the hub answers. It returns to null at the first session state that lists that route or comes from a read started after the answer (the existing fence rule). It returns to null at once on failure, and when the session's address changes (that start's outcome is then dropped).
  - `start` is refused while `pending != null`, whatever the origin. `run` never waits: while `pending != null` it returns `StartOutcome.Busy` at once and sends nothing. `run` sets `pending` before its first suspension, so a `start` called right after it is refused.
  - `attempt` carries the owner. `detach(ownerA)` while B's start is pending changes nothing for B. A detached failure posts the Rooms notice, as today. A detached success posts nothing.
  - `run(what, target, names)` returns `StartOutcome.Started(route, seq)` or `StartOutcome.Failed(failure)`. It never writes `attempt`, never posts a notice, and recovers after a timeout as `start` does. When the session's address changes while it runs, it returns `StartOutcome.Dropped`.
  - After a successful `run`, `attempt` is still null: a Start Playback opened then is not wedged, and does not jump to that playback.
  - A `run` failure while a Start Playback is open leaves that screen's `attempt` untouched.
- [X] T006 Rework `MAIN/ui/session/PlaybackStarter.kt` as [research R7](research.md#r7-the-pending-start-lives-in-playbackstarter) says:
  - Add `pending: StateFlow<PendingStart?>`, and make the guard `pending != null`.
  - `start(what, target, names, origin, owner: Any)`. `StartAttempt.Starting/Done/Failed` gain `owner`. `consume(owner)` and `detach(owner)` act only when the current attempt has that owner. Remove the global `detached`.
  - Add `suspend fun run(what, target, names): StartOutcome` (`Started`, `Failed`, `Busy`, `Dropped`) for a direct share. It shares the request, recovery and 404 handling with `start` (one private suspend function that returns the outcome).
  - Watch `session.state` to clear `pending` by the rule in T005.
  - Update the class comment (makes T005 pass).
- [X] T007 Adapt the starter's callers:
  - The owner token is the Start Playback entry's destination key (`Destination.StartPlayback`), passed into `StartPlaybackViewModel`. The view model reacts only to attempts with that owner, and calls `consume(owner)` / `detach(owner)`; it also detaches in `onCleared()`.
  - `MAIN/ui/nav/AppNavigation.kt`: in `onBack`, replace `graph.starter.detach()` with `(backStack.top as? Destination.StartPlayback)?.let(graph.starter::detach)`, before `pop()`. The detach must stay synchronous: Navigation 3 clears the entry's view model only after the exit animation, and a refusal answered meanwhile would be shown on the vanishing screen instead of as the Rooms notice.
  - Update `TEST/ui/startplayback/StartPlaybackViewModelTest.kt`. Add tests: closing a Start Playback while another owner's start is pending does not detach that start; after `detach(owner)` and before `onCleared`, a failure posts the Rooms notice and is not shown on the screen.

**Checkpoint**: all tests pass; the app behaves as before.

## Phase 3: User Story 1 - Share a link to Sonora and finish in Start Playback (P1) 🎯 MVP

**Goal**: *Sonora* in the share sheet opens Start Playback with the shared link.

**Independent test**: quickstart rows 1–6 and 23.

- [X] T008 [P] [US1] Write `TEST/domain/SharedLinkTest.kt` for `extractSharedLink(text): SharedLink` ([data-model.md](data-model.md) table). `explicit` is true exactly when an `http(s)` address was found. Cover:
  - title then link → the link only;
  - several links → the first;
  - `HTTPS://` in any case;
  - `…see https://youtu.be/abc).` → `https://youtu.be/abc`;
  - trailing `.` `,` `;` `:` are removed repeatedly;
  - `)` `]` `}` are removed "only while the address holds more of it than of its opening bracket", so `https://en.wikipedia.org/wiki/Foo_(bar)` stays whole and `(see https://x.org/a).` gives `https://x.org/a`;
  - an address ends at a space, tab or line break;
  - no `http(s)` address (plain words, `youtu.be/abc`, an e-mail address) → the whole text, trimmed;
  - empty or blank → `""`;
  - nothing inside the address is rewritten (query and fragment kept).
- [X] T009 [US1] Create `MAIN/domain/SharedLink.kt` with `SharedLink(text, explicit)` and `extractSharedLink` (makes T008 pass)
- [X] T010 [P] [US1] Write `TEST/domain/ShareIntentTest.kt` for `readIncoming(IntentFields)` ([data-model.md](data-model.md) "Reading the intent"). The result is null when:
  - `restored` is true;
  - `launchedFromHistory` is true;
  - the action is `MAIN`;
  - the action is `SEND` with type `image/png`.

  Otherwise:
  - `SEND` with `text/plain` and no shortcut id → `IncomingShare(text, null, coldStart)`;
  - missing text → `""`;
  - with a shortcut id → that id;
  - `android.intent.action.VIEW` with `targetExtra` → `IncomingShare("", targetExtra, coldStart, fromLauncher = true)`;
  - `VIEW` without the extra → null.

  Use string constants, not Android classes.
- [X] T011 [US1] Create `MAIN/domain/ShareIntent.kt` with `IntentFields`, `IncomingShare(text, shortcutId, coldStart, fromLauncher = false)` and `readIncoming` (makes T010 pass)
- [X] T012 [P] [US1] Write `TEST/ui/session/AppCommandsTest.kt`:
  - a command sent before anyone collects arrives once;
  - a second collector after the first one finished gets nothing old;
  - two commands arrive in order.
- [X] T013 [US1] Create `MAIN/ui/session/AppCommands.kt`: `sealed interface AppCommand { data object ShowRooms; data class OpenStartPlayback(val shareId: Long) }`, backed by `Channel<AppCommand>(Channel.BUFFERED)` and exposed as `val commands: Flow<AppCommand> = channel.receiveAsFlow()`, with `fun send(command)` using `trySend` (makes T012 pass)
- [X] T014 [P] [US1] Write `TEST/ui/session/SharedDraftsTest.kt` and extend `TEST/ui/nav/AppBackStackTest.kt`:
  - `SharedDrafts.put(draft)` returns increasing ids, the first one taken from the clock (milliseconds), so an id saved before process death is never handed out again;
  - `take(id)` returns the draft once;
  - `exitsOnClose(id)` keeps answering after `take`;
  - an unknown id gives null and false;
  - `encodeDestination(StartPlayback(null, shareId = 7))` is `share:7`, and decoding it gives an **equal** destination;
  - `AppBackStack.openShared(d)` replaces a `StartPlayback` on top, and pushes `d` on top of anything else.
- [X] T015 [US1] Create `MAIN/ui/session/SharedDrafts.kt` with `SharedDraft(link, target, message, exitOnClose)` (data model) and the store. In `MAIN/ui/nav/Destinations.kt`:
  - give `StartPlayback` a `shareId: Long? = null`;
  - encode it as `share:<n>`, before the other `StartPlayback` cases;
  - add `AppBackStack.openShared`.

  This makes T014 pass ([research R10](research.md#r10-start-playback-opened-by-a-share-and-while-a-start-is-pending)).
- [X] T016 [US1] Extend `TEST/ui/startplayback/StartPlaybackViewModelTest.kt` for a shared draft:
  - the link is in the field, with no source and no target. With a target, it is selected and the "will stop" line shows for a busy one. A `message` shows as the start failure does today;
  - an invalid text shows "Enter a web address (https://…)";
  - the draft survives a new view model built on the same `SavedStateHandle` (rotation);
  - the draft is taken once;
  - the message is removed from the saved state once the user changes the link, source or target, or taps Play, so it does not come back after process death;
  - `exitOnClose` makes Close report `StartExit.ExitApp`;
  - a share-opened screen passes origin `Share`, and others pass `StartPlayback`.
- [X] T017 [US1] Implement the draft in `MAIN/ui/startplayback/StartPlaybackViewModel.kt`:
  - the constructor takes `shareId: Long?` and `SharedDrafts`;
  - on first creation it moves the draft's link, target and message into its `SavedStateHandle` keys (`LINK_KEY`, `TARGET_KEY`, a new `SHARE_MESSAGE_KEY`), and skips the preselection;
  - add `StartExit.ExitApp`.

  In `MAIN/AppGraph.kt` create `SharedDrafts` and `AppCommands` and pass them in. In `MAIN/ui/nav/AppNavigation.kt`, pass `key.shareId`. On `ExitApp`, and on system Back when the top is a `StartPlayback` whose `shareId` `exitsOnClose`, call `onExit` (makes T016 pass).
- [X] T018 [US1] Write `TEST/ui/session/ShareCoordinatorTest.kt` for a share without a target:
  - `OpenStartPlayback` comes with a draft holding the extracted link and `exitOnClose = coldStart`;
  - a share sent while `starter.pending != null` waits, and is handled once it clears;
  - a share sent while `session.state` is `Initial` waits until the address is known;
  - a newer waiting share replaces an older waiting one;
  - nothing is sent to the hub.
- [X] T019 [US1] Create `MAIN/ui/session/ShareCoordinator.kt`, app-scoped, with `fun receive(share: IncomingShare)`. Shares are handled one at a time, each after `starter.pending` is null, and after `session.state` is no longer `Initial` ([research R8](research.md#r8-the-share-coordinator-decides-navigates-and-reports-use)). For no shortcut id, put a draft in `SharedDrafts` and send `OpenStartPlayback(id)`. A shortcut id is treated as no target until T030 and T037. Wire it in `MAIN/AppGraph.kt` (makes T018 pass)
- [X] T020 [US1] Write and pass `TEST/ui/session/SettingsNavigatorTest.kt` / `TEST/ui/settings/SettingsViewModelTest.kt` cases for `SettingsNavigator.dismissOverlays()`:
  - an open hub-address sheet closes without saving;
  - an open confirmation is cancelled as Back would.

  Implement them in `MAIN/ui/session/SettingsNavigator.kt` and `MAIN/ui/settings/SettingsViewModel.kt`. In `MAIN/ui/nav/AppNavigation.kt`, collect `graph.commands.commands` in a `LaunchedEffect(Unit)`:
  - `OpenStartPlayback` → `dismissOverlays()`, then `backStack.openShared(Destination.StartPlayback(null, shareId = id))`;
  - `ShowRooms` → `backStack.selectTab(Destination.Rooms)`.
- [X] T021 [US1] Android entry ([contract](contracts/android-share.md)):
  - In `androidApp/src/main/AndroidManifest.xml`, give `MainActivity` `android:launchMode="singleTask"` and an intent filter for `android.intent.action.SEND`, category `DEFAULT`, `mimeType="text/plain"`.
  - In `DROID/MainActivity.kt`, `onCreate` fills `IntentFields` from `intent` with `restored = savedInstanceState != null`, `coldStart = true` and `launchedFromHistory` from `FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`. `onNewIntent` does the same with `restored = false` and `coldStart = false`. Text is read with `getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()`, the shortcut id with `getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID)` (the compat constant, which needs no API check on minSdk 26; only API 29+ sends it).
  - Any non-null `readIncoming(...)` goes to `graph.shareCoordinator.receive`.
  - Run `./gradlew :androidApp:assembleDebug`.

**Checkpoint**: sharing to *Sonora* works end to end; a Recents relaunch or a rotation does not
repeat it.

## Phase 4: User Story 4 - See a start that is still waiting for the hub (P2)

**Goal**: every pending start shows on Rooms, and in a Start Playback opened meanwhile.

**Independent test**: quickstart rows 13 and 14.

- [X] T022 [P] [US4] Write the `RoomsBuilder.build(snapshot, pending)` cases in `TEST/domain/RoomsBuilderTest.kt`:
  - no pending start → as today;
  - pending on an idle room → a `StartingCard` first in "Now playing", with `title` the room's name, `isGroup` false, `what` "Link" for a link, the station name for a station, the source name for a source, and `kind` `Link`, `Radio` or the source's kind;
  - the target's rooms leave Idle, and `inUse` does not count them;
  - pending on a group → `isGroup` true, the group's name, and all its rooms leave Idle;
  - pending on a busy room → its existing card stays, and the starting card is shown too;
  - `startedRoute` finds the route by `routeId`, or by match before the answer → no starting card;
  - a target missing from the snapshot → `title` = `names.target`;
  - the builder's signature is `build(snapshot, pending)`. It does not check the address: `RoomsViewModel` does that (T024).
- [X] T023 [US4] Implement `StartingCard(title, isGroup, what, kind)` and `RoomsContent.Rooms.starting` in `MAIN/domain/RoomsBuilder.kt`. Update every caller (makes T022 pass)
- [X] T024 [P] [US4] Extend the Rooms view model tests (`TEST/ui/rooms/RoomsViewModelControlsTest.kt` or a new `RoomsViewModelStartingTest.kt`):
  - the card appears when `starter.pending` is set and leaves when it clears, with the same snapshot instance;
  - two equal (snapshot, pending) pairs build once;
  - a pending start whose `address` is not the session's address shows no card. The view model passes `pending` only when `pending.address == s.address`, and null otherwise.
- [X] T025 [US4] In `MAIN/ui/rooms/RoomsViewModel.kt`, take the `PlaybackStarter`, combine `starter.pending` into `state`, and cache the build on (snapshot, pending). Update `roomsViewModel()` in `MAIN/AppGraph.kt` and the view model's construction in `TEST/ui/rooms/RoomsViewModelControlsTest.kt` (makes T024 pass)
- [X] T026 [P] [US4] Add to `TEST/ui/theme/ContrastTest.kt` the pairs `text`, `textSoft` and the link kind's icon colour `#FF8A5B` on `surfaceSunken` `#121418`, each at least 4.5:1 for text (3:1 for the icon). Add `val surfaceSunken: Color = Color(0xFF121418)` to `MAIN/ui/theme/Tokens.kt` ([research R13](research.md#r13-the-starting-cards-colour-is-a-token))
- [X] T027 [US4] Create `MAIN/ui/rooms/StartingCard.kt` from `design/screens/RoomsStarting.dc.html`:
  - radius 22, a dashed 1 dp `sheetHandle` outline on `surfaceSunken`, and the kind tile;
  - the title in Sora 17 sp, then "<what> · Starting…" in `textSoft`;
  - a pulse that stops when animations are off, read as `MarqueeText` reads it;
  - no Stop, no Pause, no volume pill, no member line, and nothing that looks like progress;
  - `semantics { liveRegion = Polite }`, with the content description "Starting <what> in <title>", where `<what>` is "a link" for a link (canvas: "Starting a link in Bedroom") and the source's or station's name otherwise;
  - drawn stale with the rest when the connection is stale.

  Show it first in the Now playing list in `MAIN/ui/rooms/RoomsScreen.kt`.
- [X] T028 [US4] Add to `TEST/ui/startplayback/StartPlaybackViewModelTest.kt`, then implement in `MAIN/ui/startplayback/StartPlaybackViewModel.kt`, `StartPlaybackUiState.kt` and `StartPlaybackText.kt` (from `design/screens/StartPlaybackPending.dc.html`):
  - while another owner's start is pending, the screen shows its link or source and its target, locked, plus the line "Starting <what> in <target>…" (`<what>`: the source's or station's name, or "link"), and Play disabled;
  - its outcome is never consumed here;
  - when it clears, the screen's own draft comes back unlocked.

**Checkpoint**: a start closed before the hub answers shows on Rooms; quickstart rows 13–14.

## Phase 5: User Story 6 - The share sheet follows the hub (P2)

**Goal**: one direct-share target per turned-on room and group, kept in step with the hub.

**Independent test**: quickstart rows 7, 16 and 17; a rename by unit test.

- [X] T029 [P] [US6] Write `TEST/domain/ShareTargetsTest.kt`. Keys and ids:
  - `storeKey()` is `room:<id>` / `group:<id>`;
  - `shareTargetId(hubKey, key)` is `<hubKey>:room:<id>`;
  - `parseShareTargetId` round-trips ids that contain `:`;
  - it returns null for a null id, another hub key, an unknown kind, an empty id or fewer than three parts;
  - `hubKeyOf` is lowercase hex, has no `:`, is the same for the same `baseUrl` and differs for another.

  Then `offeredShareTargets(snapshot, excluded, recent)`:
  - rooms and groups with `enabled = true` and not excluded are in;
  - a room that is not connected and a group with no rooms stay in;
  - turned-off ones are out even when selected;
  - order: `recent` first, in its order, then by name case-insensitively, then by key;
  - a rename shows the new name.
- [X] T030 [US6] Create `MAIN/domain/ShareTargets.kt` with `ShareTargetKey`, `storeKey`, `shareTargetId`, `parseShareTargetId`, `hubKeyOf` (a stable hash of `HubAddress.baseUrl`; `String.hashCode()` is not stable across platforms, so use FNV-1a 64 written out, as lowercase hex), `ShareTarget(key, name)` and `offeredShareTargets`. Makes T029 pass. Then add to `TEST/ui/session/ShareCoordinatorTest.kt`, see it fail, and implement in `ShareCoordinator`: a launcher entry (`fromLauncher`) with a valid id → a draft with an empty link, that target and `exitOnClose = coldStart`; the same when it arrives while `session.state` is `Initial` and the address is loaded afterwards (a cold start from the launcher); an id for another hub → no target
- [X] T031 [P] [US6] Write `TEST/ui/session/ShareTargetSyncTest.kt` with a fake `ShareTargetPublisher` (`maxCount`, `publish(list)`, `clear()`, `reportUsed(id)`):
  - publishes on the first snapshot;
  - republishes when the set of (key, name) in the first `maxCount` changes (rename, add, turn off or on);
  - does not republish on a new order alone, nor on an unchanged snapshot;
  - publishes at most `maxCount`;
  - calls `clear()` when the session has no address;
  - never clears or publishes while the hub is unreachable (stale snapshot or none);
  - publishes the new hub's targets after an address change.
- [X] T032 [US6] Create `MAIN/ui/session/ShareTargetSync.kt` and the `ShareTargetPublisher` interface ([research R5](research.md#r5-one-shared-function-decides-what-offers-and-one-object-publishes-when-it-changes)). It collects `session.state` in the app scope, using a `Live` snapshot only, with an empty selection until US5. Add `publisher: ShareTargetPublisher? = null` to `AppGraph`'s primary constructor and to its public `(dataStorePath, clientIdPath)` constructor. Tests and iOS leave it null; the sync does nothing without a publisher (makes T031 pass)
- [X] T033 [US6] Android publisher ([contract](contracts/android-share.md)):
  - Create `androidApp/src/main/res/xml/shortcuts.xml` with the `<share-target>` (`targetClass` `sonora.multiroom.mobile.android.MainActivity`, `text/plain`, category `sonora.multiroom.mobile.category.SHARE_TARGET`), and add `<meta-data android:name="android.app.shortcuts" android:resource="@xml/shortcuts" />` to the activity.
  - Create `DROID/ShortcutSharePublisher.kt`: below API 29 every call does nothing. Otherwise `maxCount` = `ShortcutManagerCompat.getMaxShortcutCountPerActivity`, and `publish` calls `setDynamicShortcuts`, one `ShortcutInfoCompat` per target with:
    - the id;
    - short and long label = the name;
    - `IconCompat` of `R.mipmap.ic_launcher`;
    - the category;
    - `setLongLived(true)`;
    - rank = position;
    - intent `Intent(Intent.ACTION_DEFAULT)` with component `MainActivity` and extra `sonora.multiroom.mobile.extra.TARGET` = the id.

    `clear` calls `removeAllDynamicShortcuts`, and `reportUsed` calls `reportShortcutUsed`.
  - Pass it from `DROID/SonoraApplication.kt` through the public `AppGraph(dataStorePath, clientIdPath, publisher)` constructor. Make `MainActivity` read `ACTION_VIEW` with that extra (T021 fields).
  - Run `./gradlew :androidApp:assembleDebug`.

**Checkpoint**: on Android 10+ the share sheet lists the turned-on rooms and groups; a launcher
long-press entry opens Start Playback for it.

## Phase 6: User Story 2 - Share straight to an idle room or group (P1)

**Goal**: a direct share to an idle, playable target starts at once and shows on Rooms; to any
other target it opens Start Playback prefilled. The decision has the busy guard from its first
commit.

**Independent test**: quickstart rows 8, 9, 12, 18, 19, 22, 24 and 25.

- [X] T034 [P] [US2] Write `TEST/domain/DirectShareTest.kt` for `decideDirectShare(snapshot, key, link: SharedLink)`, every row of the data model's table:
  - `snapshot == null` → Open, keeping the target when the key parsed;
  - key null → Open with no target;
  - target not in the snapshot → Open with no target;
  - turned off, not connected, or a group with no playable room → Open with no target;
  - link not `Valid` → Open with the target;
  - not `explicit` → Open with the target, even when `checkLink` accepts it: a single word ("Despacito", which `checkLink` turns into `https://Despacito`) and `youtu.be/abc`;
  - an idle room or group → `StartNow(target, uri = LinkCheck.Valid.uri, names)`, where `names.source` is null and `names.target` is the name;
  - a muted idle room, or master mute on → StartNow;
  - busy (US3), each → Open with the target: a room with a playing, starting or paused route, or an announcement ([research R9](research.md#r9-idle-for-a-direct-share)); a room covered by a group route; a group one of whose rooms plays on its own; a group with its own route; the same link already playing there. A route that is `Stopped` does not make the target busy.
- [X] T035 [US2] Create `MAIN/domain/DirectShare.kt` with `DirectShareDecision` and `decideDirectShare`. The busy rule goes through `routesByRoom(snapshot)` from `MAIN/domain/PlaybackRules.kt`, the one place that decides what plays on a room (makes T034 pass)
- [X] T036 [US2] Extend `TEST/ui/session/ShareCoordinatorTest.kt` for a direct share:
  - with no address (`SessionState.NoAddress`) → Open at once, without waiting 5 s, also when the share arrived while the state was still `Initial`;
  - the shortcut id is parsed against the address of the state that gave the snapshot, not the one current when the share arrived;
  - otherwise it waits for `awaitFreshSnapshot()` (at most 5 s) and **never calls `session.acquire()`**; with no screen holding the session (the app left at once) no read happens, the result is null, and the share opens Start Playback prefilled with nothing started;
  - StartNow → `ShowRooms`, then `ShareUse.record(target)` once, then `starter.run(Link(uri), target, names)`;
  - `Failed` while a screen is visible (`session.isHeld`) → `OpenStartPlayback` with a draft holding the link, the target, the message from `startFailureMessage(failure)` and `exitOnClose = coldStart`, with no notice posted. `Failed` while no screen is visible → the failure is posted to `AppMessages`, and no command is sent. In `StartPlaybackViewModelTest`, that draft leaves Play enabled wherever Start Playback would enable it after the same failure (FR-014);
  - `Started` → nothing more; `Dropped` → nothing more;
  - two direct shares in a row → the second is decided only after the first's pending start clears, on a fresh snapshot of its own;
  - a screen start begins while the coordinator waits for the snapshot → it does not call `run` on that decision; it waits for the start to clear and decides again on a new snapshot. The same when `run` returns `Busy`;
  - an id for another hub → Open with no target.
- [X] T037 [US2] Add `val isHeld: Boolean` to `MAIN/ui/session/HubSession.kt` (true while at least one screen holds the session), with a test in `TEST/ui/session/HubSessionTest.kt`. Implement the direct-share path in `MAIN/ui/session/ShareCoordinator.kt`, and create `MAIN/ui/session/ShareUse.kt` (`record(target)` → `publisher?.reportUsed(shareTargetId(...))`; the store is added in T045). Make the start in a share-opened Start Playback call `ShareUse.record` too, with a test in `StartPlaybackViewModelTest` (makes T036 pass)

## Phase 7: User Story 3 - Share to a busy target, and confirm what will stop (P1)

**Goal**: a direct share never replaces what plays; it opens Start Playback prefilled, and Close
leads back where the share came from.

**Independent test**: quickstart rows 10 and 11.

- [X] T038 [US3] Add to `TEST/ui/session/ShareCoordinatorTest.kt`: every `OpenStartPlayback` decision (busy, gone, cannot play, not explicit, state unreadable) sends a draft with the link's `text`, the target as decided and `exitOnClose = coldStart` (FR-005), and never calls `starter.run`; ten busy shares in a row send nothing to the hub (SC-003)
- [X] T039 [US3] Make T038 pass in `MAIN/ui/session/ShareCoordinator.kt`
- [X] T040 [US3] Add a `StartPlaybackViewModelTest` case: a draft with a busy target shows the "will stop" line, or "<source> is already playing in <target>"; nothing is sent until Play. Fix the view model if it fails

**Checkpoint**: US2 and US3 together are shippable; quickstart rows 8–12 and 18–19.

## Phase 8: User Story 5 - Choose which rooms and groups appear in the share sheet (P2)

**Goal**: the "Play from other apps" screen chooses the targets, per hub, kept on the phone.

**Independent test**: quickstart rows 15, 16 and 21.

- [X] T041 [P] [US5] Write `TEST/data/ShareSelectionStoreTest.kt` (DataStore set up as `HubAddressStoreTest.kt` does). Cover:
  - a fresh store gives `ShareSelection(emptySet(), emptyList())`, so everything is selected (FR-017a);
  - `setSelected(false)` adds the key to `excluded`, and `true` removes it;
  - `recordUse` moves the key to the front of `recent`, "at most 50";
  - the selections of two hub addresses are independent;
  - an unreadable stored value counts as empty;
  - keys of rooms the hub no longer lists are kept;
  - a second store on the same file reads the same.
- [X] T042 [US5] Create `MAIN/data/ShareSelectionStore.kt`: `ShareSelection`, `ShareSelectionStore` and `DataStoreShareSelectionStore`, storing JSON under the key `share_selection` in the shared preferences file, keyed by `HubAddress.baseUrl` (follow `MAIN/data/RadioStore.kt`). Wire it in `MAIN/AppGraph.kt`'s private constructor, with an in-memory fake in `TEST/data/InMemoryShareSelectionStore.kt` (makes T041 pass)
- [X] T043 [P] [US5] Write `TEST/domain/ShareSelectionBuilderTest.kt`:
  - rooms, then groups, each sorted by name, then id;
  - `memberNames` for groups only;
  - `selected` = not in `excluded`;
  - `turnedOff` = `enabled == false`;
  - `selectedCount` = rows whose switch is on, turned off or not;
  - `total` = all rows ("6 of 7" for the canvas sample: 5 rooms and 2 groups, Bedroom not selected, Patio off but selected).
- [X] T044 [US5] Create `MAIN/domain/ShareSelectionBuilder.kt` with `ShareSelectionRow` and `ShareSelectionContent(rooms, groups, selectedCount, total)` (makes T043 pass)
- [X] T045 [US5] Feed the selection into `ShareTargetSync` (`excluded`, `recent`), and make `ShareUse.record` also call `store.recordUse`. Add `ShareTargetSyncTest` cases: deselecting republishes without that target; `recent` changes the order but alone does not republish
- [X] T046 [US5] Write `TEST/ui/sharetargets/ShareTargetsViewModelTest.kt` and create `MAIN/ui/sharetargets/ShareTargetsViewModel.kt`, `ShareTargetsScreen.kt` and `ShareTargetsText.kt` from `design/screens/ShareTargets.dc.html`:
  - a Back link "Settings", the title "Play from other apps", the two intro sentences of the canvas;
  - Rooms, then Groups, each row a name (and members for a group) with `SonoraSwitch`;
  - a selected and turned-off row draws its switch on, not dimmed, with "Off · not offered while off";
  - a row not selected and turned off has the switch off and the name muted;
  - toggling calls `setSelected` and changes nothing on the hub (the test checks no hub call);
  - the view model holds the session while the screen is visible (`onVisible` → `session.acquire()`, `onHidden` → `release()`, as the other screens do), so names and "Off" states stay current and a cold open gets a snapshot;
  - each switch's content description names the room or group and says that it is offered when a link is shared from another app (FR-017), for example "Kitchen, offered when you share a link from another app"; the switch's state is announced by its role;
  - each row's touch target is at least 44 dp tall.
- [X] T047 [US5] Add `Destination.ShareTargets` (encoded `share-targets`, with an `AppBackStackTest` round trip) and its entry in `MAIN/ui/nav/AppNavigation.kt`. Add `MAIN/ui/settings/PlayFromAppsRow.kt` below `HubRowView` in `MAIN/ui/settings/SettingsScreen.kt`, from `design/screens/SettingsShare.dc.html`: a share icon, "Play from other apps", and "<selectedCount> of <total> rooms and groups offered", opening `ShareTargets`, with a touch target of at least 44 dp. Add its state to `SettingsViewModel` with a test. The row is always shown; while there is no snapshot (no address, or nothing read yet) it leaves out the count line (spec Assumptions)

**Checkpoint**: all six stories work; quickstart §2 can run in full.

## Phase 9: Polish

- [X] T048 [P] Update `AGENTS.md`:
  - "Project layout": `ui/sharetargets/`, plus `ShareCoordinator`, `ShareTargetSync`, `AppCommands`, `SharedDrafts` and `ShareUse` in `ui/session/`;
  - "Endpoints per screen": a direct share uses the Rooms reads and `POST /api/v2/play`, and "Play from other apps" calls nothing;
  - "Agreed details": the "Starting…" card, and the "Play from other apps" row.
- [X] T049 [P] Add `## [0.11.0-alpha] - Unreleased` to `CHANGELOG.md`, with a link to `specs/011-share-link-to-room/`:
  - share a link from any app to Sonora;
  - direct share to a room or group on Android 10+, starting at once when it is idle;
  - a "Starting…" card for every start still waiting;
  - "Play from other apps" in Settings.
- [X] T050 [P] Delete `docs/backlog/share-link-to-room.md` and `docs/backlog/starting-card-after-close.md` and their rows in `docs/backlog/INDEX.md`. Drop or retarget the links to them in `spec.md`. In `docs/backlog/playback-shortcuts.md`, answer Open question 5 with how MOB-011 publishes shortcuts (dynamic, share-target category, launcher entries open Start Playback)
- [X] T051 Run `./gradlew :androidApp:assembleDebug :composeApp:testAndroidHostTest :composeApp:allTests :composeApp:check`, read its own exit code, and fix what fails. Run it again after any later code change
- [X] T052 (local) Run [quickstart.md](quickstart.md) §2 on the POCO against the real hub, following AGENTS.md "On-device verification". Record the build, device and evidence per row in `specs/011-share-link-to-room/verification.md`. Row 10 runs ten times (SC-003). Note how many targets the POCO's share sheet shows, and whether `route.created` arrived before the `/play` answer (proxy log). Done on the Pixel 5 at the user's choice, with the POCO's share sheet also checked; row 7 is accepted as a platform limit, and the Lenovo tablet's share sheet is a known limit (see `verification.md`)
- [X] T053 Update `docs/testing/full-app-test.md` for this feature, as its "Keeping this script current" says:
  - add a section `## SH. Sharing` after `ST`, with a row for each of quickstart §2 rows 1, 3, 5–12 and 14–25, and their fixtures (the proxy for row 18, the refused address `http://10.255.255.1/stream.mp3` for 12, 13, 24 and 25);
  - rows 2 and 4 repeat MOB-003's Start Playback behaviour once the link is in the field: point to the existing `S` rows instead of copying them. Row 13 is the "Starting…" card, so it goes in `R`;
  - in `R`, add the "Starting…" card (quickstart row 13);
  - in `ST`, add the "Play from other apps" row;
  - in `T`, restore the share selection;
  - set the header to `0.11.0-alpha`, hub API 0.1.38 and the date.

## Dependencies

```
T001 → T002 → Phase 2 (T003–T007)
Phase 2 → US1 (T008–T021) → US4 (T022–T028)
US1 → US6 (T029–T033) → US2 (T034–T037) → US3 (T038–T040) → US5 (T041–T047)
US4 → US2
all stories → T051 → T052; T051 → T053
```

- In Phase 2: T004 before T006; T006 before T007.
- In US1: T011 before T019 and T021; T013 and T015 before T017, T019 and T020.
- US4 needs only Phase 2 and T015 (destinations); it may run beside US6.
- T034/T035 hold the busy guard, so every commit from T037 on is safe to install.
- T045 needs T032 and T037.
- T053 needs no hub: a cloud session may do it right after T051.

## Parallel examples

- Phase 2: T003 beside T005 (different test files).
- US1: T008, T010, T012 and T014 (four new test files); T009 and T013 beside each other.
- US4: T022, T024 and T026.
- US6: T029 beside T031.
- US5: T041 beside T043.
- Polish: T048, T049 and T050.

## Implementation strategy

1. Setup and Phase 2, then US1: sharing to *Sonora* alone is a useful release (the MVP), and it
   proves the activity's read-once rules on the phone early.
2. US4: the card helps every start, before any direct share exists.
3. US6, US2 and US3 together: direct share, never replacing what plays.
4. US5: the selection screen.
5. Polish, the build gate, the on-device run, and the full app test as the last task.
