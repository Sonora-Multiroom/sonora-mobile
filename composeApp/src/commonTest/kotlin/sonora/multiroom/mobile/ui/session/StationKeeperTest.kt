package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.data.HubError
import sonora.multiroom.mobile.data.HubResult
import sonora.multiroom.mobile.data.InMemoryHubAddressStore
import sonora.multiroom.mobile.data.RefusalReason
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.SourceOrigin
import sonora.multiroom.mobile.domain.snapshot
import sonora.multiroom.mobile.domain.source
import sonora.multiroom.mobile.ui.KeepFailure
import sonora.multiroom.mobile.ui.rooms.FakeFactory
import sonora.multiroom.mobile.ui.rooms.unreachable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StationKeeperTest {
    private val address = HubAddress("http://hub:8080")
    private val station = source("run", "Jazz", SourceOrigin.Runtime, "radiobrowser://u1")
    private val notKept = snapshot(sources = listOf(station))
    private val kept = snapshot(sources = listOf(station.copy(origin = SourceOrigin.Kept, uri = "radiobrowser://U1#x")))
    private val screen = "screen-a"

    private class Setup(
        val keeper: StationKeeper,
        val session: HubSession,
        val factory: FakeFactory,
        val store: InMemoryHubAddressStore,
        val posted: MutableList<String>,
    ) {
        val repo get() = factory.last
        val keeping get() = keeper.keeping.value
        val failures get() = keeper.failures.value
        val requests get() = repo.calls.count { it.name == "keepSource" }
    }

    private fun TestScope.setup(acquire: Boolean = true): Setup {
        val factory = FakeFactory { currentTime }
        val store = InMemoryHubAddressStore(address)
        val session = HubSession(store, factory, backgroundScope, now = { currentTime })
        val messages = AppMessages()
        val posted = mutableListOf<String>()
        backgroundScope.launch { messages.messages.collect { posted += it } }
        runCurrent()
        factory.last.snapshotResult = { HubResult.Ok(notKept) }
        if (acquire) session.acquire()
        runCurrent()
        return Setup(StationKeeper(backgroundScope, session, messages), session, factory, store, posted)
    }

    @Test
    fun successHoldsTheIdUntilALaterReadAndReportsNothing() = runTest {
        val s = setup()
        s.repo.snapshotDelayMs = 100
        s.keeper.keep(station, screen); runCurrent()
        assertEquals(setOf("run"), s.keeping)
        advanceTimeBy(101); runCurrent()
        assertTrue(s.keeping.isEmpty())
        assertTrue(s.failures.isEmpty())
        assertTrue(s.posted.isEmpty())
    }

    @Test
    fun successWithoutAReadLetsGoAfterFiveSeconds() = runTest {
        val s = setup(acquire = false)
        s.keeper.keep(station, screen); runCurrent()
        advanceTimeBy(4_999); runCurrent()
        assertEquals(setOf("run"), s.keeping)
        advanceTimeBy(2); runCurrent()
        assertTrue(s.keeping.isEmpty())
        assertTrue(s.failures.isEmpty())
    }

    @Test
    fun eachRefusalIsReportedOnceWithARefresh() = runTest {
        val refusals = listOf(
            HubError.Rejected(409, null, RefusalReason.INPUT_STORE_FULL) to KeepFailure.NoRoom,
            HubError.Rejected(400, null) to KeepFailure.CouldNotKeep("Jazz"),
            HubError.Rejected(404, null) to KeepFailure.CouldNotKeep("Jazz"),
            HubError.Rejected(500, null) to KeepFailure.CouldNotKeep("Jazz"),
        )
        for ((error, failure) in refusals) {
            val s = setup()
            val reads = s.repo.snapshotCalls
            s.repo.actionResult = { HubResult.Err(error) }
            s.keeper.keep(station, screen); runCurrent()
            assertTrue(s.keeping.isEmpty())
            assertEquals(mapOf<Any, KeepFailure>(screen to failure), s.failures)
            assertEquals(reads + 1, s.repo.snapshotCalls)
            advanceTimeBy(10_000); runCurrent()
            assertEquals(1, s.requests)
        }
    }

    @Test
    fun aLostAnswerThatWasKeptReportsNothing() = runTest {
        val s = setup()
        s.repo.actionResult = { unreachable }
        s.repo.snapshotResult = { HubResult.Ok(kept) }
        s.keeper.keep(station, screen); runCurrent()
        assertTrue(s.keeping.isEmpty())
        assertTrue(s.failures.isEmpty())
        assertEquals(1, s.requests)
    }

    @Test
    fun aLostAnswerThatWasNotKeptIsAFailure() = runTest {
        for (error in listOf(HubError.Unreachable, HubError.Unexpected)) {
            val s = setup()
            s.repo.actionResult = { HubResult.Err(error) }
            s.keeper.keep(station, screen); runCurrent()
            assertEquals(mapOf<Any, KeepFailure>(screen to KeepFailure.CouldNotKeep("Jazz")), s.failures)
        }
    }

    @Test
    fun aLostAnswerWithNoReadIsAFailure() = runTest {
        val s = setup(acquire = false)
        s.repo.actionResult = { unreachable }
        s.keeper.keep(station, screen); runCurrent()
        assertEquals(setOf("run"), s.keeping)
        advanceTimeBy(5_001); runCurrent()
        assertEquals(mapOf<Any, KeepFailure>(screen to KeepFailure.CouldNotKeep("Jazz")), s.failures)
        assertTrue(s.keeping.isEmpty())
    }

    @Test
    fun aSecondKeepWhileOneRunsSendsNothing() = runTest {
        val s = setup()
        s.repo.actionDelayMs = 100
        s.keeper.keep(station, screen); runCurrent()
        s.keeper.keep(station, "screen-b"); runCurrent()
        assertEquals(1, s.requests)
    }

    @Test
    fun aFailureWaitsForItsOwnerUntilConsumed() = runTest {
        val s = setup()
        s.repo.actionResult = { HubResult.Err(HubError.Rejected(404, null)) }
        s.keeper.keep(station, screen); runCurrent()
        s.keeper.consume("screen-b")
        assertEquals(setOf<Any>(screen), s.failures.keys)
        s.keeper.consume(screen)
        assertTrue(s.failures.isEmpty())
        s.keeper.detach(screen); runCurrent()
        assertTrue(s.posted.isEmpty())
    }

    @Test
    fun detachedBeforeTheAnswerTheFailureNamesTheStationElsewhere() = runTest {
        val s = setup()
        s.repo.actionDelayMs = 100
        s.repo.actionResult = { HubResult.Err(HubError.Rejected(404, null)) }
        s.keeper.keep(station, screen); runCurrent()
        s.keeper.detach(screen)
        advanceTimeBy(101); runCurrent()
        assertTrue(s.failures.isEmpty())
        assertEquals(listOf("Couldn't keep Jazz"), s.posted)
    }

    @Test
    fun detachedWithAFailureNotConsumedYetPostsIt() = runTest {
        val s = setup()
        s.repo.actionResult = { HubResult.Err(HubError.Rejected(404, null)) }
        s.keeper.keep(station, screen); runCurrent()
        s.keeper.detach(screen); runCurrent()
        assertTrue(s.failures.isEmpty())
        assertEquals(listOf("Couldn't keep Jazz"), s.posted)
    }

    @Test
    fun anotherHubEmptiesTheStateAndDropsTheLateAnswer() = runTest {
        val s = setup()
        s.repo.actionDelayMs = 100
        s.repo.actionResult = { HubResult.Err(HubError.Rejected(404, null)) }
        s.keeper.keep(station, screen); runCurrent()
        s.store.save(HubAddress("http://other:8080")); runCurrent()
        assertTrue(s.keeping.isEmpty())
        advanceTimeBy(10_000); runCurrent()
        assertTrue(s.failures.isEmpty())
        assertTrue(s.posted.isEmpty())
        assertNull(s.failures[screen])
    }

    @Test
    fun aLostAnswerWithNoLaterReadTrustsAKeptStateAlreadyReceived() = runTest {
        val s = setup()
        s.repo.actionDelayMs = 100
        s.repo.actionResult = { unreachable }
        s.keeper.keep(station, screen); runCurrent()
        s.repo.snapshotResult = { HubResult.Ok(kept) }
        s.session.requestRefresh(); runCurrent()
        s.repo.snapshotResult = { unreachable }
        advanceTimeBy(10_000); runCurrent()
        assertTrue(s.keeping.isEmpty())
        assertTrue(s.failures.isEmpty())
    }
}
