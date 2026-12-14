# Feature Specification: Follow the Hub's Changes as They Happen

**Feature Branch**: `010-hub-event-stream`

**Created**: 2026-12-13

**Status**: Draft

**Input**: Backlog item "Follow the hub's event stream instead of polling"
(MOB-010; adopts HUB-046, API 0.1.38)

## Overview

Today the app asks the hub for everything about every 2.5 seconds while a screen is visible. A change
made by someone else shows up to 2.5 seconds late, and the phone keeps using its radio although the
house is usually quiet. Since API 0.1.38 the hub can report each change as it happens. The app takes
those reports while it is in the foreground, and keeps the periodic refresh only for a hub that cannot
offer them.

The screens look and behave as before. What changes is how soon they show the truth and how much the
app asks for it.

"Live updates" below means the hub's change reports arriving over one connection that stays open.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Changes made elsewhere show at once (Priority: P1)

Someone else in the house starts, stops or moves a playback, or turns a room up, from another phone, a
computer or a voice assistant. The person holding this phone sees it on the screen they are on, without
touching anything and without a noticeable delay.

**Why this priority**: It is the benefit the person can see, and it removes the constant asking that
wakes the phone's radio.

**Independent Test**: Keep the app open on Rooms and make changes on the hub from a computer. Each one
shows within a second. Then leave the house quiet and check on the hub that the app asks for nothing.

**Acceptance Scenarios**:

1. **Given** Rooms is open, **When** another client starts a playback in an idle room, **Then** the
   room's card appears within 1 second of its audio starting.
2. **Given** Now Playing shows a playback, **When** another client pauses it, **Then** the screen shows
   it paused within 1 second.
3. **Given** Now Playing shows a playback, **When** that playback ends elsewhere, **Then** the app
   returns to Rooms, as it does today.
4. **Given** Rooms shows a group card, **When** another client changes the volume of one member room,
   **Then** the group pill shows the new loudest value.
5. **Given** the user is dragging a volume pill, **When** another client changes the same volume,
   **Then** the pill follows the finger until the drag ends.
6. **Given** nothing changes on the hub, **When** a screen stays open for 10 minutes, **Then** the app
   makes no further requests for the hub's state, apart from one reading when a radio station reaches
   its 30 seconds (FR-009).
7. **Given** Settings is open, **When** another client turns a room, group or source on or off, adds a
   runtime source or removes one, **Then** the list shows it within 1 second.

---

### User Story 2 - The picture is right after every interruption (Priority: P2)

The phone sleeps, leaves the Wi-Fi and comes back, or the hub restarts. The hub does not repeat what
the app missed, so the app reads the whole state again each time it reconnects. While it cannot reach
the hub it says so, as it does today.

**Why this priority**: Live updates without this would leave the screen quietly wrong, which is worse
than the slow refresh of today.

**Independent Test**: Change the hub's state while the app is in the background, during a Wi-Fi drop
and across a hub restart, and check that the screen matches the hub after each.

**Acceptance Scenarios**:

1. **Given** the app is in the background, **When** another client changes the hub and the user returns
   to the app, **Then** the screen shows the current state within 2 seconds.
2. **Given** the app is in the background, **When** the hub changes, **Then** the app holds no
   connection to the hub and makes no requests.
3. **Given** playbacks are shown, **When** the hub restarts, **Then** the app shows that it cannot reach
   the hub, then shows the restarted hub's state with no leftover playbacks, without any action by the
   user.
4. **Given** a screen is open, **When** the hub goes silent without closing the connection (power cut,
   network drop), **Then** the stale state appears with its controls disabled within
   10 seconds.
5. **Given** the app shows that the hub is unreachable, **When** the hub answers again, **Then** live
   data is back within 6 seconds.
6. **Given** a change happens while the app is still reading the whole state after connecting, **When**
   the reading finishes, **Then** that change is shown too.
7. **Given** only the live-updates connection drops and the hub still answers, **When** the app
   reconnects, **Then** no "can't reach the hub" state appears.

---

### User Story 3 - A hub without live updates works as before (Priority: P3)

The hub is older than API 0.1.38, has live updates switched off, or is already serving as many clients
as it allows. The app falls back to the periodic refresh. The person sees no error and no difference
from today.

**Why this priority**: It keeps the app usable on every hub it works with today. It is mostly the
behaviour that already exists.

**Independent Test**: Point the app at a hub without the event stream, and at a hub whose live-update
places are all taken, and run the Rooms, Now Playing and Settings checks.

**Acceptance Scenarios**:

1. **Given** a hub that has no live updates, **When** the app connects, **Then** it refreshes about
   every 2.5 seconds and shows no error.
2. **Given** all the hub's live-update places are taken, **When** the app connects, **Then** it
   refreshes periodically and asks for live updates again after the delay the hub names (30 seconds
   today), taking them when a place is free.
3. **Given** the app is using the periodic refresh, **When** the user leaves and returns to the app or
   saves another hub address, **Then** the app tries live updates again.

---

### Edge Cases

- **A report the app does not know** (a newer hub adds a kind of change or a reason): ignored.
- **A removal of something the app does not hold**: ignored.
- **A report about something the app does not hold yet**: it is added.
- **A report the app cannot read or cannot apply**: the app reads the whole state again rather than show
  a picture that may be wrong.
- **The whole-state reading fails right after connecting**: treated as not connected; the app retries.
- **A playback someone else is still starting**: the hub reports it only once it plays (a hub gap), so
  no "Starting…" card shows for it, and a room whose playback it replaces may read idle meanwhile. A
  hub without live updates shows "Starting…" as today.
- **A command that changes nothing** (stop an already stopped playback, set the current volume): the hub
  reports nothing, so the control still settles from the hub's answer and the following read.
- **A volume changing continuously elsewhere**: the pill moves with it, up to about 5 times a second.
- **The hub address changes**: the old connection closes, and nothing from the old hub is shown after.
- **The phone reconnects while the hub still counts its old connection**: the new one replaces the old
  one, so one phone never takes two places.
- **The app is restored from a backup onto a second phone**: each phone identifies itself separately, so
  they do not take the connection from each other.
- **A playback fails and the hub removes it**: its card disappears, as with the periodic refresh today.
- **The hub answers but its reports never arrive** (something on the way holds them back): the app
  refreshes periodically, as with a hub without live updates.

## Requirements *(mandatory)*

### Functional Requirements

**Live updates**

- **FR-001**: While a screen that shows hub state is visible, the app MUST take live updates from the
  hub and apply each change to what every screen shows.
- **FR-002**: On every connection and reconnection, the app MUST start live updates first and then read
  the whole state, applying the changes that arrived during the reading afterwards. Nothing missed
  while disconnected may stay on screen.
- **FR-003**: Changes to rooms, groups, sources, playbacks and master mute MUST be applied. Each MUST
  give the same result on screen as reading the same item in a full refresh.
- **FR-004**: Reports of unknown kinds, unknown reasons, removals of items the app does not hold, and
  the ducking state of a room (which the app does not show) MUST be ignored without error.
- **FR-005**: While live updates work, the app MUST NOT refresh the whole state periodically.
- **FR-006**: The app MUST still read the whole state from the hub where an action waits for a
  confirmed, newer state, as today, so no control waits for a report that will not come.
- **FR-007**: While the user drags a volume pill, the local value MUST keep winning over live updates
  until the interaction ends.
- **FR-019**: Where a room carries several playbacks, Rooms and Now Playing MUST show the one that
  started first, whether the app learnt it from a report or from a full reading.

**What the periodic refresh did besides showing changes**

- **FR-008**: While the Extensions tab is open, extension states MUST stay as current as today (the hub
  does not report them), and they MUST be read again when Start Playback opens and after an
  outage.
- **FR-009**: A radio station that has played for 30 seconds MUST still become "recent" when nothing
  else changes on the hub (MOB-009).
- **FR-010**: Every behaviour that today completes on a following refresh (a removal disappearing from
  Settings, Now Playing returning to Rooms, a volume pill settling on the hub's value) MUST still
  complete without waiting for an unrelated change.

**Connection**

- **FR-011**: When no screen is visible, the app MUST close the live-updates connection and make no
  requests. On return it MUST reconnect at once.
- **FR-012**: The app MUST treat a hub that sends nothing at all for two of its keep-alive intervals
  (10 seconds) as lost, and MUST show the unreachable state then, without first sending a request to
  check.
- **FR-013**: After a connection ends, the app MUST reconnect by itself, spacing attempts out while the
  hub stays away but never so far that recovery takes more than 6 seconds.
- **FR-014**: The unreachable state MUST mean the hub does not answer. A dropped live-updates connection
  alone MUST NOT show it.
- **FR-015**: The app MUST identify itself to the hub with a random identifier created once per
  installation, so that its reconnection replaces its own old connection. The identifier MUST NOT be
  derived from the person or the device, and MUST NOT move to another phone with a backup.
- **FR-016**: When the hub has no live updates, the app MUST fall back to refreshing about every 2.5
  seconds with today's behaviour, and MUST try live updates again on the next return to the app, address
  change or recovery from an outage.
- **FR-017**: When the hub refuses live updates for now (all places taken, or it is stopping), the app
  MUST refresh periodically and try again after the delay the hub names, or 30 seconds when it names
  none.
- **FR-018**: The app MUST NOT show the person any message about which way it is being updated.

### Key Entities

- **Change report**: one thing that changed on the hub (a room, group, source, playback or master mute),
  with its new state, or the fact that a source or playback was removed.
- **Hub run**: one period between hub restarts. Playbacks do not survive into the next run.
- **Client identifier**: the random name this installation gives itself when it asks for live updates.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: With live updates, a change made by another client appears on the open screen within
  1 second in at least 95% of tries on a healthy home network.
- **SC-002**: With nothing changing and a screen open for 10 minutes (Extensions tab excepted), the app
  makes no requests for the hub's state after the first reading, apart from one when a radio station
  reaches its 30 seconds (FR-009).
- **SC-003**: After each of a return to the app, a Wi-Fi drop and a hub restart, the screen matches the
  hub in every room, group, source and playback, with nothing left over.
- **SC-004**: With the hub switched off, the app stays responsive, shows the unreachable state within
  10 seconds, and shows live data within 6 seconds of the hub coming back.
- **SC-005**: With a hub that offers no live updates, the timings promised by earlier features still
  hold (changes by others within 3 seconds).
- **SC-006**: While the app is in the background it makes no requests and holds no connection to the hub.
- **SC-007**: The installable Android app builds and all automated checks of how change reports turn
  into screen state, and of the connection and fallback rules, pass.

## Assumptions

- **A silently lost hub shows after up to 10 seconds** (decided 2026-12-13), against 6 seconds with the
  periodic refresh. The app relies on the hub's keep-alive and sends no extra check. A hub that closes
  the connection or refuses it shows at once.
- **Screens do not change.** No new screen, control or message, so no design update is needed.
- **Telling the person that a playback failed** is out of scope. It is a separate backlog item,
  [playback-failed-notice](../../docs/backlog/playback-failed-notice.md).
- **Correction, 2026-12-14 (on-device run)**: Rooms has always shown a card for each playback, not one
  per room, so FR-019 governs only where one playback stands for a room, such as the move sheet's notes.
- **Which playback a room shows** (decided 2026-12-13): still one per room, the one that started
  first, so an announcement or a second source does not take the card. The hub's main-playback notion
  is not reported and not used (see
  [rooms-with-several-playbacks](../../docs/backlog/rooms-with-several-playbacks.md)).
- **Extension states** keep today's timing while the Extensions tab is open. The backlog item proposed
  reading them only when a screen opens, which would have made that tab stop updating.
- **Changes the hub cannot make while running** (rooms or groups added or removed in its configuration)
  arrive with the restart that applies them, so the reading after reconnecting covers them.
- **Other additions in API 0.1.35–0.1.37** (reasons for a refused play or move) are a separate item,
  [play-failure-reason](../../docs/backlog/play-failure-reason.md).

## Dependencies

- **HUB-046 (API 0.1.38)**: the hub's live updates
  ([multiroom-ai pull request 25](https://github.com/tiger-seo/multiroom-ai/pull/25), still open on
  2026-12-13). The home hub already reports API 0.1.38 and lists the event stream (read 2026-12-13).
- **The API contract in this repository** is at 0.1.38, with its entry in `docs/hub-api-history.md`
  (done 2026-12-13).
- **Constitution amendment** (done 2026-12-13, version 1.7.0): Principle V required polling because
  "the hub has no push channel". It was amended, and AGENTS.md ("Hub gaps") with it.
- **Earlier requirements this replaces** when live updates are available: feature 001's periodic refresh
  (its FR-005) and its 6-second promise for a silently lost hub (its SC-005, subject to FR-012 here).
- **Full app test**: `docs/testing/full-app-test.md` must cover this feature before its pull request.
