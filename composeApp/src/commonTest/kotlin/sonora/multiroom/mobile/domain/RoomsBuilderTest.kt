package sonora.multiroom.mobile.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoomsBuilderTest {
    private fun room(
        id: String,
        name: String = id,
        volume: Int = 50,
        muted: Boolean = false,
        enabled: Boolean = true,
        available: Boolean = true,
    ) = Room(id, name, volume, muted, enabled, available)

    private fun group(id: String, members: List<String>, name: String = id, muted: Boolean = false) =
        Group(id, name, members, muted, enabled = true)

    private fun source(
        id: String,
        uri: String?,
        name: String = id,
        origin: SourceOrigin = SourceOrigin.Configured,
        pauseable: Boolean = false,
    ) = Source(id, name, uri, origin, pauseable, enabled = true, kind = inferSourceKind(origin, uri))

    private fun route(
        id: String,
        inputId: String,
        target: Target,
        status: RouteStatus = RouteStatus.Active,
        paused: Boolean = false,
        pauseable: Boolean = false,
        outputs: List<String>? = null,
    ) = Route(id, inputId, target, status, paused, pauseable, transferable = false, outputs = outputs)

    private fun snapshot(
        rooms: List<Room> = emptyList(),
        groups: List<Group> = emptyList(),
        routes: List<Route> = emptyList(),
        sources: List<Source> = emptyList(),
        masterMuted: Boolean = false,
    ) = HubSnapshot(rooms, groups, routes, sources, masterMuted)

    private fun build(s: HubSnapshot, pending: PendingStart? = null): RoomsContent.Rooms {
        val content = RoomsBuilder.build(s, pending)
        assertIs<RoomsContent.Rooms>(content)
        return content
    }

    private val radio = source("radio", "http://radio.example/stream", name = "Radio Paradise")
    private val playlist = source("playlist", "file:///music/morning.m3u", name = "Morning playlist", pauseable = true)

    /** The design sample (design/screens/Main.dc.html). */
    private val sample = snapshot(
        rooms = listOf(
            room("living", "Living Room", volume = 70),
            room("kitchen", "Kitchen", volume = 55),
            room("office", "Office", volume = 40),
            room("bedroom", "Bedroom"),
            room("patio", "Patio", enabled = false),
        ),
        groups = listOf(group("downstairs", listOf("living", "kitchen"), name = "Downstairs")),
        sources = listOf(radio, playlist),
        routes = listOf(
            route("r1", "radio", Target.Group("downstairs")),
            route("r2", "playlist", Target.Room("office"), paused = true, pauseable = true),
        ),
    )

    @Test
    fun designSampleHasTwoSortedCardsAndThreeOfFiveInUse() {
        val c = build(sample)
        assertEquals(listOf("Downstairs", "Office"), c.cards.map { it.title })
        assertEquals(3, c.inUse)
        assertEquals(5, c.total)
        assertFalse(c.masterMuted)
    }

    @Test
    fun groupCardInDesignSample() {
        val card = build(sample).cards.first { it.title == "Downstairs" }
        assertTrue(card.isGroup)
        assertEquals(listOf("Living Room", "Kitchen"), card.memberNames)
        assertEquals("Radio Paradise", card.sourceName)
        assertEquals(SourceKind.Stream, card.kind)
        assertEquals(70, card.volume)
        assertEquals(mapOf("living" to 70, "kitchen" to 55), card.memberVolumes)
        assertEquals(CardStatus.LiveStream, card.status)
        assertEquals(CardAction.Stop, card.action)
        assertTrue(card.actionEnabled)
        assertTrue(card.volumeAdjustable)
        assertEquals("r1", card.key)
    }

    @Test
    fun pausedSingleRoomCardOffersResume() {
        val card = build(sample).cards.first { it.title == "Office" }
        assertFalse(card.isGroup)
        assertEquals(SourceKind.File, card.kind)
        assertEquals(40, card.volume)
        assertEquals(CardStatus.Paused, card.status)
        assertEquals(CardAction.Resume, card.action)
        assertTrue(card.actionEnabled)
    }

    @Test
    fun idleRowsAreBedroomAndPatio() {
        val c = build(sample)
        assertEquals(
            listOf(IdleRow("bedroom", "Bedroom", IdleState.NothingPlaying), IdleRow("patio", "Patio", IdleState.TurnedOff)),
            c.idle,
        )
    }

    @Test
    fun stoppedRoutesAreIgnored() {
        val c = build(
            snapshot(
                rooms = listOf(room("a")),
                sources = listOf(radio),
                routes = listOf(route("r", "radio", Target.Room("a"), status = RouteStatus.Stopped)),
            ),
        )
        assertEquals(emptyList(), c.cards)
        assertEquals(listOf("a"), c.idle.map { it.roomId })
        assertEquals(0, c.inUse)
    }

    @Test
    fun failedRouteHasACardWithStopAndOccupiesTheRoom() {
        val c = build(
            snapshot(
                rooms = listOf(room("a")),
                sources = listOf(radio),
                routes = listOf(route("r", "radio", Target.Room("a"), status = RouteStatus.Failed, pauseable = true)),
            ),
        )
        val card = c.cards.single()
        assertEquals(CardStatus.Failed, card.status)
        assertEquals(CardAction.Stop, card.action)
        assertTrue(card.actionEnabled)
        assertEquals(emptyList(), c.idle)
        assertEquals(1, c.inUse)
    }

    @Test
    fun pauseIsDisabledWhileUnknownStartingOrStopping() {
        for ((status, expected) in listOf(
            RouteStatus.Unknown to CardStatus.Unknown,
            RouteStatus.Starting to CardStatus.Starting,
            RouteStatus.Stopping to CardStatus.Stopping,
        )) {
            val card = build(
                snapshot(
                    rooms = listOf(room("a")),
                    sources = listOf(playlist),
                    routes = listOf(route("r", "playlist", Target.Room("a"), status = status, pauseable = true)),
                ),
            ).cards.single()
            assertEquals(expected, card.status)
            assertEquals(CardAction.Pause, card.action, status.name)
            assertFalse(card.actionEnabled, status.name)
        }
    }

    @Test
    fun activePauseableNotPausedOffersEnabledPause() {
        val card = build(
            snapshot(
                rooms = listOf(room("a")),
                sources = listOf(playlist),
                routes = listOf(route("r", "playlist", Target.Room("a"), pauseable = true)),
            ),
        ).cards.single()
        assertEquals(CardStatus.Playing, card.status)
        assertEquals(CardAction.Pause, card.action)
        assertTrue(card.actionEnabled)
    }

    @Test
    fun nonPauseableLineInIsPlayingNotLive() {
        val card = build(
            snapshot(
                rooms = listOf(room("a")),
                sources = listOf(source("line", "alsa:hw:1", name = "Turntable")),
                routes = listOf(route("r", "line", Target.Room("a"))),
            ),
        ).cards.single()
        assertEquals(SourceKind.LineIn, card.kind)
        assertEquals(CardStatus.Playing, card.status)
        assertEquals(CardAction.Stop, card.action)
    }

    @Test
    fun runtimeHttpsLinkIsKindLinkButLive() {
        val card = build(
            snapshot(
                rooms = listOf(room("a")),
                sources = listOf(source("dyn", "https://radio.example/s", origin = SourceOrigin.Runtime)),
                routes = listOf(route("r", "dyn", Target.Room("a"))),
            ),
        ).cards.single()
        assertEquals(SourceKind.Link, card.kind)
        assertEquals(CardStatus.LiveStream, card.status)
        assertEquals(CardAction.Stop, card.action)
    }

    @Test
    fun routeToAnUnlistedGroupIsDrawnWithItsIdAndOccupiesNothing() {
        val c = build(
            snapshot(
                rooms = listOf(room("a")),
                sources = listOf(radio),
                routes = listOf(route("r", "radio", Target.Group("ghost"))),
                masterMuted = true,
            ),
        )
        val card = c.cards.single()
        assertEquals("ghost", card.title)
        assertTrue(card.isGroup)
        assertEquals(emptyList(), card.memberNames)
        assertEquals(0, card.volume)
        assertFalse(card.volumeAdjustable)
        assertTrue(card.muted)
        assertFalse(card.notConnected)
        assertEquals(listOf("a"), c.idle.map { it.roomId })
        assertEquals(0, c.inUse)
    }

    @Test
    fun groupWithAnUnlistedMemberSkipsIt() {
        val card = build(
            snapshot(
                rooms = listOf(room("a", "A", volume = 30)),
                groups = listOf(group("g", listOf("a", "ghost"))),
                sources = listOf(radio),
                routes = listOf(route("r", "radio", Target.Group("g"))),
            ),
        ).cards.single()
        assertEquals(listOf("A"), card.memberNames)
        assertEquals(mapOf("a" to 30), card.memberVolumes)
        assertEquals(30, card.volume)
    }

    @Test
    fun routeToAnUnlistedRoomIsDrawnWithItsIdAndOccupiesNothing() {
        val c = build(
            snapshot(
                rooms = listOf(room("a")),
                sources = listOf(radio),
                routes = listOf(route("r", "radio", Target.Room("ghost"))),
                masterMuted = true,
            ),
        )
        val card = c.cards.single()
        assertEquals("ghost", card.title)
        assertFalse(card.isGroup)
        assertEquals(0, card.volume)
        assertFalse(card.volumeAdjustable)
        assertTrue(card.muted)
        assertFalse(card.notConnected)
        assertEquals(0, c.inUse)
        assertEquals(listOf("a"), c.idle.map { it.roomId })
    }

    @Test
    fun listedRoomsAndGroupsWithKnownMembersAreAdjustable() {
        val cards = build(sample).cards
        assertTrue(cards.all { it.volumeAdjustable })
    }

    @Test
    fun groupWithNoKnownMembersIsNotAdjustable() {
        val card = build(
            snapshot(
                rooms = listOf(room("a")),
                groups = listOf(group("g", listOf("ghost"))),
                sources = listOf(radio),
                routes = listOf(route("r", "radio", Target.Group("g"))),
            ),
        ).cards.single()
        assertEquals(0, card.volume)
        assertFalse(card.volumeAdjustable)
    }

    @Test
    fun routeWithUnlistedInputUsesTheInputIdAndLineIn() {
        val card = build(
            snapshot(
                rooms = listOf(room("a")),
                routes = listOf(route("r", "gone-input", Target.Room("a"))),
            ),
        ).cards.single()
        assertEquals("gone-input", card.sourceName)
        assertEquals(SourceKind.LineIn, card.kind)
    }

    @Test
    fun unknownTargetTypeKeepsACardWithoutVolumeAndOccupiesNothing() {
        val c = build(
            snapshot(
                rooms = listOf(room("a")),
                sources = listOf(radio),
                routes = listOf(route("r", "radio", Target.Unknown("z1"))),
            ),
        )
        val card = c.cards.single()
        assertEquals("z1", card.title)
        assertFalse(card.isGroup)
        assertNull(card.volume)
        assertFalse(card.volumeAdjustable)
        assertEquals(CardAction.Stop, card.action)
        assertEquals(listOf("a"), c.idle.map { it.roomId })
        assertEquals(0, c.inUse)
    }

    @Test
    fun unknownOriginWithHttpIsAStream() {
        val card = build(
            snapshot(
                rooms = listOf(room("a")),
                sources = listOf(source("x", "http://x", origin = SourceOrigin.Unknown)),
                routes = listOf(route("r", "x", Target.Room("a"))),
            ),
        ).cards.single()
        assertEquals(SourceKind.Stream, card.kind)
    }

    @Test
    fun roomInTwoGroupsOnlyOneRoutedIsOccupiedAndCountedOnce() {
        val c = build(
            snapshot(
                rooms = listOf(room("a"), room("b"), room("c")),
                groups = listOf(group("g1", listOf("a", "b")), group("g2", listOf("a", "c"))),
                sources = listOf(radio),
                routes = listOf(route("r", "radio", Target.Group("g1"))),
            ),
        )
        assertEquals(2, c.inUse)
        assertEquals(listOf("c"), c.idle.map { it.roomId })
    }

    @Test
    fun idleStatePrecedence() {
        val c = build(
            snapshot(
                rooms = listOf(
                    room("both", "Both", enabled = false, available = false),
                    room("unplugged", "Unplugged", available = false),
                ),
            ),
        )
        assertEquals(
            listOf(
                IdleRow("both", "Both", IdleState.TurnedOff),
                IdleRow("unplugged", "Unplugged", IdleState.NotConnected),
            ),
            c.idle,
        )
    }

    @Test
    fun singleRoomCardIsNotConnectedWhenTheRoomIsUnavailableAndDisabledRoomsKeepTheirCard() {
        val card = build(
            snapshot(
                rooms = listOf(room("a", available = false, enabled = false)),
                sources = listOf(radio),
                routes = listOf(route("r", "radio", Target.Room("a"))),
            ),
        ).cards.single()
        assertTrue(card.notConnected)
    }

    @Test
    fun groupCardIsNotConnectedWhenAnyMemberIsUnavailable() {
        fun card(secondAvailable: Boolean) = build(
            snapshot(
                rooms = listOf(room("a"), room("b", available = secondAvailable)),
                groups = listOf(group("g", listOf("a", "b"))),
                sources = listOf(radio),
                routes = listOf(route("r", "radio", Target.Group("g"))),
            ),
        ).cards.single()
        assertTrue(card(false).notConnected)
        assertFalse(card(true).notConnected)
    }

    @Test
    fun mutedFollowsRoomGroupAndMasterMute() {
        fun cards(roomMuted: Boolean = false, groupMuted: Boolean = false, master: Boolean = false) = build(
            snapshot(
                rooms = listOf(room("a", muted = roomMuted), room("b"), room("c")),
                groups = listOf(group("g", listOf("b", "c"), muted = groupMuted)),
                sources = listOf(radio),
                routes = listOf(
                    route("r1", "radio", Target.Room("a")),
                    route("r2", "radio", Target.Group("g")),
                ),
                masterMuted = master,
            ),
        ).cards.associate { it.key to it.muted }

        assertEquals(mapOf("r1" to false, "r2" to false), cards())
        assertEquals(mapOf("r1" to true, "r2" to false), cards(roomMuted = true))
        assertEquals(mapOf("r1" to false, "r2" to true), cards(groupMuted = true))
        assertEquals(mapOf("r1" to true, "r2" to true), cards(master = true))
    }

    @Test
    fun sortingIsCaseInsensitiveWithIdTiebreak() {
        val c = build(
            snapshot(rooms = listOf(room("z1", "Kitchen"), room("a1", "Kitchen"), room("b", "bedroom"))),
        )
        assertEquals(listOf("b", "a1", "z1"), c.idle.map { it.roomId })
    }

    @Test
    fun noRoomsIsItsOwnState() {
        assertEquals(RoomsContent.NoRooms, RoomsBuilder.build(snapshot(), null))
    }

    // ---- 006: the rooms the hub lists (contract fixture "2026-10-17") ----------------------------

    private fun memberOff(variant: MemberOff.Variant) = build(MemberOff.snapshot(variant))

    @Test
    fun aGroupCardShowsOnlyTheRoomsTheHubLists() {
        val a = memberOff(MemberOff.Variant.A).cards.single()
        assertEquals("Living Room", a.title)
        assertEquals(listOf("Kitchen Speakers"), a.memberNames)
        assertEquals(30, a.volume)
        assertEquals(mapOf("kitchen" to 30), a.memberVolumes)
        assertEquals(CardStatus.LiveStream, a.status)
        for (variant in listOf(MemberOff.Variant.B, MemberOff.Variant.C)) {
            val card = memberOff(variant).cards.single()
            assertEquals(listOf("Office Speaker", "Kitchen Speakers"), card.memberNames, variant.name)
            assertEquals(40, card.volume, variant.name)
            assertEquals(mapOf("office" to 40, "kitchen" to 30), card.memberVolumes, variant.name)
        }
    }

    @Test
    fun aRoomLeftOutOfItsGroupsPlaybackIsCountedAndListedAsOff() {
        val a = memberOff(MemberOff.Variant.A)
        assertEquals(1 to 4, a.inUse to a.total)
        assertEquals(
            listOf(
                IdleRow("bathroom", "Bathroom", IdleState.NothingPlaying),
                IdleRow("bedroom", "Bedroom", IdleState.NothingPlaying),
                IdleRow("office", "Office Speaker", IdleState.TurnedOff),
            ),
            a.idle,
        )
    }

    @Test
    fun withoutTheHubsListOrAfterRejoiningEveryMemberIsInUse() {
        for (variant in listOf(MemberOff.Variant.B, MemberOff.Variant.C)) {
            val c = memberOff(variant)
            assertEquals(2 to 4, c.inUse to c.total, variant.name)
            assertEquals(listOf("bathroom", "bedroom"), c.idle.map { it.roomId }, variant.name)
        }
    }

    @Test
    fun aRoomOutsideTheGroupThatTheHubListsIsInUse() {
        val c = build(
            snapshot(
                rooms = listOf(room("a"), room("b"), room("c")),
                groups = listOf(group("g", listOf("a", "b"))),
                sources = listOf(radio),
                routes = listOf(route("r1", "radio", Target.Group("g"), outputs = listOf("a", "c"))),
            ),
        )
        assertEquals(listOf("a", "c"), c.cards.single().memberVolumes.keys.toList())
        assertEquals(listOf("b"), c.idle.map { it.roomId })
    }

    // ---- A radio station (MOB-009) ---------------------------------------------------------------

    @Test
    fun aStationThatCannotBePausedIsALiveStreamOfKindRadioWithStopOnly() {
        val station = source("link-1", "radiobrowser://u1", name = "MANGORADIO", origin = SourceOrigin.Runtime)
        val s = snapshot(
            rooms = listOf(room("living", "Living Room")),
            routes = listOf(route("r1", "link-1", Target.Room("living"))),
            sources = listOf(station),
        )
        val card = build(s).cards.single()
        assertEquals("MANGORADIO", card.sourceName)
        assertEquals(SourceKind.Radio, card.kind)
        assertEquals(CardStatus.LiveStream, card.status)
        assertEquals(CardAction.Stop, card.action)
    }

    // ---- The "Starting…" card (MOB-011) ----------------------------------------------------------

    private val jazzFm = source("jazz", "http://jazz.example/s", name = "Jazz FM")
    private val idleHouse = snapshot(
        rooms = listOf(room("living", "Living Room"), room("kitchen", "Kitchen"), room("office", "Office")),
        groups = listOf(group("down", listOf("living", "kitchen"), name = "Downstairs")),
        sources = listOf(jazzFm, playlist),
    )

    private fun pending(
        what: StartWhat = StartWhat.Link("https://x.org/a"),
        target: Target = Target.Room("office"),
        sourceName: String? = null,
        targetName: String = "Office",
        routeId: String? = null,
    ) = PendingStart(
        what, target, StartNames(sourceName, targetName), StartOrigin.DirectShare, HubAddress("http://hub:8080"),
        owner = null, routeId = routeId,
    )

    @Test
    fun withoutAPendingStartThereIsNoStartingCard() {
        assertNull(build(idleHouse).starting)
    }

    @Test
    fun aPendingLinkOnAnIdleRoomIsACardNamedForTheRoom() {
        val c = build(idleHouse, pending())
        assertEquals(StartingCard("Office", isGroup = false, what = "Link", kind = SourceKind.Link), c.starting)
        assertEquals(listOf("Kitchen", "Living Room"), c.idle.map { it.name })
        assertEquals(0, c.inUse)
        assertTrue(c.cards.isEmpty())
    }

    @Test
    fun aPendingStationIsNamedAndWearsTheRadioKind() {
        val mango = Station("u1", "radiobrowser://u1", "MANGORADIO", "DE", "MP3", 128)
        val c = build(idleHouse, pending(StartWhat.Station(mango), sourceName = "MANGORADIO"))
        assertEquals("MANGORADIO", c.starting?.what)
        assertEquals(SourceKind.Radio, c.starting?.kind)
    }

    @Test
    fun aPendingSourceHasItsNameAndItsKind() {
        val c = build(idleHouse, pending(StartWhat.Source("playlist"), sourceName = "Morning playlist"))
        assertEquals("Morning playlist", c.starting?.what)
        assertEquals(SourceKind.File, c.starting?.kind)
    }

    @Test
    fun aPendingGroupStartTakesAllItsRoomsOutOfIdleWithoutCountingThem() {
        val c = build(idleHouse, pending(target = Target.Group("down"), targetName = "Downstairs"))
        assertEquals("Downstairs", c.starting?.title)
        assertEquals(true, c.starting?.isGroup)
        assertEquals(listOf("Office"), c.idle.map { it.name })
        assertEquals(0, c.inUse)
    }

    @Test
    fun aBusyRoomKeepsItsCardBesideTheStartingOne() {
        val busy = idleHouse.copy(routes = listOf(route("r1", "jazz", Target.Room("office"))))
        val c = build(busy, pending())
        assertEquals(listOf("r1"), c.cards.map { it.key })
        assertEquals("Office", c.starting?.title)
        assertEquals(1, c.inUse)
    }

    @Test
    fun theCardGivesWayOnceTheRouteTheHubNamedIsListed() {
        val started = idleHouse.copy(routes = listOf(route("r9", "jazz", Target.Room("office"))))
        val c = build(started, pending(routeId = "r9"))
        assertNull(c.starting)
        assertEquals(listOf("r9"), c.cards.map { it.key })
    }

    @Test
    fun theCardGivesWayToAMatchingRouteBeforeTheAnswer() {
        val started = idleHouse.copy(routes = listOf(route("r9", "jazz", Target.Room("office"))))
        val c = build(started, pending(StartWhat.Source("jazz"), sourceName = "Jazz FM"))
        assertNull(c.starting)
        assertEquals(listOf("r9"), c.cards.map { it.key })
    }

    @Test
    fun aTargetTheSnapshotNoLongerListsKeepsTheNameItHadWhenSent() {
        val c = build(idleHouse, pending(target = Target.Room("gone"), targetName = "Attic"))
        assertEquals("Attic", c.starting?.title)
        assertEquals(3, c.idle.size)
    }
}
