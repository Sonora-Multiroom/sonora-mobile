# Backlog index

Every item in `docs/backlog/`, highest priority first. Each one is a proposal, not a requirement (see
the Backlog section of [AGENTS.md](../../AGENTS.md)). When you add, ship or delete an item, update
this list.

| Priority | Meaning |
|---|---|
| **P1** | A crash, data loss or other user-visible fault. Do it next. |
| **P2** | Wrong or confusing behaviour, or something users need now. |
| **P3** | A worthwhile feature or cleanup with no pressure on it. |
| **P4** | Only worth doing once a concrete need appears. |

| Priority | Item | Kind | Effort | Why this priority |
|---|---|---|---|---|
| P2 | [Rooms with several playbacks](rooms-with-several-playbacks.md) | Feature / fix | Medium | Since hub 0.1.21 a room can play several routes. Rooms then shows it on several cards, and the move sheet misnames what will stop. Planned for a feature after MOB-004 (Settings took that number) |
| P2 | [Start Playback: a chosen station is sometimes lost](start-playback-station-lost.md) | Fix | Unknown | After choosing a station on the radio screen, Start Playback came back with no station selected and Play disabled; seen twice, not reproduced on demand. The note holds what was tried, three hypotheses and how to diagnose it next time |
| P2 | [Flaky tests: unsynchronised request recording](flaky-request-recording-tests.md) | Fix (tests) | Small | Two tests record `MockEngine` requests in a plain list from several threads. CI failed twice in eight days (once on `main`, once on a docs pull request) and passed on rerun; a red gate on unrelated changes costs a diagnosis each time |
| P2 | [A rotation can reset screens with unsaved destination fields](rotation-resets-unsaved-destinations.md) | Fix | Small | Change source… and a just-started Now Playing may lose their extra values on rotation, because the restored destination is keyed differently. Found in the MOB-011 design review, not yet seen on a phone |
| P3 | [Share a link to a room](share-link-to-room.md) | Feature | Medium | The old app could do this, so users lost it in the rewrite. Pasting a link into Start Playback (MOB-003) still works, only with more steps. Specified as MOB-011 |
| P3 | [Automate the full app test](automated-full-app-test.md) | Tooling | Medium | A full on-device run takes ~35 min of agent turns and caused test mistakes; Maestro flows with gates could cut it to minutes. Nothing breaks without it |
| P3 | [Shortcuts: one-tap playback](playback-shortcuts.md) | Feature | Medium | Saves the four-tap Start Playback flow for the source/room pairs used every day. Start Playback (MOB-003) does the job today, only with more taps. Needs a design pass first |
| P3 | [Adopt HUB-034: a playback's own volume](adopt-output-volume.md) | API adoption / UX | Medium | A playback with its own volume (music or an announcement) shows the room's volume on its pill, which doesn't change what you hear. Rare until a client (Home Assistant, TTS, the CLI) sends route volumes; UX proposal written, design pass next |
| P3 | [Show a failed start as a line above Play](start-failure-above-play.md) | UX | Small | A failed start is said in a notice that leaves after a few seconds, so it is easy to miss. The radio artboard (MOB-009) draws it as a line above Play; MOB-009 keeps the notice so that stations and links behave alike. Nothing is wrong today, only easy to overlook |
| P3 | [Say when a playback fails](playback-failed-notice.md) | UX | Small | A failed playback just disappears, the same as one someone stopped, so a person does not know whether to start it again. Needs MOB-010's event stream, which carries the reason |
| P3 | [Say why a source from the list could not start](source-start-link-reasons.md) | API adoption / UX | Small | The hub says why it could not resolve a source's link; the app says so for pasted links only |
| P3 | [Show a pending start after Start Playback closes](starting-card-after-close.md) | UX | Small–Medium | Rooms shows nothing for a start whose screen was closed, for up to 30 s, and no other start can be sent meanwhile. The outcome is still reported; needs a design pass. Part of MOB-011, which uses the card to confirm a direct share |
| P4 | [Adopt HUB-040: a chime before a playback](adopt-route-chime.md) | API adoption / UX | Small–Medium | The hub can start a route with a short sound. Nothing breaks without it, and the app ignores the new fields. Needs a design pass to decide whether a per-playback choice is wanted |
| P4 | [Debug and release side by side](debug-app-id-suffix.md) | Tooling | Small | Today a phone holds either the debug or the release build, never both, so trying a release means an uninstall and a lost hub address. Only matters once releases are installed regularly |
