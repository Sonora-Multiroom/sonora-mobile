# Research: MOB-011 Share a link to a room

Decisions for the plan. Each records what was chosen, why, and what else was considered. Sources are
the repository (read 2026-12-18), the previous Android app as described in
[the backlog item](../../docs/backlog/share-link-to-room.md), and the Android documentation linked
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
| Target back from a share | `EXTRA_SHORTCUT_ID`, prefix `output_` / `group_` stripped; the shortcut's extras are not merged into the send intent | `EXTRA_SHORTCUT_ID`, `<hubKey>\|room\|<id>` | The hub key: R3. Shortcut extras are not read for a share |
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
while the app exists arrives through `onNewIntent`. Both hand an `IncomingShare` to the app graph and
call `setIntent` with a plain intent, so recreation does not replay it.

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

**Decision**: the id is `<hubKey>|room|<id>` or `<hubKey>|group|<id>`. `hubKey` is a short stable
hash of the hub's base URL, and everything after the second `|` is the id, whatever it contains.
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
  share selection. It calls `ShareTargetPublisher.publish(list)` only when the list (keys, names,
  order) differs from the last one published in this process. It calls `clear()` when no address is
  set. It does nothing while there is no snapshot for the current address or the connection is
  unreachable.
- `ShareTargetPublisher` is an interface in `commonMain` (`publish`, `clear`, `reportUsed`). The
  Android implementation lives in `androidApp` and uses `ShortcutManagerCompat`; iOS and the tests
  use a no-op or a recording fake.

**Rationale**: FR-006, FR-007 and FR-023 keep the decision in shared code, tested first. Only the
`ShortcutManagerCompat` calls are Android. `HubSession` already reads only in the foreground
(Principle V), so republishing happens only then, as the spec's assumption says.

**Alternatives**: publish from `MainActivity` by observing the session (the logic would be
Android-only). Compare with `ShortcutManagerCompat.getDynamicShortcuts` before each publish: an
extra call per change; the in-memory comparison costs at most one republish per process start.

**Limit**: the Android publisher truncates the list to
`ShortcutManagerCompat.getMaxShortcutCountPerActivity`. The list is ordered most recently used first,
which is what the spec's assumption asks.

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

**Decision**: `PlaybackStarter` gains `pending: StateFlow<PendingStart?>` and `start(…)` takes an
`origin` (`StartPlayback`, `Share`, `DirectShare`). `PendingStart` holds what, target, names and
origin, plus the route id once the hub answered. It is set when the request is sent and cleared:
- on failure, at once;
- on success, at the first session state that both lists the route (by id) or comes from a refresh
  that started after the answer (fence rule), so the card never disappears before the playback's
  card can appear (FR-016b);
- never by a screen closing.

Rooms shows the card from `pending` and the snapshot, through `RoomsBuilder.build(snapshot,
pending)`. The builder hides the card once the snapshot lists the route, and drops the target's rooms
from Idle without counting them as in use, as the design shows.

**Rationale**: the starter already outlives screens and allows one start at a time. Every start
already goes through it, so the card covers all three origins with one source of truth.

**Alternatives**: a separate `PendingStarts` holder written by Start Playback and the share
coordinator: two writers for one fact. Keeping the card until the event stream reports the route
only: another client could end it first, and the card would never go.

## R8. The share coordinator decides, navigates and reports use

**Decision**: `ui/session/ShareCoordinator.kt` (app scope) takes each `IncomingShare(text, targetId?,
coldStart)`:
1. `extractSharedLink(text)` (`domain/SharedLink.kt`, FR-002).
2. No target → navigation command `OpenStartPlayback(prefill = link)`.
3. A target → waits until no start is pending (one share at a time; a newer share replaces a waiting
   one), holds the session (`acquire`), reads a fresh snapshot (`awaitFreshSnapshot`), releases.
   Then it calls `decideDirectShare(snapshot, target, link)` (`domain/DirectShare.kt`, test-first):
   `StartNow(target, link, names)` or `OpenStartPlayback(link, target?)`.
4. `StartNow` → command `ShowRooms`, `starter.start(Link, target, names, origin = DirectShare)`,
   `publisher.reportUsed(key)`. A failure of a `DirectShare` start does not post a notice. The
   starter hands it back, and the coordinator sends `OpenStartPlayback(link, target, message)`
   (FR-014).

Navigation commands are a `SharedFlow` in the graph (`AppCommands`). `AppNavigation` collects it:
`ShowRooms` → `selectTab(Rooms)`; `OpenStartPlayback` → push
`Destination.StartPlayback(shared = SharedDraft(...))`. The draft replaces any Start Playback on top
whose start is not in flight (edge case "share while Start Playback is open").

**Rationale**: the decision is shared code and pure (FR-010–FR-012, FR-023). The coordinator is the
only place that turns a share into navigation, so the Android side only parses intents.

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
- `Destination.StartPlayback` gains `shared: SharedDraft?` (link text, target, message,
  `exitOnClose`). On first creation the view model writes them into its `SavedStateHandle` (link,
  target, message), so rotation keeps them. The destination saves as `play` (the draft is not
  restored after process death).
- `exitOnClose` is set for a share that started the activity (cold start). Close and Back then finish
  the activity, so the user returns to the sharing app (FR-005, R1).
- When `starter.pending` belongs to another screen, the view model shows its link or source and target
  locked, and the status line "Starting <what> in <target>…" (FR-016c). `<what>` is the source's or
  station's name, or "link".
- A start from a share-opened Start Playback reports use of its target (`reportUsed`, FR-020).

**Rationale**: the screen already does everything else a shared link needs: one prefill path.

**Alternatives**: a separate "share" screen: more UI, a design pass, and a second copy of MOB-003's
rules.

## R11. "Play from other apps": a Settings row and a screen

**Decision**: `Destination.ShareTargets`, pushed from a new row under the Hub row
(`ui/settings/PlayFromAppsRow`). It is drawn as the Hub row is, with the share icon and the line
"<n> of <m> rooms and groups offered". `n` counts what is turned on *and* selected, which is what the
share sheet really offers. The screen (`ui/sharetargets/`) lists rooms and then groups with
`SonoraSwitch`, the dimmed state and the "Off · not offered while off" line (FR-018). Its rows come
from `ShareSelectionBuilder.build(snapshot, excluded)` in `domain/`, tested first.

**Rationale**: as decided on the canvas (2026-12-18). The canvas sample counted a selected room that
is off as offered ("6 of 7"); counting what is really offered follows FR-017's word and Principle II.

**Alternatives**: count selected rooms and groups, as the sample does. The number then includes
Patio, which the share sheet does not show.

## R12. Dependencies

**Decision**: declare `androidx.core:core-ktx` in `androidApp`, for `ShortcutManagerCompat`,
`ShortcutInfoCompat` and `IconCompat`. It already arrives through `activity-compose` (the Gradle
cache holds 1.18.0). Look up the current stable version when adding it, and add it to
`gradle/libs.versions.toml` (Principle VII). Nothing in `commonMain`.

**Rationale**: the app now calls it directly, so it should not depend on a transitive version.

**Alternatives**: rely on the transitive copy (it can change under the app). `androidx.sharetarget`:
see R2.
