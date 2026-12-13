package sonora.multiroom.mobile.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class HubChangeTest {
    private fun room(id: String, volume: Int = 10) =
        Room(id, id.uppercase(), volume, muted = false, enabled = true, available = true)

    private fun group(id: String, muted: Boolean = false) =
        Group(id, id.uppercase(), listOf("a", "b"), muted = muted, enabled = true)

    private fun source(id: String, name: String = id) =
        Source(id, name, "http://$id", SourceOrigin.Configured, pauseable = false, enabled = true, kind = SourceKind.Stream)

    private fun route(id: String, startedAt: String? = null, paused: Boolean = false) = Route(
        id = id,
        inputId = "i",
        target = Target.Room("a"),
        status = RouteStatus.Active,
        paused = paused,
        pauseable = true,
        transferable = true,
        startedAt = startedAt?.let(Instant::parse),
    )

    private val base = HubSnapshot(
        rooms = listOf(room("a"), room("b")),
        groups = listOf(group("g1"), group("g2")),
        routes = listOf(route("r1", "2026-12-13T10:00:00Z"), route("r2", "2026-12-13T11:00:00Z")),
        sources = listOf(source("s1"), source("s2")),
        masterMuted = false,
    )

    @Test
    fun anUpdatedRoomReplacesItsRoomInPlace() {
        val after = applyChange(base, HubChange.RoomUpdated(room("a", 55)))
        assertEquals(base.copy(rooms = listOf(room("a", 55), room("b"))), after)
    }

    @Test
    fun aRoomTheSnapshotDoesNotHoldIsAdded() {
        val after = applyChange(base, HubChange.RoomUpdated(room("c")))
        assertEquals(listOf("a", "b", "c"), after.rooms.map { it.id })
    }

    @Test
    fun anUpdatedGroupReplacesItInPlaceAndAnUnknownOneIsAdded() {
        assertEquals(
            listOf(group("g1", muted = true), group("g2")),
            applyChange(base, HubChange.GroupUpdated(group("g1", muted = true))).groups,
        )
        assertEquals(listOf("g1", "g2", "g3"), applyChange(base, HubChange.GroupUpdated(group("g3"))).groups.map { it.id })
    }

    @Test
    fun anUpdatedSourceReplacesItInPlaceAndAnUnknownOneIsAdded() {
        assertEquals(
            listOf(source("s1", "Renamed"), source("s2")),
            applyChange(base, HubChange.SourceUpdated(source("s1", "Renamed"))).sources,
        )
        assertEquals(listOf("s1", "s2", "s3"), applyChange(base, HubChange.SourceUpdated(source("s3"))).sources.map { it.id })
    }

    @Test
    fun aRemovedSourceGoesAndAnUnknownOneChangesNothing() {
        assertEquals(listOf("s2"), applyChange(base, HubChange.SourceRemoved("s1")).sources.map { it.id })
        assertEquals(base, applyChange(base, HubChange.SourceRemoved("nope")))
    }

    @Test
    fun anUpdatedPlaybackReplacesItAndAnUnknownOneIsAdded() {
        val paused = route("r1", "2026-12-13T10:00:00Z", paused = true)
        assertEquals(listOf(paused, base.routes[1]), applyChange(base, HubChange.RouteUpdated(paused)).routes)
        val third = route("r3", "2026-12-13T12:00:00Z")
        assertEquals(listOf("r1", "r2", "r3"), applyChange(base, HubChange.RouteUpdated(third)).routes.map { it.id })
    }

    @Test
    fun aRemovedPlaybackGoesAndAnUnknownOneChangesNothing() {
        assertEquals(listOf("r2"), applyChange(base, HubChange.RouteRemoved("r1")).routes.map { it.id })
        assertEquals(base, applyChange(base, HubChange.RouteRemoved("nope")))
    }

    @Test
    fun masterMuteIsSet() {
        assertEquals(base.copy(masterMuted = true), applyChange(base, HubChange.MasterMute(true)))
        assertEquals(base, applyChange(base.copy(masterMuted = true), HubChange.MasterMute(false)))
    }

    @Test
    fun anUnreadableReportChangesNothing() {
        assertEquals(base, applyChange(base, HubChange.Unreadable))
    }

    @Test
    fun playbacksStayInStartOrderThoseWithoutAStartLastAndTiesById() {
        var snapshot = base.copy(routes = emptyList())
        for (r in listOf(
            route("z"),
            route("b", "2026-12-13T10:00:00Z"),
            route("y"),
            route("a", "2026-12-13T10:00:00Z"),
            route("early", "2026-12-13T09:00:00Z"),
        )) {
            snapshot = applyChange(snapshot, HubChange.RouteUpdated(r))
        }
        assertEquals(listOf("early", "a", "b", "y", "z"), snapshot.routes.map { it.id })
    }

    @Test
    fun anyChangeOrdersThePlaybacks() {
        val unordered = base.copy(routes = base.routes.reversed())
        assertEquals(listOf("r1", "r2"), applyChange(unordered, HubChange.MasterMute(true)).routes.map { it.id })
    }
}
