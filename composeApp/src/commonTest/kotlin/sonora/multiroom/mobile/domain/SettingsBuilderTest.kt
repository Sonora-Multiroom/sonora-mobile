package sonora.multiroom.mobile.domain

import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsBuilderTest {
    private val now = Instant.parse("2026-10-04T12:00:00Z")
    private val zone = TimeZone.UTC

    private fun build(s: HubSnapshot) = SettingsBuilder.build(s, now, zone)

    private fun statusOf(s: HubSnapshot, id: String = "a") = build(s).rooms.first { it.id == id }.status

    private val radio = source("radio", "Radio Paradise")
    private val jazz = source("jazz", "Jazz FM")

    // ---- Room status (FR-009) ---------------------------------------------------------------

    @Test
    fun offWhenNotEnabled() =
        assertEquals(RoomStatus.Off, statusOf(snapshot(rooms = listOf(room("a", enabled = false)))))

    @Test
    fun notConnectedWhenUnavailable() =
        assertEquals(RoomStatus.NotConnected, statusOf(snapshot(rooms = listOf(room("a", available = false)))))

    @Test
    fun offWinsOverNotConnected() =
        assertEquals(RoomStatus.Off, statusOf(snapshot(rooms = listOf(room("a", enabled = false, available = false)))))

    @Test
    fun playingOnItsOwnRoute() {
        val s = snapshot(listOf(room("a")), routes = listOf(route("r", "radio", Target.Room("a"))), sources = listOf(radio))
        assertEquals(RoomStatus.Playing(listOf("Radio Paradise")), statusOf(s))
    }

    @Test
    fun playingThroughAGroupRoute() {
        val s = snapshot(
            rooms = listOf(room("a"), room("b")),
            groups = listOf(group("g", "Downstairs", listOf("a", "b"))),
            routes = listOf(route("r", "radio", Target.Group("g"))),
            sources = listOf(radio),
        )
        assertEquals(RoomStatus.Playing(listOf("Radio Paradise")), statusOf(s))
    }

    @Test
    fun ownAndGroupRoutesWithDifferentSourcesListBothInHubOrder() {
        val s = snapshot(
            rooms = listOf(room("a")),
            groups = listOf(group("g", members = listOf("a"))),
            routes = listOf(route("r1", "jazz", Target.Group("g")), route("r2", "radio", Target.Room("a"))),
            sources = listOf(radio, jazz),
        )
        assertEquals(RoomStatus.Playing(listOf("Jazz FM", "Radio Paradise")), statusOf(s))
    }

    @Test
    fun theSameSourceTwiceIsListedOnce() {
        val s = snapshot(
            rooms = listOf(room("a")),
            groups = listOf(group("g", members = listOf("a"))),
            routes = listOf(route("r1", "radio", Target.Group("g")), route("r2", "radio", Target.Room("a"))),
            sources = listOf(radio),
        )
        assertEquals(RoomStatus.Playing(listOf("Radio Paradise")), statusOf(s))
    }

    @Test
    fun failedStartingAndUnknownRoutesCountButStoppedDoesNot() {
        for (st in listOf(RouteStatus.Failed, RouteStatus.Starting, RouteStatus.Unknown)) {
            val s = snapshot(listOf(room("a")), routes = listOf(route("r", "radio", Target.Room("a"), st)), sources = listOf(radio))
            assertEquals(RoomStatus.Playing(listOf("Radio Paradise")), statusOf(s), st.name)
        }
        val stopped = snapshot(listOf(room("a")), routes = listOf(route("r", "radio", Target.Room("a"), RouteStatus.Stopped)), sources = listOf(radio))
        assertEquals(RoomStatus.Speaker, statusOf(stopped))
    }

    @Test
    fun offWhilePlayingIsOff() {
        val s = snapshot(listOf(room("a", enabled = false)), routes = listOf(route("r", "radio", Target.Room("a"))), sources = listOf(radio))
        assertEquals(RoomStatus.Off, statusOf(s))
    }

    @Test
    fun inGroupsAreListedAtoZ() {
        val s = snapshot(
            rooms = listOf(room("a")),
            groups = listOf(group("g1", "Everywhere", listOf("a")), group("g2", "downstairs", listOf("a")), group("g3", "Other", listOf("x"))),
        )
        assertEquals(RoomStatus.InGroups(listOf("downstairs", "Everywhere")), statusOf(s))
        assertEquals(RoomStatus.InGroups(listOf("Everywhere")), statusOf(s.copy(groups = s.groups.take(1))))
    }

    @Test
    fun aRoomInNoGroupIsASpeaker() =
        assertEquals(RoomStatus.Speaker, statusOf(snapshot(listOf(room("a")))))

    // ---- Group rows (FR-010) ----------------------------------------------------------------

    private fun groupOf(s: HubSnapshot) = build(s).groups.single()

    @Test
    fun membersFollowMemberIdsAndSkipUnknownIds() {
        val s = snapshot(
            rooms = listOf(room("a", "Alpha"), room("b", "Beta")),
            groups = listOf(group("g", members = listOf("b", "ghost", "a"))),
        )
        assertEquals(listOf("Beta", "Alpha"), groupOf(s).members)
    }

    @Test
    fun noKnownMembersIsEmpty() =
        assertEquals(emptyList(), groupOf(snapshot(groups = listOf(group("g", members = listOf("ghost"))))).members)

    @Test
    fun aGroupShowsWhatItsOwnLiveRoutePlays() {
        val s = snapshot(
            rooms = listOf(room("a")),
            groups = listOf(group("g", members = listOf("a"))),
            routes = listOf(route("r", "radio", Target.Group("g"))),
            sources = listOf(radio),
        )
        assertEquals(listOf("Radio Paradise"), groupOf(s).playing)
    }

    @Test
    fun anIdleGroupPlaysNothing() =
        assertEquals(emptyList(), groupOf(snapshot(listOf(room("a")), groups = listOf(group("g", members = listOf("a"))))).playing)

    @Test
    fun aTurnedOffGroupShowsNoPlayingLine() {
        val s = snapshot(
            rooms = listOf(room("a")),
            groups = listOf(group("g", members = listOf("a"), enabled = false)),
            routes = listOf(route("r", "radio", Target.Group("g"))),
            sources = listOf(radio),
        )
        assertEquals(emptyList(), groupOf(s).playing)
    }

    @Test
    fun membersPlayingOnTheirOwnDoNotMakeTheGroupPlay() {
        val s = snapshot(
            rooms = listOf(room("a")),
            groups = listOf(group("g", members = listOf("a"))),
            routes = listOf(route("r", "radio", Target.Room("a"))),
            sources = listOf(radio),
        )
        assertEquals(emptyList(), groupOf(s).playing)
    }

    // ---- Configured sources (FR-011) --------------------------------------------------------

    @Test
    fun configuredAndUnknownOriginsAreListedRuntimeIsNot() {
        val s = snapshot(
            sources = listOf(
                source("c", "Configured", SourceOrigin.Configured),
                source("u", "Unknown", SourceOrigin.Unknown),
                source("r", "Runtime", SourceOrigin.Runtime, "https://soundcloud.com/x"),
            ),
        )
        assertEquals(listOf("c", "u"), build(s).configuredSources.map { it.id })
    }

    @Test
    fun kindAndDetailComeFromTheSharedRules() {
        val s = snapshot(
            sources = listOf(
                source("s", "Radio", uri = "https://stream.radioparadise.com/mp3"),
                source("f", "File", uri = "file:/home/x/morning.flac"),
                source("l", "Line", uri = "alsa://plughw:CARD=X,DEV=0"),
                source("n", "NoUri", uri = null),
            ),
        )
        val rows = build(s).configuredSources.associateBy { it.id }
        assertEquals(HubSourceRow("s", "Radio", true, SourceKind.Stream, "stream.radioparadise.com", playingIn = emptyList()), rows["s"])
        assertEquals(HubSourceRow("f", "File", true, SourceKind.File, "morning.flac", playingIn = emptyList()), rows["f"])
        assertEquals(HubSourceRow("l", "Line", true, SourceKind.LineIn, "plughw:CARD=X,DEV=0", playingIn = emptyList()), rows["l"])
        assertEquals(HubSourceRow("n", "NoUri", true, SourceKind.LineIn, null, playingIn = emptyList()), rows["n"])
    }

    // ---- Where a configured source plays -------------------------------------------------------

    private fun playing(vararg routes: Route, radioOn: Boolean = true) = snapshot(
        rooms = listOf(room("living", "Living Room"), room("kitchen", "Kitchen"), room("bedroom", "Bedroom")),
        groups = listOf(group("g", "Downstairs", listOf("living", "kitchen"))),
        routes = routes.toList(),
        sources = listOf(source("radio", "Radio Paradise", enabled = radioOn), jazz),
    )

    private fun playingIn(s: HubSnapshot) = build(s).configuredSources.first { it.id == "radio" }.playingIn

    @Test
    fun aSourcePlayingInARoomOrOnAGroupNamesWhere() {
        assertEquals(listOf("Living Room"), playingIn(playing(route("r", "radio", Target.Room("living")))))
        assertEquals(listOf("Downstairs"), playingIn(playing(route("r", "radio", Target.Group("g")))))
    }

    @Test
    fun severalPlacesAreNamedOnceEach() {
        val s = playing(
            route("r1", "radio", Target.Group("g")),
            route("r2", "radio", Target.Room("bedroom")),
            route("r3", "radio", Target.Room("bedroom")),
        )
        assertEquals(listOf("Downstairs", "Bedroom"), playingIn(s))
    }

    @Test
    fun aPausedPlaybackCounts() =
        assertEquals(listOf("Bedroom"), playingIn(playing(route("r", "radio", Target.Room("bedroom")).copy(paused = true))))

    @Test
    fun idleStoppedOnlyOrTurnedOffReadsNothing() {
        assertEquals(emptyList<String>(), playingIn(playing()))
        assertEquals(emptyList<String>(), playingIn(playing(route("r", "radio", Target.Room("bedroom"), RouteStatus.Stopped))))
        assertEquals(emptyList<String>(), playingIn(playing(route("r", "radio", Target.Room("bedroom")), radioOn = false)))
    }

    @Test
    fun theLineFollowsEachSnapshot() {
        assertEquals(listOf("Bedroom"), playingIn(playing(route("r", "radio", Target.Room("bedroom")))))
        assertEquals(emptyList<String>(), playingIn(playing(route("r", "radio", Target.Room("bedroom"), RouteStatus.Stopped))))
    }

    @Test
    fun aConfiguredUnusedSourceNeverOffersRemoval() {
        // HubSourceRow has no removal field at all (FR-016): even an unused configured
        // source is only ever a switch.
        val s = snapshot(sources = listOf(source("c", "Idle one")))
        val content = build(s)
        assertEquals(listOf("c"), content.configuredSources.map { it.id })
        assertTrue(content.runtimeSources.isEmpty())
    }

    // ---- Ordering ---------------------------------------------------------------------------

    @Test
    fun listsAreSortedAtoZCaseInsensitiveWithTheIdAsTieBreak() {
        val s = snapshot(
            rooms = listOf(room("2", "beta"), room("1", "Beta"), room("3", "alpha")),
            groups = listOf(group("g2", "Beta", emptyList()), group("g1", "alpha", emptyList())),
            sources = listOf(source("s2", "Zed"), source("s1", "alpha"), source("s3", "Beta")),
        )
        val c = build(s)
        assertEquals(listOf("3", "1", "2"), c.rooms.map { it.id })
        assertEquals(listOf("g1", "g2"), c.groups.map { it.id })
        assertEquals(listOf("s1", "s3", "s2"), c.configuredSources.map { it.id })
    }

    // ---- Runtime sources (FR-015) -------------------------------------------------------------

    @Test
    fun onlyRuntimeSourcesAreListedAndTheyCarryTheirFlags() {
        val s = snapshot(
            sources = listOf(
                source("c", "Configured"),
                source("r", "Link", SourceOrigin.Runtime, "https://soundcloud.com/x", enabled = false, autoRemove = true,
                    createdAt = Instant.parse("2026-10-04T10:30:00Z")),
            ),
        )
        val row = build(s).runtimeSources.single()
        assertEquals("r", row.id)
        assertEquals(false, row.enabled)
        assertEquals(AddedLine(off = true, at = AddedAt.Today("10:30"), autoRemove = true), row.added)
    }

    @Test
    fun newestFirstAndUndatedLastAtoZ() {
        fun rt(id: String, name: String, at: String?) =
            source(id, name, SourceOrigin.Runtime, "https://x/$id", createdAt = at?.let(Instant::parse))
        val s = snapshot(
            sources = listOf(
                rt("u2", "Zulu", null),
                rt("old", "Old", "2026-10-01T10:00:00Z"),
                rt("u1", "alpha", null),
                rt("new", "New", "2026-10-04T10:00:00Z"),
            ),
        )
        assertEquals(listOf("new", "old", "u1", "u2"), build(s).runtimeSources.map { it.id })
    }

    // ---- 006: the rooms the hub lists ------------------------------------------------------------

    @Test
    fun aRoomRejoiningItsGroupsPlaybackIsPlaying() =
        assertEquals(RoomStatus.Playing(listOf("KissFM")), statusOf(MemberOff.snapshot(MemberOff.Variant.C), "office"))

    @Test
    fun aMemberTheHubLeftOutOfTheGroupsPlaybackIsNotPlaying() {
        val s = snapshot(
            rooms = listOf(room("a"), room("b")),
            groups = listOf(group("g", "G", listOf("a", "b"))),
            routes = listOf(route("r", "radio", Target.Group("g"), outputs = listOf("b"))),
            sources = listOf(radio),
        )
        assertEquals(RoomStatus.InGroups(listOf("G")), statusOf(s, "a"))
        assertEquals(RoomStatus.Playing(listOf("Radio Paradise")), statusOf(s, "b"))
    }

    @Test
    fun aRuntimeStationCarriesTheRadioKindAndOtherRuntimeSourcesTheLinkKind() {
        val s = snapshot(
            sources = listOf(
                source("link", "A link", SourceOrigin.Runtime, "https://soundcloud.com/x"),
                source("station", "MANGORADIO", SourceOrigin.Runtime, "radiobrowser://u1"),
            ),
        )
        val kinds = build(s).runtimeSources.associate { it.id to it.kind }
        assertEquals(SourceKind.Link, kinds.getValue("link"))
        assertEquals(SourceKind.Radio, kinds.getValue("station"))
    }

    // ---- 012: kept sources ----------------------------------------------------------------------

    @Test
    fun configuredKeptRuntimeAndUnknownSourcesAreEachListedOnce() {
        val s = snapshot(
            sources = listOf(
                source("c", "Configured"),
                source("k", "Kept", SourceOrigin.Kept),
                source("r", "Link", SourceOrigin.Runtime),
                source("u", "Unknown", SourceOrigin.Unknown),
            ),
        )
        val content = build(s)
        assertEquals(listOf("c", "u"), content.configuredSources.map { it.id })
        assertEquals(listOf("k"), content.keptSources.map { it.id })
        assertEquals(listOf("r"), content.runtimeSources.map { it.id })
    }

    @Test
    fun keptRowsAreSortedAndReadAsConfiguredOnesDo() {
        val s = snapshot(
            rooms = listOf(room("a", "Kitchen")),
            routes = listOf(route("x", "p", Target.Room("a")), route("y", "o", Target.Room("a"))),
            sources = listOf(
                source("z", "zulu", SourceOrigin.Kept, "radiobrowser://u1"),
                source("p", "Alpha", SourceOrigin.Kept, "http://stream.example/s"),
                source("o", "Mike", SourceOrigin.Kept, "http://m.example/s", enabled = false),
            ),
        )
        assertEquals(
            listOf(
                HubSourceRow("p", "Alpha", true, SourceKind.Stream, "stream.example", listOf("Kitchen")),
                HubSourceRow("o", "Mike", false, SourceKind.Stream, "m.example", emptyList()),
                HubSourceRow("z", "zulu", true, SourceKind.Radio, null, emptyList()),
            ),
            build(s).keptSources,
        )
    }

    @Test
    fun noKeptSourceGivesAnEmptyList() =
        assertTrue(build(snapshot(sources = listOf(radio))).keptSources.isEmpty())

    @Test
    fun allThreeKindsOfRowSayWhyASourceCannotPlayAlsoWhenTurnedOff() {
        for (enabled in listOf(true, false)) {
            val content = build(
                snapshot(
                    sources = listOf(
                        source("c", "C", enabled = enabled),
                        source("k", "K", SourceOrigin.Kept, "radiobrowser://u1", enabled = enabled),
                        source("r", "R", SourceOrigin.Runtime, enabled = enabled),
                    ).map { it.copy(playable = false) },
                ),
            )
            assertEquals(CannotPlay.Other, content.configuredSources.single().cannotPlay)
            assertEquals(CannotPlay.RadioNotRunning, content.keptSources.single().cannotPlay)
            assertEquals(CannotPlay.Other, content.runtimeSources.single().cannotPlay)
        }
    }
}
