# Changelog

User-facing changes to the Sonora Multiroom mobile app, one entry per feature. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/). Version numbers come from
[gradle.properties](gradle.properties): feature `NNN` ships as `0.N.0-alpha`. Each entry links
the feature's spec folder and pull request. Repository-only changes (documentation, CI, tooling)
are listed under "Development" when they affect contributors.

## [0.12.0-alpha] - Unreleased

Keep a radio station on the hub, so that it is still there after a restart
([spec](specs/012-keep-station/), pull request
[#30](https://github.com/Sonora-Multiroom/sonora-mobile/pull/30)).

### Added

- "Keep station" on Now Playing while a radio station plays. A kept station is in the list of sources
  for everyone in the house.
- "Kept on the hub" in Settings → Sources, where a kept source can be turned off or removed.
- A source that the hub cannot play says why, in Start Playback and in Settings, and cannot be
  started.

### Changed

- A station started from the list of sources now counts for "Recent".

### Fixed

- Sources kept on the hub were listed as coming from its configuration, with no way to remove them.

## [0.11.0-alpha] - Unreleased

Share a link from another app and play it in a room ([spec](specs/011-share-link-to-room/), pull
request to follow).

### Added

- Share a link from YouTube, SoundCloud or any app to Sonora: Start Playback opens with the link
  filled in.
- On Android 10 and later the share sheet also offers your rooms and groups. Pick one and the link
  plays there at once if it is idle; if something plays there, Start Playback opens and says what
  will stop.
- A "Starting…" card on Rooms for every start the hub has not answered yet.
- "Play from other apps" in Settings: choose which rooms and groups the share sheet offers.

## [0.10.1-alpha] - Unreleased

The app says why the hub refused a start or a move ([spec](specs/tiny/play-failure-reason.md),
[#28](https://github.com/Sonora-Multiroom/sonora-mobile/pull/28)).

### Changed

- A link that cannot be played says why: it is incomplete, of a kind the hub can't play, private or
  blocked, or the service is failing and it is worth trying later (hubs from API 0.1.36).
- A start or a move the hub refuses says what happened, for example that a newer command stopped it
  or that the hub can't play to the room (API 0.1.37).
- A move to a room that is full, or that already plays the source, says so.

## [0.10.0-alpha] - Unreleased

The app follows the hub's changes as they happen ([spec](specs/010-hub-event-stream/),
[#27](https://github.com/Sonora-Multiroom/sonora-mobile/pull/27)).

### Changed

- What changes elsewhere (another phone, the hub itself, a playback ending) shows at once, on hubs
  that offer live updates (API 0.1.38). Older hubs work as before.
- While nothing happens, the phone no longer asks the hub for its state every few seconds.
- A hub that goes silent without closing the connection is reported after up to 10 seconds.
- On a hub with live updates, a playback started from somewhere else appears once it plays, without
  a "Starting…" card first.
- "Move to room…" names, for a room with several playbacks, the one that started first.

## [0.9.0-alpha] - Unreleased

Find and play radio stations ([spec](specs/009-radio-stations/), pull request to follow).

### Added

- "Find a radio station" in Start Playback, on hubs that offer the radio extension: search the
  station catalogue by name, narrow it by country, tag and language, order it by votes, trend or
  name, and choose a station to play in a room like any other source. Nothing shows on a hub
  without radio.
- Your last ten stations ("Recent"), kept on the phone: a station counts after it has played for
  30 seconds. The three newest are listed in Start Playback.
- A playing station is shown as a live radio stream ("Radio · Live stream") on Rooms, Now Playing and in Settings.
- Plain messages when the station catalogue isn't answering (with Retry), when nothing matches and
  when radio is no longer available on the hub.

## [0.8.1-alpha] - Unreleased

"Change source…" only for replacing playbacks
([tinyspec](specs/tiny/change-source-replace-only.md), pull request to follow).

### Changed

- Now Playing no longer offers "Change source…" for an announcement or a playback mixed in with
  others: changing it would have left the announcement playing, or stopped the room's main
  playback too.

## [0.8.0-alpha] - Unreleased

Change what plays from Now Playing ([spec](specs/008-change-source-now-playing/), pull request to
follow).

### Added

- "Change source…" on Now Playing opens Start Playback for that room or group, with no target
  picker, and replaces what plays there. Back from the new Now Playing leads to Rooms. The old
  playback keeps playing until Play is tapped, and closing the screen leaves it untouched.

### Changed

- Play is disabled when the chosen source already plays on the chosen room or group, wherever
  Start Playback was opened from.

## [0.7.0-alpha] - Unreleased

Scrolling long source names ([spec](specs/007-marquee-source-names/), pull request to follow).

### Changed

- A source name too long for its line scrolls by itself: on the Rooms card when it is longer than
  one line, and on the Now Playing title when it is longer than two. It stands still, ending in
  "…", while the app cannot reach the hub and when the phone's animations are off. Names that fit
  look as before.

## [0.6.0-alpha] - Unreleased

Rooms a playback is really on, and plain refusal messages
([spec](specs/006-route-outputs-refusals/), pull request to follow).
Since hub API 0.1.22 the hub says which rooms each playback plays on; the app now follows it.

### Fixed

- A room turned off while its group plays is no longer shown as playing: Rooms, Now Playing, the
  Move sheet, Start Playback and Settings show the playback only in the rooms it is on, with no
  volume pill and no "stops" note for the room that left it.

### Changed

- When the hub refuses to start or move a playback because a room, group or source is turned off,
  the message names it ("Kitchen is turned off", "All rooms in Downstairs are turned off") and the
  lists refresh at once, instead of "Couldn't start playback".
- A move made while a room is rejoining its group's playback is retried once after a second, so
  it usually just works; if the room is still rejoining, the message asks you to try again in a
  moment.
- In the Move sheet, a "<room> only" row reads "Nothing stops" when no other room would stop.

## [0.5.0-alpha] - Unreleased

Confirm before turning off a playing source ([spec](specs/005-source-off-confirm/),
[#11](https://github.com/Sonora-Multiroom/sonora-mobile/pull/11)).
Since hub API 0.1.25 turning a source off stops everything playing from it; the app now says so.

### Changed

- Turning off a configured source that is playing (or paused) now asks first, as rooms and groups
  do: "Turn off Radio Paradise?" names every room and group where it plays. Idle sources still
  turn off in one tap.
- On Settings → Sources, a configured source that is playing reads "Playing in <rooms and
  groups>" in amber instead of its kind line, so you can see which switches will ask.

### Removed

- The message "<source> is off. What's playing from it keeps playing.", which was no longer true.

## [0.4.0-alpha] - 2026-10-05

Settings tabs and sources ([spec](specs/004-settings-sources/),
[#8](https://github.com/Sonora-Multiroom/sonora-mobile/pull/8)).
Settings becomes the place to manage the hub.

### Added

- Settings shows a Hub row (connection status and address) above four tabs: Rooms, Groups,
  Sources and Extensions. Settings reopens on the last tab used. The bottom bar's Sources item
  opens Settings on the Sources tab.
- Rooms, groups and configured sources each have an on/off switch. If a room or group is playing
  when you turn it off, the app asks first and names what will stop and where. Idle rooms and
  groups, and all sources, switch at once. Turning off a playing source tells you it keeps
  playing. A change keeps going after you leave the screen, and if it fails the error appears on
  Rooms.
- Each row shows its state. Rooms show "Playing · <source>", "In <groups>" or "Off", groups list
  their members, and sources show their kind and address.
- Sources added from apps (played links, DLNA) are listed newest first with the time they were
  added ("Added today 14:30"). Sources the hub removes on its own are marked "removed when it
  stops". Each has a Remove button, and removing a source in use asks first.
- The hub address sheet can test an address before it is saved, showing "Hub found · N rooms" or
  "Can't reach the hub at this address". Only Save stores the address; Close discards it.
- The Extensions tab lists the hub's extensions with their status and connection. It is
  read-only.
- While the hub is unreachable, Settings keeps showing the last lists under a stale banner, with
  the controls disabled.

### Known issues

- When a group is turned off, its confirmation dialog says playback will stop, but it keeps
  playing. Stopping the playback needs a hub change. Until then, Stop on Rooms ends it. Turning a
  room off is not affected.

## [0.3.0-alpha] - 2026-10-04

Start Playback ([spec](specs/003-start-playback/),
[#7](https://github.com/Sonora-Multiroom/sonora-mobile/pull/7)).
The app can now start playback, not just control it.

### Added

- Start Playback opens from Rooms' "Play something", or from an idle room's
  "Play something in <room>" with that room already selected. You can play a pasted link
  (SoundCloud, YouTube or a stream) or an enabled source, listed A to Z, on a room or a group.
- Links typed without a scheme get `https://` added. An invalid link shows "Enter a web address".
- Targets show their state: Idle, Playing, In <group>, Turned off or Not connected.
- Before you press Play, the screen says what will happen:
  - "<source> will stop in <target>"
  - "<source> is already playing in <target>" (Play then opens that playback)
  - "Won't play in <room> (turned off)"
  - a note when the target is muted
- Play shows "Starting…" and locks the selection. When playback starts, Now Playing replaces the
  screen, so Back returns to where you opened it. If it fails, your selection stays and the error
  is explained in plain language.
- A start keeps going after you close the screen, and if it fails the error appears on Rooms.
  Before reporting a failure after a timeout or a lost answer, the app checks whether the
  playback started anyway.

### Changed

- Rooms shows "Play something" even when every room is busy.
- Requires hub API 0.1.21, which adds join modes and the reason a start is refused.

## [0.2.0-alpha] - 2026-10-04

Now Playing and Move to room ([spec](specs/002-now-playing-move-to-room/),
[#3](https://github.com/Sonora-Multiroom/sonora-mobile/pull/3)).

### Added

- Tapping a playing room opens Now Playing, which shows:
  - the source with its kind and address
  - the status, and the target with its member rooms
  - Pause/Resume (only when the source can be paused) and Stop
  - volume and mute for the target and for each group member
- Live streams carry a "Live stream" badge and the line "Live streams can't be paused". The
  volume controls freeze while master mute is on.
- "Move to room…" opens a sheet listing every room and group, each with what the move would
  stop. Rooms and groups that are off or not connected are dimmed, and the action is hidden while
  playback is paused. After a move, Now Playing follows the playback to its new room or group.
- If the playback ends somewhere else, the app returns to Rooms with
  "Playback on <target> ended".
- The Settings footer shows the CI build number and commit.

### Changed

- A volume change you are making carries over when you switch tabs.
- Debug builds from CI install over each other without uninstalling first.

## [0.1.0-alpha] - 2026-10-03

Rooms screen foundation ([spec](specs/001-rooms-screen-foundation/),
[#1](https://github.com/Sonora-Multiroom/sonora-mobile/pull/1)).
The first release: an Android app that shows and controls what plays in every room through the
hub's REST API v2.

### Added

- Rooms has a card for each room or group that is playing, with:
  - a volume pill (a group's pill keeps the balance between its rooms)
  - Stop, and Pause/Resume when the source can be paused
  - a "Live stream" status for live streams
- Below the cards, Rooms lists the Idle and Off rooms, and has a master mute.
- Rooms refreshes every 2.5 seconds while the app is in the foreground. When the hub is
  unreachable, the last state stays on screen with its controls disabled.
- Settings has the hub address, saved on the device, and a footer with the app version.
- A bottom navigation bar. Now Playing, Start Playback and Sources are placeholders.

[0.4.0-alpha]: https://github.com/Sonora-Multiroom/sonora-mobile/pull/8
[0.3.0-alpha]: https://github.com/Sonora-Multiroom/sonora-mobile/pull/7
[0.2.0-alpha]: https://github.com/Sonora-Multiroom/sonora-mobile/pull/3
[0.1.0-alpha]: https://github.com/Sonora-Multiroom/sonora-mobile/pull/1
