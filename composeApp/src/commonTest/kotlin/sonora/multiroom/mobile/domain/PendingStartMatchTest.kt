package sonora.multiroom.mobile.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PendingStartMatchTest {
    private val bedroom = Target.Room("bedroom")
    private val link = "https://soundcloud.com/artist/track"
    private val mango = Station("u1", "radiobrowser://u1", "MANGORADIO", "DE", "MP3", 128)

    private fun route(id: String, input: String = "jazz", target: Target = bedroom, status: RouteStatus = RouteStatus.Active) =
        Route(id, input, target, status, paused = false, pauseable = false, transferable = true)

    private fun input(id: String, uri: String, origin: SourceOrigin = SourceOrigin.Runtime) =
        Source(id, id, uri, origin, pauseable = false, enabled = true, kind = SourceKind.Link)

    private fun snapshot(routes: List<Route>, sources: List<Source> = emptyList()) =
        HubSnapshot(emptyList(), emptyList(), routes, sources, masterMuted = false)

    private fun pending(what: StartWhat, routeId: String? = null, target: Target = bedroom) = PendingStart(
        what = what,
        target = target,
        names = StartNames(null, "Bedroom"),
        origin = StartOrigin.StartPlayback,
        address = HubAddress("http://hub:8080"),
        owner = null,
        routeId = routeId,
    )

    private val source = StartWhat.Source("jazz")

    @Test
    fun withARouteIdItIsTheRouteWithThatId() {
        val snapshot = snapshot(listOf(route("r1"), route("r2", input = "other", target = Target.Room("kitchen"))))
        assertEquals("r2", startedRoute(snapshot, pending(source, routeId = "r2"))?.id)
    }

    @Test
    fun withARouteIdThatIsNotListedThereIsNoneEvenWhenAnotherRouteMatches() {
        assertNull(startedRoute(snapshot(listOf(route("r1"))), pending(source, routeId = "r9")))
    }

    @Test
    fun beforeTheAnswerASourceMatchesByItsInputOnTheSameTarget() {
        assertEquals("r1", startedRoute(snapshot(listOf(route("r1"))), pending(source))?.id)
        assertNull(startedRoute(snapshot(listOf(route("r1", input = "news"))), pending(source)))
    }

    @Test
    fun aRouteOnAnotherTargetOrAStoppedOneDoesNotCount() {
        val snapshot = snapshot(listOf(route("r1", target = Target.Room("kitchen")), route("r2", status = RouteStatus.Stopped)))
        assertNull(startedRoute(snapshot, pending(source)))
    }

    @Test
    fun aGroupStartMatchesOnlyARouteAddressedToThatGroup() {
        val down = Target.Group("down")
        val snapshot = snapshot(listOf(route("r1", target = down), route("r2", target = bedroom)))
        assertEquals("r1", startedRoute(snapshot, pending(source, target = down))?.id)
    }

    @Test
    fun aLinkMatchesARuntimeInputWithTheSameAddress() {
        val snapshot = snapshot(
            listOf(route("r1", input = "link-1")),
            listOf(input("link-1", "HTTPS://SoundCloud.com/artist/track")),
        )
        assertEquals("r1", startedRoute(snapshot, pending(StartWhat.Link(link)))?.id)
        assertNull(startedRoute(snapshot, pending(StartWhat.Link("https://soundcloud.com/artist/Track"))))
    }

    @Test
    fun aStationMatchesARuntimeInputWithTheSameStationAddress() {
        val snapshot = snapshot(listOf(route("r1", input = "link-1")), listOf(input("link-1", "RadioBrowser://U1")))
        assertEquals("r1", startedRoute(snapshot, pending(StartWhat.Station(mango)))?.id)
    }

    @Test
    fun aStaticInputWithTheSameAddressDoesNotCountForALinkOrAStation() {
        val snapshot = snapshot(
            listOf(route("r1", input = "link-1"), route("r2", input = "radio-1")),
            listOf(
                input("link-1", link, origin = SourceOrigin.Configured),
                input("radio-1", mango.uri, origin = SourceOrigin.Configured),
            ),
        )
        assertNull(startedRoute(snapshot, pending(StartWhat.Link(link))))
        assertNull(startedRoute(snapshot, pending(StartWhat.Station(mango))))
    }

    @Test
    fun severalMatchesTakeTheLastListed() {
        val snapshot = snapshot(listOf(route("r5"), route("r6"), route("r7", input = "other")))
        assertEquals("r6", startedRoute(snapshot, pending(source))?.id)
    }
}
