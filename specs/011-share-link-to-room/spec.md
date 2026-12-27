# Feature Specification: Share a Link to a Room from Any App

**Feature Branch**: `011-share-link-to-room`

**Created**: 2026-12-18

**Status**: Draft

**Input**: User description: "@docs/backlog/share-link-to-room.md": let the user share a link from
the YouTube or SoundCloud app, or any app, straight to Sonora or to one of its rooms and groups, as
the previous Android app could. Three decisions were made with the user on 2026-10-05: a direct
share to a busy target asks first, only turned-on rooms and groups are offered, and every share
target uses the app icon. On 2026-12-18 the user added the backlog item
"@docs/backlog/starting-card-after-close.md" to this feature: a direct share is confirmed by a
"Starting…" card on Rooms, and that card also shows any other start of the app's that is still
waiting for the hub.

## Clarifications

### Session 2026-12-18

- Q: What does the user see while a direct share to an idle target starts, and after it succeeds? →
  A: Sonora opens on Rooms, where the target shows a "Starting…" card until the hub answers; the card
  then becomes the playback's own card. The user taps it for Now Playing. The backlog item "Show a
  start that is still pending after Start Playback closes" is part of this feature, so the same card
  shows every start of the app's that is still pending (FR-015–FR-016c).
- Q: Where does the user choose which rooms and groups the share sheet offers? → A: On a screen of
  its own, "Play from other apps", opened from a row of the same name under the Hub row in Settings,
  with one switch per room and group (FR-017). A share icon on each row of the Rooms and Groups tabs
  was tried on the design canvas first and looked crowded next to the on/off switch. A fifth
  "Sharing" tab was tried next; "Sharing" did not say that it is about links shared *from* another
  app (YouTube, SoundCloud) *into* Sonora, and a tab has no room for a clearer name. The choice is a
  phone setting, like the hub address, so it sits beside it.
- Q: Which rooms and groups are selected by default, and is there a cap? → A: All of them, and every
  new one, are selected; the app sets no cap. Android shows what fits, ranked by use; the selection
  says so (FR-017a).

## Background

Today the app plays a link only through Start Playback (MOB-003): the user taps Share → Copy link in
YouTube or SoundCloud, switches to Sonora, opens Start Playback, pastes, picks a room and taps Play.
The previous Android app reduced this to Share → *Kitchen*, and the rewrite lost that.

Android's share sheet has two kinds of entries for an app:

- **The app itself** ("Sonora"), listed with the other apps.
- **Direct-share targets** ("Kitchen", "Downstairs"), shown in a row of people and places at the top
  of the sheet. The app publishes them ahead of time; Android shows as many as it has room for
  (2 or 3 on the test phones, 2026-12-19) and ranks them by how often each is used.

This feature uses both. The link-playback rules of MOB-003 (and the refusal messages of MOB-006 and
later) stay as they are: a shared link is played exactly as a pasted one.

A start outlives its screen (MOB-003), and the hub resolves a link before it makes a playback (a good
link takes a couple of seconds, an unreachable address about 10 s, the app waits up to 30 s). Its
event stream reports a playback only once it plays (MOB-010). So today Rooms shows nothing until the
hub answers. A direct share has no screen of its own, so this feature adds a "Starting…" card on
Rooms for the app's own pending start, whatever opened it.

"Target" below means a room or a group, as in Start Playback. "Busy" means that something plays on
it (FR-011).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Share a link to Sonora and finish in Start Playback (Priority: P1)

In YouTube the user taps Share and picks *Sonora*. Start Playback opens with the link already in the
field. The user picks a room and taps Play, as if they had pasted it.

**Why this priority**: It removes the copy, switch and paste steps for every link, from every app,
and needs no new screen and no design work. It also is the fallback that every other story uses
when it cannot start playback directly.

**Independent Test**: With the hub address set, share a SoundCloud track from the SoundCloud app and
pick Sonora. Start Playback shows the link and no target selected; pick an idle room and tap Play:
the track plays and Now Playing opens.

**Acceptance Scenarios**:

1. **Given** the hub address is set, **When** the user shares text containing a link to Sonora,
   **Then** Start Playback opens with that link in the field, no source and no target selected, and
   the rest of the screen as MOB-003 describes it.
2. **Given** the shared text is a title followed by a link ("Flickermood by Forss
   https://soundcloud.com/forss/flickermood"), **When** it arrives, **Then** the field holds only the
   link.
3. **Given** the shared link ends with punctuation that belongs to the sentence around it ("…see
   https://youtu.be/abc).", **When** it arrives, **Then** the closing punctuation is not part of the
   link in the field.
4. **Given** Start Playback was opened by a share, **When** the user picks a busy room, **Then** the
   "will stop" line shows and the Play button reads "Play link in <room>", as for a pasted link.
5. **Given** Start Playback was opened by a share, **When** the user taps Play and the hub refuses
   the link, **Then** the same message shows as for a pasted link, and the user can pick another
   room and try again.
6. **Given** Sonora was already open on another screen, **When** a share arrives, **Then** Start
   Playback opens with the shared link on top of what was open.

---

### User Story 2 - Share straight to an idle room or group (Priority: P1)

In the share sheet the user picks *Kitchen* (a direct-share target). Kitchen is idle, so the hub
starts the link there at once, without another tap.

**Why this priority**: This is what the old app did and what users lost: one step from "I want to
hear this" to it playing.

**Independent Test**: With Kitchen idle, share a SoundCloud track and pick *Kitchen* in the share
sheet. Sonora opens on Rooms with a "Starting…" card for Kitchen, without opening Start Playback;
within a few seconds the card becomes Kitchen's playing card.

**Acceptance Scenarios**:

1. **Given** Kitchen is turned on and nothing plays in it, **When** the user shares a link to the
   *Kitchen* target, **Then** the app asks the hub to play the link in Kitchen without asking the
   user anything, and Sonora opens on Rooms with a "Starting…" card for Kitchen.
2. **Given** the "Starting…" card shows for Kitchen, **When** the hub reports the new playback,
   **Then** the card is replaced by Kitchen's playback card, and tapping it opens Now Playing as
   usual.
3. **Given** the group Downstairs is turned on and nothing plays in any of its rooms, **When** the
   user shares a link to *Downstairs*, **Then** the link starts on the group at once, and the
   "Starting…" card names Downstairs.
4. **Given** the app was in the background for an hour, **When** a direct share arrives, **Then**
   the app decides "idle" from the hub's state read after the share arrived, never from what it
   last saw.
5. **Given** a direct share is starting, **When** the hub refuses the link (unusable, unreachable,
   room refused), **Then** the "Starting…" card goes away, and Start Playback opens with the link and
   the target selected and shows the message the app shows today for that refusal.
6. **Given** a direct share is starting, **When** the hub has not answered after 30 seconds,
   **Then** the app checks whether the link started on the target, as MOB-003 does after a timeout:
   if it did, the card becomes the playback's card; if not, Start Playback opens prefilled with
   "Couldn't reach the hub".

---

### User Story 3 - Share to a busy target, and confirm what will stop (Priority: P1)

The user picks *Living room* in the share sheet, but a radio station plays there. The app does not
replace it silently: Start Playback opens with the link and Living room already selected, the line
"Radio Paradise will stop in Living room" shows, and the link starts only after a tap on Play.

**Why this priority**: Without it, a share could stop someone else's music in another room without
warning (decided by the user, 2026-10-05). Story 2 cannot ship without this guard.

**Independent Test**: Start a stream in Living room from Rooms. Share a link to *Living room*. Start
Playback opens with both filled in and the "will stop" line; nothing changed on the hub until Play.

**Acceptance Scenarios**:

1. **Given** a playback runs in Living room, **When** the user shares a link to *Living room*,
   **Then** Start Playback opens with the link and Living room selected, shows the "will stop" line,
   and the hub's state is unchanged.
2. **Given** a group playback covers Kitchen, **When** the user shares a link to *Kitchen*, **Then**
   Kitchen counts as busy and Start Playback opens prefilled.
3. **Given** the group Downstairs is idle but one of its rooms plays something on its own, **When**
   the user shares a link to *Downstairs*, **Then** Downstairs counts as busy and Start Playback
   opens prefilled.
4. **Given** a playback in Living room is paused, **When** the user shares a link to *Living room*,
   **Then** Living room counts as busy.
5. **Given** the app cannot read the hub's state after the share arrives (hub unreachable, request
   fails), **When** a direct share arrives, **Then** nothing is started and Start Playback opens
   with the link and the target selected, showing the hub as unreachable as it does today.

---

### User Story 4 - See a start that is still waiting for the hub (Priority: P2)

The user starts a link from Start Playback and closes the screen before the hub answers, or shares a
link straight to a room. Rooms shows a "Starting…" card for that room until the hub answers, instead
of nothing for up to 30 seconds. Opening Start Playback again in that time says what is starting and
where.

**Why this priority**: It is how a direct share is confirmed (User Story 2), and it fixes the same
silence for starts made from Start Playback (backlog item "Show a start that is still pending after
Start Playback closes", now part of this feature).

**Independent Test**: In Start Playback, choose `http://10.255.255.1/stream.mp3` (the hub refuses it
after about 10 s) and an idle room, tap Play and close the screen at once. Rooms shows a "Starting…"
card for that room; after about 10 s the card goes and the usual failure notice shows. Repeat with
the reference SoundCloud track: the card becomes the room's playing card.

**Acceptance Scenarios**:

1. **Given** a start from Start Playback is still waiting for the hub, **When** the user closes Start
   Playback, **Then** Rooms shows a "Starting…" card for the chosen room or group, naming what is
   starting (the source's or station's name, or "Link" for a link, which the hub has not named yet).
2. **Given** a "Starting…" card shows, **When** the hub reports the new playback, **Then** the card
   gives way to the playback's own card, with no moment where both show or neither shows.
3. **Given** a "Starting…" card shows, **When** the start fails, **Then** the card goes away and the
   failure is reported as it is today (a notice for a start from Start Playback; Start Playback
   reopened with the message for a direct share).
4. **Given** a start is pending, **When** the user opens Start Playback again, **Then** it says what is
   starting and where ("Starting <what> in <target>…"), and no second start can be sent until the
   first has finished, as today.
5. **Given** the "Starting…" card shows, **When** the user looks at it, **Then** it has no Stop, Pause
   or volume control, and nothing that looks like progress, because the hub has no playback yet to
   act on.
6. **Given** a start is pending on a busy room, **When** Rooms shows it, **Then** the room's existing
   playback card stays as the hub reports it, and the "Starting…" card is shown with it.

---

### User Story 5 - Choose which rooms and groups appear in the share sheet (Priority: P2)

The user has twelve rooms and four groups but shares only to three of them. On the "Play from other
apps" screen, opened from Settings, each room and group has a switch the user can turn on or off,
so the user decides which targets the share sheet can offer.

**Why this priority**: The share sheet shows only a few direct-share targets. Without a choice,
Android's ranking alone decides which ones the user sees. Stories 1–3 work without it, with every
turned-on target offered.

**Independent Test**: On the "Play from other apps" screen, turn off every room except Kitchen and
every group except Downstairs. Share a link: the share sheet offers *Kitchen* and *Downstairs* and
no other Sonora target. Turn Bedroom on again: it reappears in the share sheet.

**Acceptance Scenarios**:

1. **Given** a fresh install or a newly added room or group, **When** the user opens the "Play from
   other apps" screen, **Then** its switch is on.
2. **Given** the "Play from other apps" screen, **When** the user turns a room's switch off,
   **Then** that room stops being offered in the share sheet, and nothing changes on the hub.
3. **Given** a room's switch on the "Play from other apps" screen is on but the room is turned off,
   **When** the user opens the share sheet, **Then** that room is not offered; its row on the screen
   shows that it is not offered while off. Once it is turned on again, it is offered again without
   the user touching its switch.
4. **Given** the user changed the selection, **When** the app is closed and opened again, **Then**
   the selection is kept on the phone.
5. **Given** more targets are selected than Android shows at once, **When** the user looks at the
   "Play from other apps" screen, **Then** it says that Android decides how many the share sheet
   shows and that the ones used most come first; nothing stops the user selecting more.

---

### User Story 6 - The share sheet follows the hub (Priority: P2)

The user renames *Kitchen* to *Kitchen speaker* on the hub, adds a group and turns a room off. The
next time they share a link, the share sheet shows the new name, the new group, and not the room
that is off.

**Why this priority**: A share target that names a room that no longer exists, or misses a new one,
makes the shortcut useless.

**Independent Test**: Rename a room on the hub, open Sonora, then share a link: the share sheet uses
the new name. Turn a room off from Settings: it leaves the share sheet.

**Acceptance Scenarios**:

1. **Given** the app is in the foreground, **When** a target is added, removed, renamed, turned on or
   turned off on the hub, **Then** the share sheet reflects it the next time it is opened.
2. **Given** the hub cannot be reached, **When** the app is opened, **Then** the share targets the
   app published last stay as they are.
3. **Given** no hub address was ever set, **When** the user opens the share sheet, **Then** Sonora
   appears as an app and offers no direct-share targets.

---

### Edge Cases

- **Shared text without a web address** (plain words, an email address): Start Playback opens with
  the text in the field and shows MOB-003's "Enter a web address (https://…)", since the text came
  in like a paste. A direct share of such text starts nothing and opens Start Playback the same way,
  with the target selected. Only an explicit `http`/`https` address in the shared text can start
  directly: a single word or a link without a scheme ("youtu.be/abc") opens Start Playback with the
  target selected, even though the field would accept it (decided 2026-12-18).
- **Shared text with several links**: the first `http`/`https` address is used.
- **A link without a scheme** inside the text ("youtu.be/abc"): not recognised as a link, so the
  whole text goes into the field, where MOB-003's own rule (add `https://`) applies.
- **No hub address set**: Start Playback shows the state it shows today without one (MOB-003), with
  the shared text kept in the field. A direct share starts nothing.
- **A direct-share target that is gone**: the room or group was deleted, turned off or the share
  target is stale. Start Playback opens with the link and no target selected.
- **A direct-share target that cannot play**: a room that is not connected, or a group whose rooms
  are all off or not connected. Start Playback opens with the link and no target selected, and the
  target shows dimmed in the grid with its status line, as today.
- **An idle target that is muted, or master mute on**: it counts as idle and starts at once; the
  playback's card and Now Playing show the mute state as the app does elsewhere.
- **A share arrives while Start Playback is open with a draft**: the share replaces the draft (link,
  source and target), unless a start is in flight there; then the share waits until that start has
  finished and then opens as usual.
- **A share arrives while any start is pending** (a direct share or one from Start Playback, up to
  30 seconds): the second share is handled after the first start has finished, so two starts are
  never in flight at once. Until then the "Starting…" card shows the first one.
- **The hub becomes unreachable while a "Starting…" card shows**: the card stays, marked stale like
  the rest of Rooms, until the start's outcome (or MOB-003's timeout recovery) decides it.
- **The app goes to the background with a start pending**: the start continues, as today; the card is
  shown again on return if the start is still pending, and is gone if it has finished.
- **A start that the hub reports as started, then ends at once** (a link the hub could not play after
  all): the card gives way to the playback's card, which then ends as any playback does (MOB-002).
- **The same link is already playing on the chosen target**: the target is busy, so Start Playback
  opens prefilled and shows "<source> is already playing in <target>" if the app recognises it, or
  the "will stop" line otherwise; nothing is sent without a tap.
- **A share from a link the hub answers after the screen closed**: the start continues in the
  background as MOB-003's starts do, and its result is reported the same way.
- **Sharing to Sonora while it shows the "Set the hub address" sheet** or a confirmation dialog: the
  share opens Start Playback on top; the dialog's own action is cancelled as Back would.
- **The share sheet's own limits**: Android decides how many direct-share targets to show and in
  which order. The app cannot force a target into the visible row; Ranking (FR-020) only influences
  it.

## Requirements *(mandatory)*

### Functional Requirements

**Receiving a share**

- **FR-001**: The app MUST appear in the Android share sheet for shared text, as *Sonora*.
- **FR-002**: From shared text, the app MUST take the first `http` or `https` address, ending at the
  first space or line break, and drop trailing characters that close the sentence around it (`.`,
  `,`, `;`, `:`, and `)`, `]`, `}` when the address has no matching opening bracket, so
  `…/wiki/Foo_(bar)` stays whole). When the text contains no such address, the whole text (trimmed) is
  used. The result then goes through MOB-003's link normalisation and validation unchanged. This is
  decided in one function, tested first.
- **FR-003**: The link MUST be sent to the hub as shared, without rewriting: no removed tracking
  parameters, no expanded short links (`youtu.be/…?si=…`, `on.soundcloud.com/…`).
- **FR-004**: A share to *Sonora* MUST open Start Playback with the link in the field and no source or
  target selected, on top of whatever the app showed, whether the app was closed, in the background
  or in the foreground.
- **FR-005**: Close and Back on a Start Playback opened by a share MUST leave the app's other screens
  as they were; if the app was not running before the share, they return to the app the link came
  from.

**Direct-share targets**

- **FR-006**: The app MUST publish one direct-share target per room and group that is turned on and
  selected for sharing (FR-017), labelled with its name and drawn with the app icon. A turned-off
  room or group MUST NOT be offered, even when it is selected.
- **FR-007**: The app MUST republish the targets when the set it would offer, or a name in it,
  changes, and not on every reading of the hub. It MUST NOT remove or empty the published set
  because the hub could not be read.
- **FR-008**: Each published target MUST identify its room or group so that a share can be mapped
  back to it, with rooms and groups never confused even when they have the same name or id.
- **FR-009**: When no hub address is set, the app MUST publish no direct-share targets; a change of
  hub address MUST replace the targets with the new hub's once it has been read.

**Deciding what a direct share does**

- **FR-010**: On a direct share, the app MUST read the hub's state after the share arrives and decide
  in one function, tested first, between: *start now* (the target exists, is turned on, can play and
  is idle) and *open Start Playback* (anything else), with the link and, when the target still exists
  and can be picked, the target selected.
- **FR-011**: A room is busy when the hub lists any playback on it, whatever its state (starting,
  playing, paused, failed) and whether it was addressed to the room or to a group containing it. A
  group is busy when any of its rooms is busy. This uses the app's existing single rule for "what
  plays on a room".
- **FR-012**: When the state cannot be read (no answer, error, no hub address), the app MUST NOT
  start anything and opens Start Playback prefilled.
- **FR-013**: A start now MUST make the same request as Start Playback does for a link (the link and
  the target only: no name, no volume, no join mode), with the same 30-second limit and the same
  recovery after a timeout or a lost answer.
- **FR-014**: When a start now fails, Start Playback MUST open with the link and the target selected
  and show the message the app shows today for that failure in Start Playback, with Play enabled for
  a retry where Start Playback would enable it.

**Confirming a start: the "Starting…" card**

- **FR-015**: On a start now, Sonora MUST come to the foreground on Rooms, which shows the pending
  start for the target (FR-016a). It does not open Now Playing by itself; the user taps the
  playback's card for that, as for any playback.
- **FR-016**: Every outcome MUST be confirmed by the hub's answer or state, never assumed: the app
  MUST NOT show a link as playing before the hub has returned or reported the playback.
- **FR-016a**: Rooms MUST show a "Starting…" card for the app's own pending start, whatever started
  it (Start Playback, a share to Sonora, a direct share), on the room or group it was sent to, from
  the moment the request is sent until its outcome is known, including MOB-003's recovery after a
  timeout. The card names the target and what is starting: the source's or station's name, or
  "Link" for a link. It has no Stop, Pause, Move or volume control and nothing that looks like
  progress. It is shown alongside any playback cards the target already has. Another client's
  pending start is not shown (hub gap, see Assumptions).
- **FR-016b**: When the start succeeds, the card MUST give way to the playback's own card in the same
  screen update, so that neither both nor neither show. When it fails, the card goes away and the
  failure is reported as it is today for a start from Start Playback (a notice), or as FR-014
  describes for a direct share.
- **FR-016c**: Start Playback opened while a start is pending MUST say what is starting and where
  ("Starting <what> in <target>…") in place of today's bare "Starting…", and keep its choices locked
  and Play disabled until the start has finished, as today.

**Choosing the targets offered**

- **FR-017**: Settings MUST have a "Play from other apps" row under the Hub row, showing how many
  rooms and groups are offered ("6 of 7 rooms and groups offered"), that opens a screen of the same
  name with a Back button (decided 2026-12-18 on the design canvas, after a share icon on the Rooms
  and Groups rows and then a "Sharing" tab were tried and rejected). The screen says that when the
  user shares a link from YouTube, SoundCloud or another app, Sonora offers the rooms and groups
  switched on there, then lists every room and every group, each with a switch. Each switch's
  content description names the room or group and says that it is offered when a link is shared
  from another app. The Rooms and Groups tabs stay as they are. The selection MUST be kept on the
  phone, survive app restarts, and apply to the hub address it was made for.
- **FR-017a**: Every room and group MUST be selected by default, including ones the hub adds later.
  The app sets no cap: Android decides how many to show and ranks them by use (FR-020). The "Play
  from other apps" screen MUST say, once, that Android decides how many the share sheet shows and
  that the ones used most come first. It MUST NOT promise a "More" list: the test phones showed none
  (2026-12-19).
- **FR-018**: A room or group that is selected but turned off MUST keep its switch on, and its row
  MUST say that it is not offered while it is off ("Off · not offered while off"), so the user
  understands why it is missing from the share sheet. The switch can still be changed and is not
  dimmed, since a dimmed switch reads as one that cannot be tapped (decided 2026-12-19).
- **FR-019**: The selection MUST NOT change anything on the hub.

**Ranking**

- **FR-020**: Each use of a direct-share target, and each start from Start Playback opened by a
  share, MUST be reported to Android as a use of that target, so the rooms the user shares to most
  are ranked first in the share sheet.

**Quality**

- **FR-021**: The following MUST be covered by automated tests written first: link extraction
  (FR-002: title then link, several links, trailing punctuation, no link, a link without a scheme,
  empty text); mapping a share target back to a room or group, including unknown and malformed ones
  (FR-008); the start-now decision (FR-010–FR-012: idle room, idle group, room busy on its own, room
  covered by a group, group with one busy member, paused, gone, turned off, not connected, state
  unreadable); which targets are offered (FR-006, FR-017, FR-017a: turned off, deselected, renamed,
  new); and the "Starting…" card (FR-016a–FR-016b: shown from the request, named for a source, a
  station and a link, kept beside a busy target's cards, handed over to the playback's card without
  a gap or a double, removed on failure, kept through timeout recovery).
- **FR-022**: New UI (the "Starting…" card, FR-016a; the "Play from other apps" row and screen, FR-017–FR-018) MUST follow the design canvas, updated first, with the theme's
  colours and type, touch targets of at least 44 dp, text contrast of at least 4.5:1, and content
  descriptions on icon-only controls.
- **FR-023**: Receiving shares and publishing direct-share targets MUST stay in the Android part of
  the app; the link extraction, the target mapping, the start-now decision and the offered set MUST
  be shared code, so an iOS share extension can reuse them later.

### Key Entities

- **Shared text**: what another app sends: often a title and a link, sometimes only a link or only
  words. Turned into a *link* by FR-002.
- **Pending share**: a link and, for a direct share, the room or group it was sent to. Lives until
  it is started or handed to Start Playback; a newer one replaces it.
- **Direct-share target**: a published entry in the share sheet for one room or group: its kind
  (room or group), its hub id, its name. Mirrors the hub; never the source of truth.
- **Share selection**: per hub address, the rooms and groups the user does not want offered;
  everything else is offered, so new ones are selected by default. Kept on the phone.
- **Pending start**: the app's own start that the hub has not answered yet: what is starting (source,
  station or link), the target, and where it came from (Start Playback or a share). At most one at a
  time. Shown on Rooms as the "Starting…" card.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Playing a link from YouTube or SoundCloud in an idle room takes 2 taps from the video
  or track (Share, then the room's target), down from about 7 today (Share, Copy link,
  switch app, open Start Playback, paste, pick room, Play).
- **SC-002**: A direct share to an idle room starts audio as fast as playing the same link from Start
  Playback does: within 5 seconds for the reference SoundCloud track
  (`soundcloud.com/forss/flickermood`).
- **SC-003**: In 10 out of 10 direct shares to a busy room or group, nothing on the hub changes
  until the user taps Play.
- **SC-004**: Every link the YouTube and SoundCloud Android apps share (videos, tracks, playlists,
  short links) reaches the hub byte-for-byte as it appears in the shared text, without the title.
- **SC-005**: After a target is renamed, added, turned off or turned on, the share sheet shows the
  change the next time it is opened after the app has been in the foreground.
- **SC-006**: When the hub is unreachable, no share starts anything and no published target is lost.
- **SC-007**: For every start the app sends, Rooms shows something for the target at all times
  between the request and its outcome: the "Starting…" card until the hub answers, then the
  playback's card or the failure message, never up to 30 seconds of nothing.

## Assumptions

- **Android only.** An iOS Share Extension is a separate item for later. The shared logic is written
  so that it can use it (FR-023).
- **Close after a share that started the app returns to the sharing app**, whether Start Playback
  opened because the target was busy, gone or unreadable, or because a direct start failed
  (FR-005, decided 2026-12-18).
- **The "Play from other apps" row is always shown** (decided 2026-12-18, while analysing the
  tasks). While the app knows no rooms or groups (no hub address, or nothing read yet), the row
  leaves out its count line, and the screen it opens lists nothing.
- **Direct-share targets from Android 10 on** (agreed by the user, 2026-12-18). Below Android 10
  they would need a mechanism that Android 12 and later ignore. On Android 8 and 9 the share sheet
  offers *Sonora* only, and User Story 1 works there; the previous app behaved the same.
- **The targets also appear in the launcher's long-press menu** (agreed by the user, 2026-12-18).
  On Android 12 and older a target cannot be hidden there without leaving the share sheet too.
  Tapping one opens Start Playback with that room or group selected and an empty link.
- **No hub change.** The feature uses only requests the app already makes: reading the hub's state
  and starting a link (MOB-003). The hub supports every link the YouTube and SoundCloud apps share,
  including short ones (confirmed by the user, 2026-10-05).
- **The app's background rule holds.** Targets are republished only while the app is in the
  foreground and reads the hub; a share that arrives while the app is in the background brings it to
  the foreground and reads the hub then.
- **Android's own limit on direct-share targets** decides how many show at once; the app does not
  cap the selection (FR-017a). If Android refuses to publish more than its per-app maximum, the app
  publishes the most recently used ones up to that maximum, so the selection still works.
- **Another client's start cannot be shown as "Starting…"**: the hub's event stream reports a playback
  only once it plays (hub gap listed in AGENTS.md). The card covers only the app's own starts.
- **Ranking** (FR-020) is assumed wanted, since it is free and helps exactly the users with many
  rooms; it was Open question 3 of the backlog item.
- **Busy includes paused and failed playbacks**, because starting a link would replace them too and
  the user should see that first.
- **A muted idle target starts at once**: muting does not stop or replace anything.
- **Back from a share-opened Start Playback** returns to where the user came from, as MOB-003's
  Close and Back do (FR-005).
- **A failed immediate start that has already stopped something** cannot happen here, because only
  idle targets start at once (the hub's "a failed start still stops what it would replace" does not
  apply).
- **Design first.** The "Starting…" card (FR-016a), the "Starting <what> in <target>…" line of Start
  Playback (FR-016c) and the "Play from other apps" row and screen (FR-017–FR-018) need a design
  update on the canvas, reviewed by the user, before implementation (Constitution VI). Start
  Playback opened by a share needs none: it is the existing screen, prefilled.
- **The backlog item "Show a start that is still pending after Start Playback closes"** is delivered
  by this feature (User Story 4) and is closed when it ships.
