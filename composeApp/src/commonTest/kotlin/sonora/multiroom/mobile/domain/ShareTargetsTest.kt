package sonora.multiroom.mobile.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShareTargetsTest {
    private val roomA = ShareTargetKey(Target.Room("a"))
    private val groupA = ShareTargetKey(Target.Group("a"))

    // ---- keys and ids -----------------------------------------------------------------------------

    @Test
    fun aRoomAndAGroupWithTheSameIdHaveDifferentKeys() {
        assertEquals("room:a", roomA.storeKey())
        assertEquals("group:a", groupA.storeKey())
        assertEquals("1f:room:a", shareTargetId("1f", roomA))
        assertEquals("1f:group:a", shareTargetId("1f", groupA))
    }

    @Test
    fun anIdRoundTripsAlsoWhenItContainsColons() {
        for (target in listOf(Target.Room("a"), Target.Group("alsa:hw:1,0"), Target.Room("::"))) {
            val key = ShareTargetKey(target)
            assertEquals(key, parseShareTargetId(shareTargetId("1f", key), "1f"))
        }
    }

    @Test
    fun whatDoesNotParseIsNoTarget() {
        for (id in listOf(null, "", "1f", "1f:room", "1f:room:", "1f:speaker:a", "2e:room:a", "room:a", "output_a")) {
            assertNull(parseShareTargetId(id, "1f"), id ?: "null")
        }
    }

    @Test
    fun theHubKeyIsAStableHexHashOfTheAddress() {
        // FNV-1a 64 of "a": the value must not change between versions, published ids carry it.
        assertEquals("af63dc4c8601ec8c", hubKeyOf(HubAddress("a")))
        val key = hubKeyOf(HubAddress("http://multiroom.lan:8080"))
        assertEquals(key, hubKeyOf(HubAddress("http://multiroom.lan:8080")))
        assertTrue(key.all { it in '0'..'9' || it in 'a'..'f' }, key)
        assertNotEquals(key, hubKeyOf(HubAddress("http://multiroom.lan:8081")))
    }

    // ---- what is offered --------------------------------------------------------------------------

    private fun room(id: String, name: String, enabled: Boolean = true, available: Boolean = true) =
        Room(id, name, 50, muted = false, enabled = enabled, available = available)

    private fun group(id: String, name: String, members: List<String> = listOf("k"), enabled: Boolean = true) =
        Group(id, name, members, muted = false, enabled = enabled)

    private val snapshot = HubSnapshot(
        rooms = listOf(
            room("k", "kitchen"),
            room("b", "Bedroom"),
            room("o", "Office", available = false),
            room("p", "Patio", enabled = false),
        ),
        groups = listOf(
            group("d", "Downstairs"),
            group("e", "Empty", members = emptyList()),
            group("x", "Upstairs", enabled = false),
        ),
        routes = emptyList(),
        sources = emptyList(),
        masterMuted = false,
    )

    private fun names(excluded: Set<String> = emptySet(), recent: List<String> = emptyList()) =
        offeredShareTargets(snapshot, excluded, recent).map { it.name }

    @Test
    fun everyTurnedOnRoomAndGroupIsOfferedByName() {
        // Not connected and without rooms stay in; turned off stays out.
        assertEquals(listOf("Bedroom", "Downstairs", "Empty", "kitchen", "Office"), names())
    }

    @Test
    fun excludedOnesAreLeftOut() {
        assertEquals(listOf("Downstairs", "Empty", "kitchen", "Office"), names(excluded = setOf("room:b")))
    }

    @Test
    fun theRecentlyUsedComeFirstInTheirOrder() {
        assertEquals(
            listOf("kitchen", "Downstairs", "Bedroom", "Empty", "Office"),
            names(recent = listOf("room:k", "room:p", "room:gone", "group:d")),
        )
    }

    @Test
    fun aTurnedOffOneIsNotOfferedEvenWhenItWasUsedOrSelected() {
        assertTrue("Patio" !in names(recent = listOf("room:p")))
    }

    @Test
    fun equalNamesAreOrderedByKey() {
        val twins = snapshot.copy(rooms = listOf(room("2", "Twin"), room("1", "Twin")), groups = listOf(group("0", "Twin")))
        assertEquals(
            listOf("group:0", "room:1", "room:2"),
            offeredShareTargets(twins, emptySet(), emptyList()).map { it.key.storeKey() },
        )
    }

    @Test
    fun aRenameShowsTheNewName() {
        val renamed = snapshot.copy(rooms = listOf(room("k", "Kitchen speaker")), groups = emptyList())
        assertEquals(listOf("Kitchen speaker"), offeredShareTargets(renamed, emptySet(), emptyList()).map { it.name })
    }
}
