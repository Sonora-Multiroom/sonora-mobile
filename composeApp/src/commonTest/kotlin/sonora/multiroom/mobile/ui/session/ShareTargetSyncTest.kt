package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.data.HubResult
import sonora.multiroom.mobile.data.InMemoryHubAddressStore
import sonora.multiroom.mobile.data.InMemoryShareSelectionStore
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.HubSnapshot
import sonora.multiroom.mobile.domain.Room
import sonora.multiroom.mobile.domain.ShareTargetKey
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.domain.hubKeyOf
import sonora.multiroom.mobile.ui.rooms.FakeFactory
import sonora.multiroom.mobile.ui.rooms.unreachable
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ShareTargetSyncTest {
    private val address = HubAddress("http://hub:8080")
    private val key = hubKeyOf(address)

    private fun room(id: String, name: String, enabled: Boolean = true) =
        Room(id, name, 50, muted = false, enabled = enabled, available = true)

    private fun snapshot(vararg rooms: Room) =
        HubSnapshot(rooms.toList(), emptyList(), emptyList(), emptyList(), masterMuted = false)

    private val two = snapshot(room("a", "Attic"), room("b", "Bedroom"))

    private class Setup(
        val session: HubSession,
        val factory: FakeFactory,
        val publisher: FakeShareTargetPublisher,
        val store: InMemoryHubAddressStore,
        val selections: InMemoryShareSelectionStore,
    ) {
        var answer: HubSnapshot? = null
        val names get() = publisher.published.map { list -> list.map { it.name } }
    }

    private fun TestScope.setup(
        snapshot: HubSnapshot? = two,
        address: HubAddress? = this@ShareTargetSyncTest.address,
        publisher: FakeShareTargetPublisher = FakeShareTargetPublisher(),
        selections: InMemoryShareSelectionStore = InMemoryShareSelectionStore(),
    ): Setup {
        val factory = FakeFactory { currentTime }
        factory.onCreate = { repo -> repo.snapshotResult = { snapshot?.let { HubResult.Ok(it) } ?: unreachable } }
        val store = InMemoryHubAddressStore(address)
        val session = HubSession(store, factory, backgroundScope, now = { currentTime })
        ShareTargetSync(backgroundScope, session, publisher, selections)
        runCurrent()
        session.acquire(); runCurrent()
        return Setup(session, factory, publisher, store, selections)
    }

    private fun TestScope.next(s: Setup, snapshot: HubSnapshot) {
        s.factory.last.snapshotResult = { HubResult.Ok(snapshot) }
        s.session.requestRefresh()
        runCurrent()
    }

    @Test
    fun theFirstSnapshotIsPublishedWithItsIds() = runTest {
        val s = setup()
        assertEquals(
            listOf(listOf(PublishedShareTarget("$key:room:a", "Attic"), PublishedShareTarget("$key:room:b", "Bedroom"))),
            s.publisher.published,
        )
        s.session.release()
    }

    @Test
    fun aRenameAnAdditionAndATurnedOffRoomRepublish() = runTest {
        val s = setup()
        next(s, snapshot(room("a", "Loft"), room("b", "Bedroom")))
        next(s, snapshot(room("a", "Loft"), room("b", "Bedroom"), room("c", "Cellar")))
        next(s, snapshot(room("a", "Loft", enabled = false), room("b", "Bedroom"), room("c", "Cellar")))
        next(s, snapshot(room("a", "Loft"), room("b", "Bedroom"), room("c", "Cellar")))
        assertEquals(
            listOf(
                listOf("Attic", "Bedroom"),
                listOf("Bedroom", "Loft"),
                listOf("Bedroom", "Cellar", "Loft"),
                listOf("Bedroom", "Cellar"),
                listOf("Bedroom", "Cellar", "Loft"),
            ),
            s.names,
        )
        s.session.release()
    }

    @Test
    fun anUnchangedSnapshotAndANewOrderAloneDoNotRepublish() = runTest {
        val s = setup()
        next(s, two)
        next(s, snapshot(room("b", "Bedroom"), room("a", "Attic")))
        assertEquals(1, s.publisher.published.size)
        s.session.release()
    }

    @Test
    fun noMoreThanTheMaximumIsPublishedAndAChangeBeyondItIsNoChange() = runTest {
        val s = setup(publisher = FakeShareTargetPublisher(maxCount = 1))
        assertEquals(listOf(listOf("Attic")), s.names)
        next(s, snapshot(room("a", "Attic"), room("b", "Balcony")))
        assertEquals(1, s.publisher.published.size)
        s.session.release()
    }

    @Test
    fun aRefusedPublishIsTriedAgainAtTheNextState() = runTest {
        val publisher = FakeShareTargetPublisher().apply { accepts = false }
        val s = setup(publisher = publisher)
        publisher.accepts = true
        next(s, two)
        next(s, two)
        assertEquals(2, publisher.published.size)
        s.session.release()
    }

    @Test
    fun withoutAnAddressThePublishedOnesAreRemoved() = runTest {
        val s = setup(address = null)
        assertEquals(1, s.publisher.clears)
        assertEquals(0, s.publisher.published.size)
        s.session.release()
    }

    @Test
    fun anUnreachableHubClearsAndPublishesNothing() = runTest {
        val s = setup(snapshot = null)
        advanceTimeBy(10_000); runCurrent()
        assertEquals(0, s.publisher.published.size)
        assertEquals(0, s.publisher.clears)
        s.session.release()
    }

    @Test
    fun aHubThatGoesAwayLeavesTheTargetsAsTheyAre() = runTest {
        val s = setup()
        s.factory.last.snapshotResult = { unreachable }
        s.session.requestRefresh(); runCurrent()
        advanceTimeBy(10_000); runCurrent()
        assertEquals(1, s.publisher.published.size)
        assertEquals(0, s.publisher.clears)
        s.session.release()
    }

    @Test
    fun anotherHubsTargetsReplaceTheOldOnesOnceItHasBeenRead() = runTest {
        val s = setup()
        val other = HubAddress("http://other:8080")
        s.store.save(other); runCurrent()
        assertEquals(2, s.publisher.published.size)
        assertEquals("${hubKeyOf(other)}:room:a", s.publisher.published.last().first().id)
        assertEquals(0, s.publisher.clears)
        s.session.release()
    }

    // ---- The selection ---------------------------------------------------------------------------

    private val attic = ShareTargetKey(Target.Room("a"))
    private val bedroom = ShareTargetKey(Target.Room("b"))

    @Test
    fun switchingOneOffRepublishesWithoutItAndOnAgainWithIt() = runTest {
        val s = setup()
        s.selections.setSelected(address, attic, false); runCurrent()
        s.selections.setSelected(address, attic, true); runCurrent()
        assertEquals(listOf(listOf("Attic", "Bedroom"), listOf("Bedroom"), listOf("Attic", "Bedroom")), s.names)
        s.session.release()
    }

    @Test
    fun theUsedOnesComeFirstButANewOrderAloneDoesNotRepublish() = runTest {
        val s = setup()
        s.selections.recordUse(address, bedroom); runCurrent()
        assertEquals(1, s.publisher.published.size)
        next(s, snapshot(room("a", "Attic"), room("b", "Bedroom"), room("c", "Cellar")))
        assertEquals(listOf("Bedroom", "Attic", "Cellar"), s.names.last())
        s.session.release()
    }

    @Test
    fun aUseThatBringsATargetWithinTheMaximumRepublishes() = runTest {
        val s = setup(publisher = FakeShareTargetPublisher(maxCount = 1))
        s.selections.recordUse(address, bedroom); runCurrent()
        assertEquals(listOf(listOf("Attic"), listOf("Bedroom")), s.names)
        s.session.release()
    }
}
