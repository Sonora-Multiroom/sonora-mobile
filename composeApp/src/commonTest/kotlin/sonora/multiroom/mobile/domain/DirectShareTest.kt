package sonora.multiroom.mobile.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class DirectShareTest {
    private val url = "https://soundcloud.com/artist/track"
    private val link = SharedLink(url, explicit = true)
    private val kitchen = Target.Room("kitchen")
    private val down = Target.Group("down")

    private fun room(id: String, enabled: Boolean = true, available: Boolean = true, muted: Boolean = false) =
        Room(id, id.replaceFirstChar(Char::uppercase), volume = 40, muted = muted, enabled = enabled, available = available)

    private val rooms = listOf(room("kitchen"), room("office"))
    private val group = Group("down", "Downstairs", listOf("kitchen", "office"), muted = false, enabled = true)

    private fun route(id: String, target: Target, status: RouteStatus = RouteStatus.Active, paused: Boolean = false) =
        Route(id, "jazz", target, status, paused = paused, pauseable = true, transferable = true)

    private fun snapshot(
        rooms: List<Room> = this.rooms,
        groups: List<Group> = listOf(group),
        routes: List<Route> = emptyList(),
        sources: List<Source> = emptyList(),
        masterMuted: Boolean = false,
    ) = HubSnapshot(rooms, groups, routes, sources, masterMuted)

    private fun decide(snapshot: HubSnapshot?, target: Target? = kitchen, shared: SharedLink = link) =
        decideDirectShare(snapshot, target?.let(::ShareTargetKey), shared)

    private fun open(target: Target?, text: String = url) = DirectShareDecision.OpenStartPlayback(text, target)

    private fun startNow(target: Target, name: String, uri: String = url) =
        DirectShareDecision.StartNow(target, uri, StartNames(source = null, target = name))

    @Test
    fun withNothingReadStartPlaybackKeepsTheTarget() {
        assertEquals(open(kitchen), decide(null))
        assertEquals(open(null), decide(null, target = null))
    }

    @Test
    fun withNoKeyOrATargetTheHubDoesNotListThereIsNoTarget() {
        assertEquals(open(null), decide(snapshot(), target = null))
        assertEquals(open(null), decide(snapshot(), target = Target.Room("attic")))
        assertEquals(open(null), decide(snapshot(), target = Target.Group("up")))
    }

    @Test
    fun aTargetThatCannotPlayIsNotKept() {
        assertEquals(open(null), decide(snapshot(rooms = listOf(room("kitchen", enabled = false)))))
        assertEquals(open(null), decide(snapshot(rooms = listOf(room("kitchen", available = false)))))
        assertEquals(open(null), decide(snapshot(groups = listOf(group.copy(enabled = false))), down))
        assertEquals(open(null), decide(snapshot(groups = listOf(group.copy(memberIds = emptyList()))), down))
        val unplayable = listOf(room("kitchen", enabled = false), room("office", available = false))
        assertEquals(open(null), decide(snapshot(rooms = unplayable), down))
    }

    @Test
    fun aLinkThatIsNotValidOpensStartPlaybackForTheTarget() {
        val shared = SharedLink("look at this", explicit = false)
        assertEquals(open(kitchen, "look at this"), decide(snapshot(), shared = shared))
        val broken = SharedLink("https://exa mple", explicit = true)
        assertEquals(open(kitchen, "https://exa mple"), decide(snapshot(), shared = broken))
    }

    @Test
    fun textWithoutAnAddressNeverStartsEvenWhenItWouldPassAsOne() {
        for (text in listOf("Despacito", "youtu.be/abc")) {
            assertEquals(open(kitchen, text), decide(snapshot(), shared = SharedLink(text, explicit = false)))
        }
    }

    @Test
    fun anIdleRoomOrGroupStartsAtOnce() {
        assertEquals(startNow(kitchen, "Kitchen"), decide(snapshot()))
        assertEquals(startNow(down, "Downstairs"), decide(snapshot(), down))
    }

    @Test
    fun aGroupWithOnePlayableRoomStartsAtOnce() {
        val rooms = listOf(room("kitchen"), room("office", available = false))
        assertEquals(startNow(down, "Downstairs"), decide(snapshot(rooms = rooms), down))
    }

    @Test
    fun muteDoesNotStopAStart() {
        val muted = snapshot(rooms = listOf(room("kitchen", muted = true)), masterMuted = true)
        assertEquals(startNow(kitchen, "Kitchen"), decide(muted))
    }

    @Test
    fun aRoomThatPlaysAnythingIsBusy() {
        val busy = listOf(
            route("r1", kitchen),
            route("r1", kitchen, RouteStatus.Starting),
            route("r1", kitchen, paused = true),
            route("r1", kitchen, RouteStatus.Failed),
            route("r1", kitchen).copy(joinMode = JoinMode.Announcement),
        )
        for (playing in busy) assertEquals(open(kitchen), decide(snapshot(routes = listOf(playing))), "$playing")
    }

    @Test
    fun aRoomCoveredByAGroupPlaybackIsBusy() {
        assertEquals(open(kitchen), decide(snapshot(routes = listOf(route("r1", down)))))
    }

    @Test
    fun aGroupIsBusyWhenOneOfItsRoomsPlaysOrItPlaysItself() {
        assertEquals(open(down), decide(snapshot(routes = listOf(route("r1", Target.Room("office")))), down))
        assertEquals(open(down), decide(snapshot(routes = listOf(route("r1", down))), down))
    }

    @Test
    fun theSameLinkAlreadyPlayingThereDoesNotStartAgain() {
        val input = Source("jazz", "jazz", url, SourceOrigin.Runtime, pauseable = true, enabled = true, kind = SourceKind.Link)
        val playing = snapshot(routes = listOf(route("r1", kitchen)), sources = listOf(input))
        assertEquals(open(kitchen), decide(playing))
    }

    @Test
    fun aStoppedPlaybackDoesNotMakeTheTargetBusy() {
        val stopped = snapshot(routes = listOf(route("r1", kitchen, RouteStatus.Stopped)))
        assertEquals(startNow(kitchen, "Kitchen"), decide(stopped))
    }

    @Test
    fun anotherRoomsPlaybackDoesNotMakeThisOneBusy() {
        val other = snapshot(routes = listOf(route("r1", Target.Room("office"))))
        assertEquals(startNow(kitchen, "Kitchen"), decide(other))
    }
}
