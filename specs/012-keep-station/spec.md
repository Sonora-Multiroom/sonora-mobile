# Feature Specification: Keep a Station, and Show Kept Sources as Such

**Feature Branch**: `012-keep-station`

**Created**: 2026-12-27

**Status**: Draft

**Input**: User description: the backlog item "keep a station": the hub can keep a source across
restarts and says when one cannot play (HUB-041, API 0.1.35). The app should show kept sources as
such, let the user keep the station that is playing, and show a source that cannot play before the
user tries to start it.

## Clarifications

### Session 2026-12-27

- Q: From where can a station be kept? → A: From Now Playing only, so only a station that is
  playing. The radio screen gets no keep action.
- Q: What can be kept? → A: Radio stations only. A played link or stream gets no keep action.
- Q: Does a station started from "Pick a source" count for "Recent"? → A: Yes. "Recent" is what was
  listened to from this phone, however it was started.

## Background

A **source** is something the hub can play. Until HUB-041 it was either written in the hub's
configuration, or added while the hub ran (a played link, a played radio station) and lost at a
restart. Now there is a third sort: a **kept** source, which the hub saves itself and which survives
a restart. A source added while the hub runs can be turned into a kept one without stopping what
plays. The hub also says whether it can play each source now, for example not while the radio
extension that a kept station needs is not running.

The app uses none of this yet. Read on the production hub on 2026-12-27:

- Two radio stations are kept there, both by another client.
- The hub still describes a kept source in the old two-way field as a configured one, and the app
  reads only that field. So Settings lists both under "From configuration", where there is no remove
  action. A kept source cannot be removed from the phone today, and it is not from the
  configuration.

"Station" below means a radio station as in the radio screen (MOB-009). "Run-time source" means one
added while the hub runs and not kept.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - See kept sources as kept, and remove them (Priority: P1)

Someone in the house kept a station from another app. I open Settings, Sources, and see it listed as
kept on the hub, apart from the sources of the hub's configuration. I can turn it off, or remove it.

**Why this priority**: it corrects what the app says today about two sources in production, and
keeping a station from the phone (story 2) must not be offered before there is a way to undo it.

**Independent Test**: keep a station with another client, open Settings → Sources: it is listed as
kept, with a remove action. Remove it: it leaves the hub's list.

**Acceptance Scenarios**:

1. **Given** the hub has configured, kept and run-time sources, **When** the Sources tab is shown,
   **Then** each is listed once, in its own section: "From configuration", "Kept on the hub",
   "Added from apps".
2. **Given** no source is kept, **When** the Sources tab is shown, **Then** there is no "Kept on the
   hub" section.
3. **Given** a kept source that no playback uses, **When** the user taps remove, **Then** the app
   asks to confirm; **and When** they confirm, **Then** the source is removed from the hub.
4. **Given** a kept source that plays in Kitchen, **When** the user taps remove, **Then** the
   question names Kitchen and says that playback stops there.
5. **Given** a kept source, **When** the user turns it off or on, **Then** it behaves as a
   configured source does, including the question when it is in use.
6. **Given** another client keeps or removes a source while the tab is open, **Then** the row moves
   or disappears without any action from the user.

---

### User Story 2 - Keep the station that is playing (Priority: P2)

I found a station I like and it plays in the Kitchen. On Now Playing I keep it. From then on it is in
the list of sources for every phone and client in the house, also after the hub restarts.

**Why this priority**: it is the reason for the feature. It comes second only because story 1 has to
exist for a kept station to be seen and removed.

**Independent Test**: play a station from the radio screen, keep it on Now Playing and stop it within
30 seconds: it is still in Start Playback's source list and under "Kept on the hub". (After 30 seconds
it is under "Recent", and Start Playback lists it there instead.)

**Acceptance Scenarios**:

1. **Given** a run-time station plays and no configured or kept source carries it, **When** the user
   opens Now Playing, **Then** a "Keep station" action is offered on the art panel.
2. **Given** that action, **When** the user taps it, **Then** the playback goes on uninterrupted and,
   once the hub confirms, Now Playing shows "Kept" and offers the action no more.
3. **Given** the station is already kept, under this playback's source or another one for the same
   station (on or off), **When** Now Playing is shown, **Then** it says the station is kept and
   offers no action.
4. **Given** a kept station, **When** its playback stops, **Then** the source stays on the hub.
5. **Given** the hub keeps as many sources as it can, **When** the user taps the action, **Then** the
   app says the hub has no room for more, and that one can be removed in Settings.
6. **Given** the playback ends before the request arrives, **When** the hub answers that the source
   is gone, **Then** the app says the station could not be kept.
7. **Given** the hub cannot be reached or cannot save the source, **When** the user taps the action,
   **Then** the app says the station could not be kept, the action stays available, and nothing is
   retried by itself.
8. **Given** a playing source that is not a run-time station (configured, line-in, file, stream,
   played link), **When** Now Playing is shown, **Then** there is no keep action.
9. **Given** a station source chosen under "Pick a source", **When** it has played for 30 seconds,
   **Then** the station is first under "Recent".

---

### User Story 3 - See that a source cannot play before trying (Priority: P3)

The radio extension is turned off on the hub. When I open the list of sources, a kept station is
shown as not playable, with a short reason, and I cannot choose it. Today it looks like any other and
I learn it only from a refused start.

**Why this priority**: it needs a fault on the hub to occur, and the refusal already has its own
message, so little is lost meanwhile.

**Independent Test**: with a kept station, turn the radio extension off in the hub's configuration and
restart the hub; then open Start Playback and Settings → Sources.

**Acceptance Scenarios**:

1. **Given** a turned-on source the hub cannot play, **When** Start Playback lists sources, **Then**
   it is shown dimmed with a reason, cannot be selected, and is announced as disabled.
2. **Given** the same source, **When** the Sources tab is shown, **Then** its row carries the same
   reason, and turning it off or removing it still works.
3. **Given** the selected source becomes unplayable while Start Playback is open, **Then** Play is
   disabled and the reason is shown.
4. **Given** the source becomes playable again, **Then** it can be selected without reopening the
   screen.

---

### Edge Cases

- A hub older than HUB-041 says nothing about kept or playable sources: the app behaves as today, and
  offers no keep action.
- The hub reports an origin the app does not know: the source is listed with the configured ones,
  with no remove and no keep action.
- Two clients keep the same station at the same moment: it may end up kept twice. Both rows are
  listed and either can be removed.
- A kept station is also among the "Recent" rows of Start Playback: it is shown once, as today for a
  playing station. Removing the kept source leaves it under "Recent".
- The station's name is longer than the 64 characters the hub accepts for a kept source: the hub
  refuses, and the app says the station could not be kept. The names the hub gives to stations started
  from the app always fit; only another client can set a longer one.
- The hub's answer to the keep request is lost or late (the hub may take longer to save than the app
  waits): the station may be kept all the same. The app looks at the hub's state before it says
  anything, and shows "Kept" if it is.
- The keep request is still running and the user leaves Now Playing: the request finishes, and a
  failure is still said.
- The hub lists a station source it cannot play because radio is not running: it can then play no
  station, so Start Playback leaves out its radio part ("Find a radio station" and "Recent"), whatever
  the radio extension reports. The station sources are listed with the reason, none hidden as shown
  twice.
- A kept source is removed while Start Playback has it selected: as for any source that disappears.
- A configured station address may end in a label (`…#djfm` on the production hub). It is the same
  station as the one the radio screen gives without the label, also under "Recent" and where Start
  Playback leaves out a station it already shows.
- A configured source already carries the playing station: there is no keep action, because the
  station is already in everyone's list.
- A station source started from the list reaches "Recent" with its name only; the country and
  quality that a search result shows are not known for it. If the station is already under "Recent",
  it moves to the top and keeps the details it has there.
- Start Playback shows only the latest three of "Recent". A station source among them is listed there
  and not in the source list, as for a playing station today; when newer ones push it out, it is back
  in the source list. This holds for configured station sources too.

## Requirements *(mandatory)*

### Functional Requirements

**Listing**

- **FR-001**: The app MUST tell configured, kept and run-time sources apart, and MUST NOT describe a
  kept source as configured.
- **FR-002**: The Sources tab MUST list kept sources in their own section, "Kept on the hub", each
  with its kind, name, on/off switch and remove action. The section MUST be absent when there is
  none.
- **FR-003**: Removing a kept source MUST always ask first, because it is removed for everyone in the
  house. When it plays, the question MUST name where playback will stop.
- **FR-004**: Configured sources MUST still offer no removal. Run-time sources MUST behave as today,
  except that they show the reason of FR-013.

**Keeping**

- **FR-005**: Now Playing MUST offer "Keep station" while the playing source is a run-time
  station, no configured or kept source carries that station, and the hub can keep sources. This does
  not depend on the playback's state (starting, playing, failed). No other screen offers keeping.
- **FR-006**: Keeping MUST NOT stop, restart or otherwise change the playback.
- **FR-007**: A station is already kept when a kept source, on or off, carries the same station. The
  app MUST then say that it is kept and MUST NOT offer to keep it again. A station is told by the
  identifier in its address; a label after `#` does not count.
- **FR-008**: The app MUST say that a station is kept only once the hub's state shows it.
- **FR-009**: While the request runs, the action MUST be disabled.
- **FR-010**: A failure MUST be said in plain words: no room for more sources; otherwise, the station
  could not be kept. When no answer arrives, the app MUST read the hub's state first and say a failure
  only if the station is not kept there, or if the state cannot be read either. No request is retried by itself.
- **FR-011**: Keeping MUST be offered for radio stations only.

**Recent**

- **FR-012**: A station source started from a source list ("Pick a source", "Change source…") MUST
  count for "Recent" by the same rule as a station started from the radio screen.

**Playability**

- **FR-013**: A source the hub cannot play MUST be shown as such in Start Playback's source list
  (also for "Change source…") and on the Sources tab, with a reason in the app's own words: that
  radio is not running on the hub for a station, and that the hub cannot play it now otherwise. The
  hub's own text MUST NOT be shown.
- **FR-014**: Start Playback MUST NOT send a start for a source shown as unplayable.

### Key Entities

- **Source**: something the hub can play. Has a name, an address, an on/off state, an origin
  (configured, kept, run-time) and whether the hub can play it now.
- **Station**: a radio station, identified by the identifier in its station address. Several sources
  may carry the same station.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: A user keeps the playing station with one tap from Now Playing, and playback is not
  interrupted.
- **SC-002**: A kept station can be started again after a hub restart, with no search, in the same
  number of taps as any configured source.
- **SC-003**: No source the hub keeps is shown as coming from the configuration.
- **SC-004**: Every kept source can be removed from the phone.
- **SC-005**: For a source the hub cannot play, the user sees so before tapping Play.

## Assumptions

- Keeping has no separate undo on Now Playing: the hub can only remove a kept source, which also
  stops its playback, so removal stays in Settings.
- A kept source keeps its name. Renaming, station icons and ordering other than A→Z are out of scope.
- A kept source is drawn by its address, as a configured one (a station as "Radio", an `http` one as
  "Stream").
- Kept sources are shared by everyone using the hub; the app stores nothing about them on the phone.
- "Recent" stays radio-only: other sources started from the list are not recorded.
- The design is on the canvas and in `design/screens/`: `NowPlayingKeep` (a chip in the art panel's
  bottom right corner, level with "Live stream": outlined in the accent colour while it can be
  tapped, a plain "Kept" label afterwards; announced as "Keep this station"; both failure messages),
  `SettingsKept` (the "Kept on the hub" section, an
  unplayable row, the removal question) and `StartPlaybackUnplayable`.
- The artboard draws the failure notice light on dark. The app shows it in the notice it already uses for
  every other failure on Now Playing.
- Turning a source on or off and removing one wait as long for the hub's answer as keeping does, because
  for a kept source the hub saves those changes in the same way.
- The hub decides once per run whether a kept source can play, so this changes only with a hub restart.
  The app then reconnects and reads the whole state again, which is how an open screen learns of it.
- One-tap shortcuts that point at a kept station remain a separate backlog item.

## Dependencies

- Hub API 0.1.35 or later (the app's contract copy is at 0.1.38). No hub change is needed.
- Radio stations need the radio extension (MOB-009).
