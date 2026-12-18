# Research: MOB-011 Share a link to a room

Decisions for the plan. Each records what was chosen, why, and what else was considered. Sources are
the repository (read 2026-12-18), the previous Android app as described in
the backlog item
`docs/backlog/share-link-to-room.md` (deleted when this feature shipped it), and the Android documentation linked
below.

## R0. What the previous app did, and where this plan differs

Read from `D:\projects-sonora\mobileapp` on 2026-12-18: `AndroidManifest.xml`, `res/xml/shortcuts.xml`,
`ShareShortcutPublisher.kt`, `ShareTargetSupport.kt`, `MainActivity.kt`, its tests and its plan
`specs/plan-dynamicShareTargetsWithSettings.prompt.md`. That app had minSdk 26, `androidx.core`
1.10.1 and no `androidx.sharetarget`, and it played every share at once.

| Topic | Previous app | This plan | Why |
|---|---|---|---|
| Share target | One `<share-target>` (`text/plain`, category `sonora.multiroom.mobile.SHARE_TARGET`), `meta-data` inside `<activity>` | Same, category `…category.SHARE_TARGET` | Kept; the category name only has to match |
| Publishing | `setDynamicShortcuts`, long-lived, launcher icon, short and long label = name | Same | Kept |
| Shortcut's own intent | `Intent.ACTION_DEFAULT` (its plan notes that `ACTION_SEND` keeps shortcuts out of the sheet) | `ACTION_DEFAULT` | Kept. `ACTION_DEFAULT` is the same action as `ACTION_VIEW`. See R4 |
| Target back from a share | `EXTRA_SHORTCUT_ID`, prefix `output_` / `group_` stripped; the shortcut's extras are not merged into the send intent | `EXTRA_SHORTCUT_ID`, `<hubKey>:room:<id>` | The hub key: R3. Shortcut extras are not read for a share |
| Link | Regex `https?://\S+`, `trimEnd('.', ',', ';', ':', ')', ']', '}')`; no link → error text | Same extraction; no link → the text goes to Start Playback | FR-002 and the "no address" edge case |
| Intent filter | `ACTION_SEND`, `text/*` | `text/plain` | The sharing apps send `text/plain`; `text/*` would also accept files' text types the app cannot use |
| Launch mode | `singleTop` | `singleTask` | R1 |
| Older Android | Direct share only from API 29 (no `sharetarget` either) | Same | R2 |
| Cap | 15, in the selection (`MAX_SHORTCUTS`, Select all / Deselect all) | No cap in the selection; publish truncates to `getMaxShortcutCountPerActivity` | Decided in the spec (FR-017a) |
| When published | On every launch, after a successful `GET /api/outputs`; nothing on failure | On change of the offered list, while the session reads the hub; nothing on failure | FR-007 |
| On a direct share | `POST /api/play` at once, with a host-name `displayName` | Idle → start with link and target only; busy → Start Playback | FR-010–FR-013 |
| Launcher long-press | The shortcuts showed there; tapping one opened the app with an `ACTION_VIEW` intent it ignored | Opens Start Playback with that target | R4 |

Its tests (`ShareTargetSupportTest`: first `http(s)` link in text, a non-`http` scheme gives nothing)
are covered by the extraction tests in [data-model.md](data-model.md).

## R1. One activity, `singleTask`, shares through `onNewIntent`

**Decision**: `MainActivity` gets an `ACTION_SEND` / `text/plain` intent filter and
`android:launchMode="singleTask"`. A cold start reads the share from `onCreate`'s intent; a share
while the app exists arrives through `onNewIntent`. Both hand an `IncomingShare` to the app graph,
read once as described below.

**Rationale**: the app has one `AppGraph`, one `HubSession` and one back stack. With the default
launch mode Android starts a second `MainActivity` inside the sharing app's task, which would make a
second back stack over the same session (two holders, two Start Playbacks sharing one
`PlaybackStarter`). `singleTask` keeps one instance in Sonora's own task. That gives FR-004 ("on top
of whatever the app showed") and FR-005: when the share started the task, finishing it returns to the
app the link came from.

**Alternatives**: `singleTop` (the previous app; its plan says it makes "repeated shares reuse the
existing instance"). It reuses only an instance already on top of the task the share starts in.
A share sheet started from YouTube runs in YouTube's task, so a Sonora opened from the launcher
earlier is not reused. That app had no back stack worth keeping, so it did not matter there. It
does here: FR-004 asks for Start Playback on top of what the app showed. A separate transparent
`ShareActivity` that forwards to `MainActivity`: one more component and an extra hop, for the same
result.

To check on the phone: Back from a cold-start Start Playback returns to YouTube (quickstart row 5).

**A share is read once.** With `singleTask` a share that creates the task becomes the task's base
intent. Android delivers that intent again when the task is relaunched from Recents (with
`FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`), and when the activity is recreated after process death (with a
saved state). `setIntent` changes neither. Replaying a direct share would start playback on the real
hub with no user action. So:
- `onCreate` reads a share only when `savedInstanceState == null` and the intent does not carry
  `FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`;
- `onNewIntent` always reads it (the same flag check applies);
- the decision is the pure function `readIncoming(IntentFields): IncomingShare?` in
  `domain/ShareIntent.kt`, tested first. `IntentFields` holds the action, the text, the shortcut id,
  the launcher extra, the history flag, `restored` and `coldStart`. The activity only copies these
  fields out of the `Intent`.

Rotation recreates the activity with a saved state, so a rotation never reads the share again either
(quickstart rows 22 and 23; rows 24 and 25 cover a direct share that fails).

## R2. Direct-share targets are sharing shortcuts, API 29 and later only

**Decision**: publish targets with `ShortcutManagerCompat.setDynamicShortcuts` as long-lived
shortcuts in the category `sonora.multiroom.mobile.category.SHARE_TARGET`, matched by one
`<share-target>` (`text/plain`) in `res/xml/shortcuts.xml`. The resource is referenced from
`MainActivity` with `android.app.shortcuts` meta-data. The target comes back in
`Intent.EXTRA_SHORTCUT_ID` (API 29+). On API 26–28 the share sheet shows *Sonora* only: no
`androidx.sharetarget`.

**Rationale**: the Sharing Shortcuts API (Android 10) is the only way to offer direct-share targets.
The older `ChooserTargetService` is deprecated since Android 11 and ignored from Android 12
([Provide Direct Share targets](https://developer.android.com/training/sharing/direct-share-targets)).
`androidx.sharetarget` only backports to API 26–28, which none of the test phones run. The previous
app also had minSdk 26 and no `sharetarget`, so this is what users had before. User Story 1
works on every version, so those phones keep a working flow with one more tap.

**Alternatives**: add `androidx.sharetarget` 1.2.0 for API 26–28. It is a new dependency for a
deprecated path on phones nobody here uses; it can be added later without other changes.

**Agreed by the user** (2026-12-18), now in the spec's Assumptions: Stories 2, 3 and 6 apply from
Android 10 on.

## R3. Shortcut ids carry the hub, the kind and the id

**Decision**: the id is `<hubKey>:room:<id>` or `<hubKey>:group:<id>`. `hubKey` is a short stable
hash of the hub's base URL, in lowercase hex. Everything after the second `:` is the id, whatever it
contains. The separator is not a shell metacharacter, so an id can be passed to `adb shell am start`
in single quotes.
Parsing lives in `domain/ShareTargets.kt` (`parseShareTargetId`), written test-first. An id that does
not parse, names another hub or an unknown kind maps to "no target" (Start Playback without a
target).

**Rationale**: FR-008 asks that rooms and groups are never confused, even with the same id. The hub
key covers FR-009: after a change of hub address the old shortcuts stay until the new hub has been
read. A share through an old shortcut in that window must not preselect a room of the new hub that
happens to have the same id.

**Alternatives**: `output_<id>` / `group_<id>` (the old app). No hub key, so a stale shortcut maps
onto the wrong hub. Clearing all shortcuts at once when the address changes: FR-009 says to replace
them once the new hub has been read, and clearing would leave the share sheet empty if the new hub
cannot be reached.

## R4. Launcher long-press shows the targets too; tapping one opens Start Playback for it

**Decision**: the shortcuts are not excluded from the launcher. Each carries its own intent
(`Intent.ACTION_DEFAULT`, that is `ACTION_VIEW`, to `MainActivity`, as the previous app did; extra `sonora.multiroom.mobile.extra.TARGET` = the shortcut id),
because `EXTRA_SHORTCUT_ID` is not set when a shortcut is opened from the launcher. That intent opens
Start Playback with the target selected and no link (Rooms' "Play in room" for rooms, the group
selected for groups).

**Rationale**: `ShortcutInfoCompat.Builder.setExcludedFromSurfaces(SURFACE_LAUNCHER)` stops the
shortcut from being published at all on API ≤ 31, which would remove it from the share sheet too
([ShortcutInfoCompat.Builder](https://developer.android.com/reference/androidx/core/content/pm/ShortcutInfoCompat.Builder)).
Some entry in the long-press menu is therefore unavoidable on those versions, and it should do
something useful.

The previous app had the same long-press entries. Tapping one opened the app, which ignored the
intent.

**Alternatives**: exclude from the launcher on API 33+ only. Two behaviours depending on the Android
version, for no gain. Have the launcher entry open Rooms: it would ignore which entry was tapped.

**Agreed by the user** (2026-12-18), now in the spec's Assumptions.

## R5. One shared function decides what offers, and one object publishes when it changes

**Decision**:
- `domain/ShareTargets.kt`: `offeredShareTargets(snapshot, excluded, recentKeys)` returns the
  ordered list of `ShareTarget(key, name)`. It includes rooms and groups that are turned on and not
  excluded, most recently used first and then by name.
- `ui/session/ShareTargetSync.kt` (app scope): watches the session's snapshots, the address and the
  share selection. It truncates the list to the publisher's `maxCount`. It calls
  `ShareTargetPublisher.publish(list)` only when the truncated list's *set* of keys and names differs
  from the last one published in this process. A change of order alone (a share to a different room
  moves it to the front) does not republish (FR-007); Android ranks the published ones by
  `reportUsed` itself. It calls `clear()` when no address is set. It does nothing while there is no
  snapshot for the current address or the connection is unreachable.
- `ShareTargetPublisher` is an interface in `commonMain` (`maxCount`, `publish`, `clear`,
  `reportUsed`). The Android implementation lives in `androidApp` and uses `ShortcutManagerCompat`;
  iOS and the tests use a no-op or a recording fake.
- **Recording use.** `ShareCoordinator` (a direct share it starts) and `StartPlaybackViewModel` (a start
  from a Start Playback opened by a share) call `ShareUse.record(target)`. That one function calls both
  `publisher.reportUsed` (Android's ranking, FR-020) and `ShareSelectionStore.recordUse` (the order
  for truncation, R6).

**Rationale**: FR-006, FR-007 and FR-023 keep the decision in shared code, tested first. Only the
`ShortcutManagerCompat` calls are Android. `HubSession` already reads only in the foreground
(Principle V), so republishing happens only then, as the spec's assumption says.

**Alternatives**: publish from `MainActivity` by observing the session (the logic would be
Android-only). Compare with `ShortcutManagerCompat.getDynamicShortcuts` before each publish: an
extra call per change; the in-memory comparison costs at most one republish per process start.

**Limit**: `maxCount` is `ShortcutManagerCompat.getMaxShortcutCountPerActivity` (usually 15). The
list is ordered most recently used first, so the truncation keeps the most recently used ones, as
the spec's assumption asks.

## R6. The share selection: excluded keys and recent use, per hub, in the preferences file

**Decision**: `data/ShareSelectionStore.kt`, a `DataStore` store in the app's one preferences file
(as `RadioStore`). Key `share_selection` holds JSON: per hub base URL, the excluded target keys
(`room:<id>`, `group:<id>`) and the recently used keys (most recent first, at most 50). An
unreadable value counts as empty: everything selected, no history.

**Rationale**: storing what is *excluded* makes every new room and group selected without any code
(FR-017a). Keying by hub keeps each hub's selection separate (FR-017). The usage order serves the
truncation in R5. Android keeps its own ranking for the share sheet (FR-020, R8).

**Alternatives**: store the selected set (then new targets need a "seen" list to default them on).
A separate preferences file: unnecessary, the hub address and radio values already share this one.

## R7. The pending start lives in `PlaybackStarter`

**Decision**: `PlaybackStarter` gains `pending: StateFlow<PendingStart?>`, and each start knows who
waits for its outcome.

*Who gets the outcome.* Today one global `attempt` and one global `detached` flag serve every start.
Only an open Start Playback ever consumes `Done`. So a start with no screen (a direct share) would
leave `Done` behind for good: every later start would hit the guard, and the next Start Playback
would jump to that playback. The starter therefore changes as follows:
- The guard is `pending != null`: one start at a time, whatever its origin.
- A screen start (`origin` `StartPlayback` or `Share`) passes an `owner` token: the Start Playback
  entry's destination key, so that `AppNavigation` can detach it synchronously on system Back
  (Navigation 3 clears the entry's view model only after the exit animation, too late for an answer
  that arrives meanwhile). It
  reports through `attempt`, which now carries the owner: `Starting(owner)`, `Done(owner, …)`,
  `Failed(owner, …)`. A view model reacts only to its own token, and calls `consume()` only on it.
  `detach(owner)` detaches only that start. A detached start's outcome goes to Rooms, as today: a
  notice on failure, nothing on success.
- A direct share calls the suspending `run(what, target, names): StartOutcome`, which never touches
  `attempt`. `StartOutcome` is `Started(route, seq)`, `Failed(failure)`, `Busy` (another start is
  pending: `run` never waits, and sets `pending` before its first suspension, so a screen start and a
  direct share cannot both pass the guard) or `Dropped` (the hub address changed while it ran; the
  coordinator then does nothing). The coordinator gets the
  result itself, and a failure never becomes a notice (FR-014).

*The pending start.* `PendingStart` holds what, target, names, origin and the hub address. It also
gets the route id once the hub answered. It is set when the request is sent and cleared:
- on failure, at once;
- on success, at the first session state that both lists the route (by id) or comes from a refresh
  that started after the answer (fence rule), so the card never disappears before the playback's
  card can appear (FR-016b);
- when the session's address changes (the start belonged to the old hub; its outcome is dropped);
- never by a screen closing.

Rooms shows the card from `pending` and the snapshot, through `RoomsBuilder.build(snapshot, pending)`.
The builder hides the card as soon as the snapshot lists the playback. That means the route with
`pending.routeId`, or, before the answer arrived, a live route on `pending.target` that matches what
is starting. The stream's `route.created` can arrive before the `POST /play` answer. The match uses
the rule `findStarted` uses today, moved to `domain/PendingStartMatch.kt` and tested first. The
builder also drops the target's rooms from Idle without counting them as in use, as the design shows.
`RoomsViewModel` combines `starter.pending` with the session and caches its build on the pair
(snapshot, pending), not on the snapshot alone.

**Rationale**: the starter already outlives screens and allows one start at a time. Every start
already goes through it, so the card covers all three origins with one source of truth. Per-start
owners remove the shared flag that let one screen's Close turn another start's failure into a notice.

**Alternatives**: a separate `PendingStarts` holder written by Start Playback and the share
coordinator: two writers for one fact. Keeping the card until the event stream reports the route
only: another client could end it first, and the card would never go.

## R8. The share coordinator decides, navigates and reports use

**Decision**: `ui/session/ShareCoordinator.kt` (app scope) takes each `IncomingShare`, one at a
time. Every share first waits until no start is pending, whether it is a direct share, a share to
*Sonora* or a launcher entry (spec edge case "a share arrives while any start is pending"). A newer
share replaces one that is still waiting. Then:
1. `extractSharedLink(text)` (`domain/SharedLink.kt`, FR-002).
2. No target (a share to *Sonora*) → it puts `SharedDraft(link, null, null, exitOnClose =
   coldStart)` into `SharedDrafts` and sends `OpenStartPlayback(shareId)`. A launcher entry does the
   same with `SharedDraft("", target, null, exitOnClose = coldStart)`.
3. A target → it first waits until `session.state` is no longer `Initial`: on a cold start the
   address is still being loaded, and the shortcut id can only be parsed against it. With no address,
   `decideDirectShare(null, …)` at once. Otherwise it waits for a fresh snapshot
   (`awaitFreshSnapshot`, at most 5 s), parses the id against the address of the state that gave
   it, and calls `decideDirectShare(snapshot, key, link)` (`domain/DirectShare.kt`, test-first):
   `StartNow(target, uri, names)` or `OpenStartPlayback(link, target?)`. If a start became pending
   during the wait, the decision is stale: it waits again and decides on a new snapshot. A launcher
   entry waits for the same state before its id is parsed.
4. `StartNow` → command `ShowRooms`, `ShareUse.record(target)`, then
   `starter.run(Link(uri), target, names)`. On `Busy` it goes back to step 3. On `Dropped` it does
   nothing. On `Failed` it puts `SharedDraft(link, target, message, exitOnClose = coldStart)` into
   `SharedDrafts` and sends `OpenStartPlayback(shareId)` (FR-014), if a screen is visible
   (`session.isHeld`). Otherwise it posts the failure to `AppMessages` as a detached start's failure, so
   an old refusal does not open Start Playback the next time the user opens Sonora.
   Every `OpenStartPlayback` decision of step 3 likewise carries `exitOnClose = coldStart` (FR-005).

**The coordinator never holds the session** (`acquire`). A share brings the activity to the
foreground, and its visible screen holds the session as every screen does; that screen's connect
and the coordinator's `requestRefresh()` give the fresh read. If the user leaves the app before the
read, the screen releases the session, nothing is read, `awaitFreshSnapshot` gives null after 5 s,
and the share opens Start Playback prefilled without starting anything. So a share never keeps a
connection in the background (Principle V). The pending start itself continues there, as every
start does since MOB-003 (spec edge case "the app goes to the background with a start pending").

Navigation commands go through a buffered `Channel` in the graph (`AppCommands`), exposed with
`receiveAsFlow()`. Each command is delivered once and waits for a collector. A cold-start share is
emitted before `setContent` has composed: a `SharedFlow` without replay would drop it, and one with
replay would deliver it again after a rotation. `AppNavigation` collects the commands:
- `ShowRooms` → `selectTab(Rooms)`.
- `OpenStartPlayback` → first dismisses what a Back would: the Settings hub-address sheet request
  (`SettingsNavigator`) and an open confirmation (`SettingsActions`), as the spec's edge case asks.
  Then it applies `AppBackStack.openShared(destination)`: it replaces a Start Playback on top, or
  pushes one otherwise. No start is pending at that point, because the coordinator waited.

**Rationale**: the decision is shared code and pure (FR-010–FR-012, FR-023). The coordinator is the
only place that turns a share into navigation, so the Android side only copies intent fields.

**Alternatives**: decide inside `StartPlaybackViewModel` (the start-now path never opens it). Decide
in `MainActivity` (Android-only logic, against FR-023).

## R9. "Idle" for a direct share

**Decision**: `decideDirectShare` returns `StartNow` only when all of these hold:
- the target exists and is turned on;
- a room is connected (`available`), or a group has at least one member that is turned on and
  connected;
- `routesByRoom` lists no live route (any status but Stopped, announcements included) on any room the
  target covers: the room itself, or every known member of the group.

Otherwise it returns `OpenStartPlayback` with the target when Start Playback could select it
(`StartPlaybackBuilder`'s `selectable`), else without one. An unreadable state (no snapshot within the
timeout, no address) also returns `OpenStartPlayback`.

**Rationale**: FR-011 says busy means "any playback, whatever its state", using the existing single
rule (`routesByRoom` over `occupiedRooms`). Announcements count, because starting a link replaces the
route an announcement ducks. Reusing `selectable` keeps "can be picked" the same as in the picker.

**Alternatives**: `TargetStatuses` (ignores announcements, so a room playing only an announcement
would count as idle) or `StartConsequence`. The latter answers "what will stop", and FR-011 is
deliberately wider.

## R10. Start Playback opened by a share, and while a start is pending

**Decision**:
- `Destination.StartPlayback` gains `shareId: Long?`, a serial the coordinator assigns. The draft
  itself (link text, target, message, `exitOnClose`) waits in the graph's `SharedDrafts`, keyed by
  that serial. The view model takes it out once and writes it into its `SavedStateHandle`.
  `encodeDestination` saves the serial (`share:<n>`), so after a rotation the restored destination
  equals the old one. Navigation 3 keys an entry's view model and saved state by the destination's
  `toString()` (`defaultContentKey`, navigation3-runtime 1.2.0). A field that is not saved would
  give the entry a new, empty view model after a rotation. After process death the serial finds no
  draft and the screen opens empty.
- The same defect already exists for `StartPlayback.fixedName` and `NowPlaying.startedAfterSeq` /
  `targetName`, which are not saved either. That is outside this feature; see
  [the backlog item](../../docs/backlog/rotation-resets-unsaved-destinations.md).
- `exitOnClose` is set for a share that started the activity (cold start). Close and Back then finish
  the activity, so the user returns to the sharing app (FR-005, R1).
- When `starter.pending` exists and the start is not this view model's own, the view model shows that
  start's link or source and its target, locked, and the line "Starting <what> in <target>…"
  (FR-016c). `<what>` is the source's or station's name, or "link". It never consumes that start's
  outcome. When the pending start ends, the screen's own draft (if any) comes back unlocked.
- A start from a share-opened Start Playback records the use of its target (`ShareUse.record`,
  FR-020).

**Rationale**: the screen already does everything else a shared link needs: one prefill path.

**Alternatives**: a separate "share" screen: more UI, a design pass, and a second copy of MOB-003's
rules.

## R11. "Play from other apps": a Settings row and a screen

**Decision**: `Destination.ShareTargets`, pushed from a new row under the Hub row
(`ui/settings/PlayFromAppsRow`). It is drawn as the Hub row is, with the share icon and the line
"<n> of <m> rooms and groups offered". `n` counts the rooms and groups whose switch is on, turned off
or not, as FR-017's example ("6 of 7") and the canvas do. The screen (`ui/sharetargets/`) lists
rooms and then groups with `SonoraSwitch`, the dimmed state and the "Off · not offered while off"
line (FR-018). Its rows come from `ShareSelectionBuilder.build(snapshot, excluded)` in `domain/`,
tested first.

**Rationale**: as decided on the canvas and in the spec (2026-12-18). The number answers "how many did
I choose". The screen explains why a chosen room that is off is missing from the sheet.

**Alternatives**: count only what the sheet can show (turned on and chosen). That departs from the
agreed design and spec, and it still would not match the sheet beyond Android's cap.

## R12. Dependencies

**Decision**: declare `androidx.core:core-ktx` in `androidApp`, for `ShortcutManagerCompat`,
`ShortcutInfoCompat` and `IconCompat`. It already arrives through `activity-compose` (the Gradle
cache holds 1.18.0). Look up the current stable version when adding it, and add it to
`gradle/libs.versions.toml` (Principle VII). Nothing in `commonMain`.

**Rationale**: the app now calls it directly, so it should not depend on a transitive version.

**Alternatives**: rely on the transitive copy (it can change under the app). `androidx.sharetarget`:
see R2.

## R13. The "Starting…" card's colour is a token

**Decision**: the card's background `#121418` (design `RoomsStarting`) becomes the theme token
`surfaceSunken`. Its dashed outline uses the existing `sheetHandle` (`#3A3E46`), and "Starting…" uses
`textSoft`. `ContrastTest` gains `text`, `textSoft` and the link kind's icon colour on
`surfaceSunken`.

**Rationale**: Principle VI: colours come from tokens, and every new text background is checked for
4.5:1.

## R14. Any app can send a direct share

The exported `ACTION_SEND` filter accepts an `EXTRA_SHORTCUT_ID` from any app, not only from the share
sheet. An installed app could therefore start a link in an idle room without a tap, as with the
previous app. Android gives the receiver no reliable way to tell the share sheet from another
sender. It can only start in an *idle* room, never replace anything. This is noted for the owner and
not changed by this plan.
