package sonora.multiroom.mobile.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class ShareSelectionBuilderTest {
    private fun room(id: String, name: String, enabled: Boolean = true) =
        Room(id, name, 50, muted = false, enabled = enabled, available = true)

    private fun group(id: String, name: String, members: List<String>) =
        Group(id, name, members, muted = false, enabled = true)

    /** The design's sample: Bedroom is not selected, Patio is turned off but selected. */
    private val sample = HubSnapshot(
        rooms = listOf(
            room("living", "Living Room"),
            room("kitchen", "Kitchen"),
            room("bedroom", "Bedroom"),
            room("office", "Office"),
            room("patio", "Patio", enabled = false),
        ),
        groups = listOf(
            group("everywhere", "Everywhere", listOf("living", "kitchen", "bedroom", "office", "patio")),
            group("downstairs", "Downstairs", listOf("living", "kitchen", "gone")),
        ),
        routes = emptyList(),
        sources = emptyList(),
        masterMuted = false,
    )

    private val content = ShareSelectionBuilder.build(sample, excluded = setOf("room:bedroom"))

    @Test
    fun roomsAndGroupsAreEachSortedByName() {
        assertEquals(listOf("Bedroom", "Kitchen", "Living Room", "Office", "Patio"), content.rooms.map { it.name })
        assertEquals(listOf("Downstairs", "Everywhere"), content.groups.map { it.name })
    }

    @Test
    fun equalNamesAreOrderedById() {
        val twins = sample.copy(rooms = listOf(room("b", "Attic"), room("a", "Attic")))
        assertEquals(
            listOf("a", "b"),
            ShareSelectionBuilder.build(twins, emptySet()).rooms.map { (it.key.target as Target.Room).id },
        )
    }

    @Test
    fun onlyGroupsNameTheirRoomsInTheGroupsOrder() {
        assertEquals(List(5) { emptyList<String>() }, content.rooms.map { it.memberNames })
        assertEquals(listOf("Living Room", "Kitchen"), content.groups.first().memberNames)
    }

    @Test
    fun selectedIsNotExcludedAndTurnedOffIsNotEnabled() {
        val bedroom = content.rooms.single { it.name == "Bedroom" }
        val patio = content.rooms.single { it.name == "Patio" }
        assertEquals(false to false, bedroom.selected to bedroom.turnedOff)
        assertEquals(true to true, patio.selected to patio.turnedOff)
        assertEquals(ShareTargetKey(Target.Room("patio")), patio.key)
    }

    @Test
    fun theCountIsOfSwitchesThatAreOn() {
        assertEquals(6, content.selectedCount)
        assertEquals(7, content.total)
    }
}
