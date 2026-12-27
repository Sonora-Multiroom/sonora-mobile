package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.domain.Room
import sonora.multiroom.mobile.domain.HubChange
import sonora.multiroom.mobile.data.HubError
import sonora.multiroom.mobile.data.HubRepository
import sonora.multiroom.mobile.data.HubRepositoryFactory
import sonora.multiroom.mobile.data.HubResult
import sonora.multiroom.mobile.data.InMemoryHubAddressStore
import sonora.multiroom.mobile.data.StreamEnd
import sonora.multiroom.mobile.data.StreamSignal
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.HubSnapshot
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.ui.rooms.FakeFactory
import sonora.multiroom.mobile.ui.rooms.oneRoomSnapshot
import sonora.multiroom.mobile.ui.rooms.unreachable
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Counts what the session asks of the hub, without ever answering usefully. */
private class CountingFactory : HubRepositoryFactory {
    val created = mutableListOf<HubAddress>()
    var calls = 0

    override fun create(address: HubAddress): HubRepository {
        created += address
        return object : HubRepository {
            private fun fail(): HubResult.Err {
                calls++
                return HubResult.Err(HubError.Unreachable)
            }

            override suspend fun snapshot(): HubResult<HubSnapshot> = fail()
            override fun events(clientId: String) = flow<StreamSignal> {
                calls++
                emit(StreamSignal.Ended(StreamEnd.Failed))
            }
            override suspend fun setRoomVolume(roomId: String, volume: Int) = fail()
            override suspend fun stopRoute(routeId: String) = fail()
            override suspend fun setRoutePaused(routeId: String, paused: Boolean) = fail()
            override suspend fun setMasterMute(muted: Boolean) = fail()
            override suspend fun setRoomMute(roomId: String, muted: Boolean) = fail()
            override suspend fun setGroupMute(groupId: String, muted: Boolean) = fail()
            override suspend fun setRoomEnabled(roomId: String, enabled: Boolean) = fail()
            override suspend fun setGroupEnabled(groupId: String, enabled: Boolean) = fail()
            override suspend fun setSourceEnabled(sourceId: String, enabled: Boolean) = fail()
            override suspend fun removeSource(sourceId: String) = fail()
            override suspend fun keepSource(sourceId: String) = fail()
            override suspend fun countRooms() = fail()
            override suspend fun extensions() = fail()
            override suspend fun transferRoute(routeId: String, target: Target) = fail()
            override suspend fun startSource(inputId: String, target: Target) = fail()
            override suspend fun playLink(uri: String, target: Target) = fail()
            override suspend fun searchStations(query: sonora.multiroom.mobile.domain.StationQuery, offset: Int) = fail()
            override suspend fun radioCountries() = fail()
            override suspend fun radioLanguages() = fail()
            override suspend fun radioTags(name: String?, offset: Int) = fail()
        }
    }
}

class HubSessionTest {
    private val address = HubAddress("http://hub:8080")

    private class Setup(val session: HubSession, val factory: FakeFactory, val store: InMemoryHubAddressStore) {
        val repo get() = factory.last
    }

    private fun TestScope.setup(address: HubAddress? = this@HubSessionTest.address, follow: Boolean = false): Setup {
        val factory = FakeFactory { currentTime }
        if (follow) factory.onCreate = { it.followStream() }
        val store = InMemoryHubAddressStore(address)
        // `now` is offset from the scheduler so lastSuccessAt is distinguishable from 0.
        val session = HubSession(store, factory, backgroundScope, now = { 1_000L + currentTime })
        // Let the session read the saved address and create its repository.
        runCurrent()
        return Setup(session, factory, store)
    }

    private fun Setup.connected(): SessionState.Connected {
        val s = session.state.value
        assertIs<SessionState.Connected>(s)
        return s
    }

    // ---- Moved from the 001 Rooms polling tests --------------------------------------------

    @Test
    fun firstRefreshIsImmediateThenEvery2500ms() = runTest {
        val s = setup()
        s.session.acquire()
        runCurrent()
        assertEquals(listOf(0L), s.repo.snapshotTimes)
        advanceTimeBy(2500); runCurrent()
        advanceTimeBy(2500); runCurrent()
        assertEquals(listOf(0L, 2500L, 5000L), s.repo.snapshotTimes)
        assertEquals(Connection.Live, s.connected().connection)
        assertNotNull(s.connected().snapshot)
        s.session.release()
    }

    @Test
    fun aSlowRefreshNeverOverlapsTheNextOne() = runTest {
        val s = setup()
        s.session.acquire()
        runCurrent()
        s.repo.snapshotDelayMs = 4000
        advanceTimeBy(20_000); runCurrent()
        assertEquals(1, s.repo.maxConcurrentSnapshots)
        s.session.release()
    }

    @Test
    fun aRefreshTakingFourSecondsDelaysTheNextInsteadOfPilingUp() = runTest {
        val s = setup()
        s.repo.snapshotDelayMs = 4000
        s.session.acquire()
        advanceTimeBy(7000); runCurrent()
        // 0..4000 refresh, then 2500 wait, next at 6500.
        assertEquals(listOf(0L, 6500L), s.repo.snapshotTimes)
        assertEquals(1, s.repo.maxConcurrentSnapshots)
        s.session.release()
    }

    @Test
    fun firstFailureWithoutASnapshotIsUnreachableWithNoSnapshot() = runTest {
        val s = setup()
        s.repo.snapshotResult = { unreachable }
        s.session.acquire()
        runCurrent()
        assertEquals(Connection.Unreachable(null), s.connected().connection)
        assertNull(s.connected().snapshot)
        s.session.release()
    }

    @Test
    fun failureAfterSuccessKeepsTheSnapshotAndRemembersWhenItLastWorked() = runTest {
        val s = setup()
        s.session.acquire()
        runCurrent()
        val snapshot = s.connected().snapshot
        assertNotNull(snapshot)
        s.repo.snapshotResult = { unreachable }
        advanceTimeBy(2500); runCurrent()
        assertEquals(Connection.Unreachable(lastSuccessAt = 1_000L), s.connected().connection)
        assertEquals(snapshot, s.connected().snapshot)
        s.session.release()
    }

    @Test
    fun successAfterUnreachableIsLiveAgain() = runTest {
        val s = setup()
        s.repo.snapshotResult = { unreachable }
        s.session.acquire()
        runCurrent()
        s.repo.snapshotResult = { HubResult.Ok(oneRoomSnapshot) }
        advanceTimeBy(2500); runCurrent()
        assertEquals(Connection.Live, s.connected().connection)
        assertNotNull(s.connected().snapshot)
        s.session.release()
    }

    @Test
    fun noRequestsWhileReleasedAndAnImmediateRefreshOnReturn() = runTest {
        val s = setup()
        s.session.acquire()
        runCurrent()
        s.session.release()
        val before = s.repo.snapshotCalls
        advanceTimeBy(60_000); runCurrent()
        assertEquals(before, s.repo.snapshotCalls)

        s.session.acquire()
        runCurrent()
        assertEquals(before + 1, s.repo.snapshotCalls)
        assertEquals(60_000L, s.repo.snapshotTimes.last())
        s.session.release()
    }

    @Test
    fun anAddressChangeRestartsPollingAgainstTheNewRepository() = runTest {
        val s = setup()
        s.session.acquire()
        runCurrent()
        val old = s.repo
        advanceTimeBy(1000)

        val other = HubAddress("http://other:8080")
        s.store.save(other)
        runCurrent()

        val fresh = s.factory.repositories.getValue(other)
        assertEquals(listOf(1000L), fresh.snapshotTimes)
        val oldCalls = old.snapshotCalls
        advanceTimeBy(10_000); runCurrent()
        assertEquals(oldCalls, old.snapshotCalls)
        assertEquals(other, s.connected().address)
        s.session.release()
    }

    @Test
    fun requestRefreshWhileARefreshIsInFlightNeverOverlapsAndFollowsRightAfter() = runTest {
        val s = setup()
        s.repo.snapshotDelayMs = 1000
        s.session.acquire()
        runCurrent()
        advanceTimeBy(500)
        s.session.requestRefresh()
        advanceTimeBy(500); runCurrent()
        // The first refresh ends at 1000 and the signal starts exactly one more right away.
        assertEquals(listOf(0L, 1000L), s.repo.snapshotTimes)
        assertEquals(1, s.repo.maxConcurrentSnapshots)
        advanceTimeBy(1000); runCurrent()
        // That one ends at 2000, then the normal 2500 ms wait: nothing before 4500.
        advanceTimeBy(2400); runCurrent()
        assertEquals(listOf(0L, 1000L), s.repo.snapshotTimes)
        advanceTimeBy(100); runCurrent()
        assertEquals(listOf(0L, 1000L, 4500L), s.repo.snapshotTimes)
        s.session.release()
    }

    @Test
    fun requestRefreshDuringTheWaitRefreshesNowAndRestartsTheInterval() = runTest {
        val s = setup()
        s.session.acquire()
        runCurrent()
        advanceTimeBy(1000)
        s.session.requestRefresh()
        runCurrent()
        assertEquals(listOf(0L, 1000L), s.repo.snapshotTimes)
        advanceTimeBy(2499); runCurrent()
        assertEquals(2, s.repo.snapshotCalls)
        advanceTimeBy(1); runCurrent()
        assertEquals(listOf(0L, 1000L, 3500L), s.repo.snapshotTimes)
        s.session.release()
    }

    @Test
    fun requestRefreshAfterReleaseDoesNothingUntilTheNextAcquire() = runTest {
        val s = setup()
        s.session.acquire()
        runCurrent()
        s.session.release()
        val before = s.repo.snapshotCalls
        s.session.requestRefresh()
        advanceUntilIdle()
        assertEquals(before, s.repo.snapshotCalls)
        s.session.acquire()
        runCurrent()
        // The stale signal is drained: exactly one refresh for the acquire, not two.
        assertEquals(before + 1, s.repo.snapshotCalls)
        s.session.release()
    }

    // ---- Moved from the 001 Rooms address tests ---------------------------------------------

    @Test
    fun withoutAnAddressNothingIsRequestedEvenAfterThirtySeconds() = runTest {
        val factory = CountingFactory()
        val session = HubSession(InMemoryHubAddressStore(), factory, backgroundScope)
        session.acquire()
        runCurrent()
        advanceTimeBy(30_000)
        assertEquals(SessionState.NoAddress, session.state.value)
        assertEquals(0, factory.calls)
        assertEquals(emptyList(), factory.created)
        assertNull(session.repository)
    }

    @Test
    fun savingAnAddressMovesToConnectedAndCreatesARepositoryForIt() = runTest {
        val factory = CountingFactory()
        val store = InMemoryHubAddressStore()
        val session = HubSession(store, factory, backgroundScope)
        runCurrent()
        assertEquals(SessionState.NoAddress, session.state.value)

        val address = HubAddress("http://multiroom.lan:8080")
        store.save(address)
        runCurrent()

        val state = session.state.value
        assertIs<SessionState.Connected>(state)
        assertEquals(address, state.address)
        assertEquals(Connection.Loading, state.connection)
        assertEquals(listOf(address), factory.created)
    }

    @Test
    fun aSavedAddressIsPickedUpAtStart() = runTest {
        val address = HubAddress("http://multiroom.lan:8080")
        val session = HubSession(InMemoryHubAddressStore(address), CountingFactory(), backgroundScope)
        runCurrent()
        val state = session.state.value
        assertIs<SessionState.Connected>(state)
        assertEquals(address, state.address)
    }

    // ---- Holder counting ---------------------------------------------------------------------

    @Test
    fun withNoHolderNothingIsRequested() = runTest {
        val s = setup()
        advanceTimeBy(30_000); runCurrent()
        assertEquals(0, s.repo.snapshotCalls)
    }

    @Test
    fun isHeldWhileAnyScreenHoldsTheSession() = runTest {
        val s = setup()
        assertFalse(s.session.isHeld)
        s.session.acquire()
        s.session.acquire()
        s.session.release()
        assertTrue(s.session.isHeld)
        s.session.release()
        assertFalse(s.session.isHeld)
    }

    @Test
    fun acquireFromZeroRefreshesImmediately() = runTest {
        val s = setup()
        advanceTimeBy(7_000)
        s.session.acquire()
        runCurrent()
        assertEquals(listOf(7_000L), s.repo.snapshotTimes)
        s.session.release()
    }

    @Test
    fun twoAcquiresAndOneReleaseStillPoll() = runTest {
        val s = setup()
        s.session.acquire()
        s.session.acquire()
        runCurrent()
        // The second acquire does not restart the loop: still one immediate refresh.
        assertEquals(listOf(0L), s.repo.snapshotTimes)
        s.session.release()
        advanceTimeBy(2500); runCurrent()
        assertEquals(listOf(0L, 2500L), s.repo.snapshotTimes)
        s.session.release()
        val before = s.repo.snapshotCalls
        advanceTimeBy(30_000); runCurrent()
        assertEquals(before, s.repo.snapshotCalls)
    }

    @Test
    fun releaseToZeroCancelsARefreshInFlight() = runTest {
        val s = setup()
        s.repo.snapshotDelayMs = 3000
        s.session.acquire()
        runCurrent()
        advanceTimeBy(1000)
        assertEquals(1, s.repo.concurrentSnapshots)
        s.session.release()
        advanceTimeBy(1_000); runCurrent()
        assertEquals(0, s.repo.concurrentSnapshots)
        advanceTimeBy(10_000); runCurrent()
        assertNull(s.connected().snapshot)
        assertEquals(1, s.repo.snapshotCalls)
    }

    @Test
    fun anAddressChangeClearsTheSnapshot() = runTest {
        val s = setup()
        s.session.acquire()
        runCurrent()
        assertNotNull(s.connected().snapshot)
        // Released, so the new address is not refreshed and cannot refill the snapshot.
        s.session.release()
        val other = HubAddress("http://other:8080")
        s.store.save(other)
        runCurrent()
        assertNull(s.connected().snapshot)
        assertEquals(other, s.connected().address)
    }

    // ---- Sequence numbers (research R1) --------------------------------------------------------

    @Test
    fun startedSeqIncrementsJustBeforeEachRefreshAndTheStateCarriesTheSeqOfItsResult() = runTest {
        val s = setup()
        assertEquals(0L, s.session.startedSeq)
        s.repo.snapshotDelayMs = 1000
        s.session.acquire()
        runCurrent()
        assertEquals(1L, s.session.startedSeq)
        assertEquals(0L, s.connected().refreshSeq)
        advanceTimeBy(1000); runCurrent()
        assertEquals(1L, s.connected().refreshSeq)
        advanceTimeBy(2500); runCurrent()
        assertEquals(2L, s.session.startedSeq)
        advanceTimeBy(1000); runCurrent()
        assertEquals(2L, s.connected().refreshSeq)
        s.session.release()
    }

    @Test
    fun aRefreshInFlightWhenAFenceIsCapturedDoesNotPassIt() = runTest {
        val s = setup()
        s.repo.snapshotDelayMs = 1000
        s.session.acquire()
        runCurrent()
        val captured = s.session.startedSeq
        advanceTimeBy(1000); runCurrent()
        // The refresh that was running when the fence was captured carries refreshSeq == captured.
        assertEquals(captured, s.connected().refreshSeq)
        assertTrue(s.connected().refreshSeq <= captured)

        advanceTimeBy(2500); runCurrent()
        advanceTimeBy(1000); runCurrent()
        // The next refresh started after the fence and passes it.
        assertTrue(s.connected().refreshSeq > captured)
        s.session.release()
    }

    @Test
    fun aFailedRefreshDoesNotChangeTheSeqOfTheKeptSnapshot() = runTest {
        val s = setup()
        s.session.acquire()
        runCurrent()
        val seq = s.connected().refreshSeq
        s.repo.snapshotResult = { unreachable }
        advanceTimeBy(2500); runCurrent()
        assertEquals(seq, s.connected().refreshSeq)
        s.session.release()
    }

    // ---- awaitFreshSnapshot (003, research R7/R8) ------------------------------------------------

    private fun muted(on: Boolean) = oneRoomSnapshot.copy(masterMuted = on)

    @Test
    fun awaitFreshSnapshotRefreshesAndReturnsTheNewResult() = runTest {
        val s = setup()
        s.repo.snapshotResult = { HubResult.Ok(muted(false)) }
        s.session.acquire(); runCurrent()
        val before = s.repo.snapshotCalls
        s.repo.snapshotResult = { HubResult.Ok(muted(true)) }
        var result: HubSnapshot? = null
        backgroundScope.launch { result = s.session.awaitFreshSnapshot() }
        runCurrent()
        assertEquals(before + 1, s.repo.snapshotCalls)
        assertEquals(true, result?.masterMuted)
        s.session.release()
    }

    @Test
    fun awaitFreshSnapshotIgnoresARefreshAlreadyInFlight() = runTest {
        val s = setup()
        s.repo.snapshotResult = { HubResult.Ok(muted(false)) }
        s.session.acquire(); runCurrent()
        // A slow refresh is running; the answer of the first one that STARTS after the call is wanted.
        s.repo.snapshotDelayMs = 500
        s.repo.snapshotResult = { HubResult.Ok(muted(s.repo.snapshotCalls >= 3)) }
        s.session.requestRefresh(); runCurrent()
        assertEquals(2, s.repo.snapshotCalls)
        var result: HubSnapshot? = null
        backgroundScope.launch { result = s.session.awaitFreshSnapshot() }
        runCurrent()
        advanceTimeBy(501); runCurrent()
        assertNull(result)
        advanceTimeBy(501); runCurrent()
        assertEquals(3, s.repo.snapshotCalls)
        assertEquals(true, result?.masterMuted)
        s.session.release()
    }

    @Test
    fun awaitFreshSnapshotIsNullAfterTheTimeoutWhenRefreshesFail() = runTest {
        val s = setup()
        s.repo.snapshotResult = { HubResult.Ok(muted(false)) }
        s.session.acquire(); runCurrent()
        s.repo.snapshotResult = { unreachable }
        var result: HubSnapshot? = muted(true)
        var finishedAt = -1L
        backgroundScope.launch { result = s.session.awaitFreshSnapshot(5000); finishedAt = currentTime }
        advanceTimeBy(4_999); runCurrent()
        assertEquals(-1L, finishedAt)
        advanceTimeBy(2); runCurrent()
        assertNull(result)
        assertEquals(5000L, finishedAt)
        s.session.release()
    }

    @Test
    fun awaitFreshSnapshotIsNullWhenNoScreenHoldsTheSession() = runTest {
        val s = setup()
        var result: HubSnapshot? = muted(true)
        backgroundScope.launch { result = s.session.awaitFreshSnapshot(5000) }
        advanceTimeBy(5_001); runCurrent()
        assertNull(result)
        assertEquals(0, s.repo.snapshotCalls)
    }

    // ---- Following the stream (MOB-010) ----------------------------------------------------------

    private fun Setup.open() = repo.send(StreamSignal.Opened)
    private fun Setup.change(change: HubChange) = repo.send(StreamSignal.Change(change))

    /** Ends the newest stream and lets the session react. */
    private fun TestScope.lose(s: Setup, end: StreamEnd) {
        s.repo.send(StreamSignal.Ended(end))
        runCurrent()
    }

    private fun TestScope.opened(s: Setup) {
        s.open()
        runCurrent()
    }

    /** A held session on an open stream that has read the state once. */
    private fun TestScope.following(): Setup {
        val s = setup(follow = true)
        s.session.acquire(); runCurrent()
        opened(s)
        return s
    }

    private fun roomVolume(volume: Int) = HubChange.RoomUpdated(Room("a", "A", volume, muted = false, enabled = true, available = true))
    private fun Setup.shownVolume() = connected().snapshot?.rooms?.single()?.volume

    @Test
    fun nothingIsReadBeforeTheStreamOpensThenExactlyOnce() = runTest {
        val s = setup(follow = true)
        s.session.acquire(); runCurrent()
        assertEquals(1, s.repo.streamCalls)
        assertEquals(0, s.repo.snapshotCalls)
        opened(s)
        assertEquals(1, s.repo.snapshotCalls)
        assertEquals(Connection.Live, s.connected().connection)
        repeat(120) {
            advanceTimeBy(5_000); runCurrent()
        }
        assertEquals(1, s.repo.snapshotCalls)
        assertEquals(1, s.repo.streamCalls)
        s.session.release()
    }

    @Test
    fun aChangeUpdatesTheSnapshotAndLeavesTheRefreshSeq() = runTest {
        val s = following()
        val seq = s.connected().refreshSeq
        s.change(roomVolume(65)); runCurrent()
        assertEquals(65, s.shownVolume())
        assertEquals(seq, s.connected().refreshSeq)
        assertEquals(1, s.repo.snapshotCalls)
        s.session.release()
    }

    @Test
    fun anUnreadableReportCausesOneFullRead() = runTest {
        val s = following()
        s.change(HubChange.Unreadable); runCurrent()
        assertEquals(2, s.repo.snapshotCalls)
        advanceTimeBy(60_000); runCurrent()
        assertEquals(2, s.repo.snapshotCalls)
        s.session.release()
    }

    @Test
    fun requestRefreshWhileFollowingReadsOnceAndPassesTheFence() = runTest {
        val s = following()
        s.repo.snapshotResult = { HubResult.Ok(muted(true)) }
        var result: HubSnapshot? = null
        backgroundScope.launch { result = s.session.awaitFreshSnapshot() }
        runCurrent()
        assertEquals(2, s.repo.snapshotCalls)
        assertEquals(true, result?.masterMuted)
        advanceTimeBy(60_000); runCurrent()
        assertEquals(2, s.repo.snapshotCalls)
        s.session.release()
    }

    @Test
    fun changesSentWhileAReadRunsAreAppliedOnTopOfItAndPublishedOnce() = runTest {
        val s = setup(follow = true)
        s.repo.snapshotDelayMs = 1_000
        s.session.acquire(); runCurrent()
        val published = mutableListOf<Int?>()
        backgroundScope.launch {
            s.session.state.collect { state -> (state as? SessionState.Connected)?.snapshot?.let { published += it.rooms.single().volume } }
        }
        opened(s)
        advanceTimeBy(500); runCurrent()
        s.change(roomVolume(20))
        s.change(roomVolume(30))
        runCurrent()
        assertEquals(emptyList(), published)
        advanceTimeBy(501); runCurrent()
        assertEquals(listOf<Int?>(30), published)
        assertEquals(1, s.repo.maxConcurrentSnapshots)
        s.session.release()
    }

    @Test
    fun theClientIdReachesTheStream() = runTest {
        val factory = FakeFactory { currentTime }
        val session = HubSession(InMemoryHubAddressStore(address), factory, backgroundScope, clientId = { "my-id" })
        runCurrent()
        session.acquire(); runCurrent()
        assertEquals(listOf("my-id"), factory.last.streamClientIds)
        session.release()
    }

    // ---- Losing the stream -------------------------------------------------------------------------

    @Test
    fun aClosedStreamIsReopenedAndTheStateReadAgainWithoutEverBeingUnreachable() = runTest {
        val s = following()
        val seen = mutableListOf<Connection>()
        backgroundScope.launch { s.session.state.collect { (it as? SessionState.Connected)?.let { c -> seen += c.connection } } }
        runCurrent()
        lose(s, StreamEnd.Closed)
        assertEquals(2, s.repo.streamCalls)
        opened(s)
        assertEquals(2, s.repo.snapshotCalls)
        assertTrue(seen.all { it == Connection.Live }, seen.toString())
        s.session.release()
    }

    @Test
    fun aSilentHubIsUnreachableAtOnceWithTheSnapshotKeptAndIsAskedAgain() = runTest {
        val s = following()
        val snapshot = s.connected().snapshot
        lose(s, StreamEnd.Silent)
        assertEquals(Connection.Unreachable(1_000L), s.connected().connection)
        assertEquals(snapshot, s.connected().snapshot)
        assertEquals(1, s.repo.snapshotCalls)
        assertEquals(2, s.repo.streamCalls)
        opened(s)
        assertEquals(Connection.Live, s.connected().connection)
        s.session.release()
    }

    @Test
    fun failedOpensAreSpacedOutAndTheSequenceRestartsAfterAStreamStayedOpen() = runTest {
        val s = setup(follow = true)
        s.session.acquire(); runCurrent()
        for (wait in listOf(0L, 1_000L, 2_500L, 2_500L)) {
            lose(s, StreamEnd.Failed)
            assertEquals(Connection.Unreachable(null), s.connected().connection)
            advanceTimeBy(wait); runCurrent()
        }
        assertEquals(listOf(0L, 0L, 1_000L, 3_500L, 6_000L), s.repo.streamTimes)
        assertEquals(0, s.repo.snapshotCalls)

        opened(s)
        advanceTimeBy(10_000); runCurrent()
        lose(s, StreamEnd.Closed)
        assertEquals(16_000L, s.repo.streamTimes.last())
        lose(s, StreamEnd.Failed)
        advanceTimeBy(999); runCurrent()
        assertEquals(6, s.repo.streamCalls)
        advanceTimeBy(1); runCurrent()
        assertEquals(17_000L, s.repo.streamTimes.last())
        s.session.release()
    }

    @Test
    fun aHubThatClosesEveryStreamAtOnceIsNotAskedInATightLoop() = runTest {
        val s = setup(follow = true)
        s.session.acquire(); runCurrent()
        for (wait in listOf(0L, 1_000L, 2_500L, 2_500L)) {
            opened(s)
            lose(s, StreamEnd.Closed)
            advanceTimeBy(wait); runCurrent()
        }
        assertEquals(listOf(0L, 0L, 1_000L, 3_500L, 6_000L), s.repo.streamTimes)
        s.session.release()
    }

    @Test
    fun aFailedReadWhileFollowingDropsTheStreamAndOpensANewOne() = runTest {
        val s = following()
        s.repo.snapshotResult = { unreachable }
        s.session.requestRefresh(); runCurrent()
        assertEquals(Connection.Unreachable(1_000L), s.connected().connection)
        assertEquals(1, s.repo.cancelledStreams)
        assertEquals(2, s.repo.streamCalls)
        assertEquals(1, s.repo.openStreams)
        s.session.release()
    }

    @Test
    fun requestRefreshCutsAWaitShort() = runTest {
        val s = setup(follow = true)
        s.session.acquire(); runCurrent()
        lose(s, StreamEnd.Failed)
        lose(s, StreamEnd.Failed)
        advanceTimeBy(100); runCurrent()
        assertEquals(2, s.repo.streamCalls)
        s.session.requestRefresh(); runCurrent()
        assertEquals(3, s.repo.streamCalls)
        s.session.release()
    }

    @Test
    fun dataIsLiveWithinSixSecondsOfTheHubAnsweringAgain() = runTest {
        val s = setup(follow = true)
        s.session.acquire(); runCurrent()
        repeat(6) {
            lose(s, StreamEnd.Failed)
            advanceTimeBy(2_500); runCurrent()
        }
        // The hub is back just after an attempt failed: one more wait, then the stream and the read.
        val back = currentTime
        lose(s, StreamEnd.Failed)
        advanceTimeBy(2_500); runCurrent()
        opened(s)
        assertEquals(Connection.Live, s.connected().connection)
        assertTrue(currentTime - back <= 6_000)
        s.session.release()
    }

    @Test
    fun aScreenHandingOverToAnotherKeepsTheStream() = runTest {
        val s = following()
        // The screen being left lets go before the next one takes hold.
        s.session.release()
        advanceTimeBy(999); runCurrent()
        s.session.acquire(); runCurrent()
        advanceTimeBy(60_000); runCurrent()
        assertEquals(1, s.repo.streamCalls)
        assertEquals(1, s.repo.openStreams)
        assertEquals(1, s.repo.snapshotCalls)
        s.session.release()
    }

    @Test
    fun theStreamIsClosedASecondAfterTheLastRelease() = runTest {
        val s = following()
        s.session.release()
        advanceTimeBy(999); runCurrent()
        assertEquals(1, s.repo.openStreams)
        advanceTimeBy(1); runCurrent()
        assertEquals(0, s.repo.openStreams)
    }

    @Test
    fun releaseClosesTheStreamAndAcquireOpensANewOneAndReads() = runTest {
        val s = following()
        s.session.release()
        advanceTimeBy(1_000); runCurrent()
        assertEquals(0, s.repo.openStreams)
        advanceTimeBy(60_000); runCurrent()
        assertEquals(1, s.repo.streamCalls)
        assertEquals(1, s.repo.snapshotCalls)
        s.session.acquire(); runCurrent()
        assertEquals(61_000L, s.repo.streamTimes.last())
        opened(s)
        assertEquals(2, s.repo.snapshotCalls)
        s.session.release()
    }

    @Test
    fun acquireAndANewAddressConnectAtOnceEvenWhenTheWaitHasGrown() = runTest {
        val s = setup(follow = true)
        s.session.acquire(); runCurrent()
        repeat(3) {
            lose(s, StreamEnd.Failed)
            advanceTimeBy(2_500); runCurrent()
        }
        lose(s, StreamEnd.Failed)
        s.session.release()
        advanceTimeBy(1_000); runCurrent()
        s.session.acquire(); runCurrent()
        assertEquals(currentTime, s.repo.streamTimes.last())

        repeat(3) {
            lose(s, StreamEnd.Failed)
            advanceTimeBy(2_500); runCurrent()
        }
        lose(s, StreamEnd.Failed)
        val other = HubAddress("http://other:8080")
        s.store.save(other); runCurrent()
        assertEquals(listOf(currentTime), s.factory.repositories.getValue(other).streamTimes)
        s.session.release()
    }

    @Test
    fun aNewAddressClosesTheOldStreamAndIgnoresWhatItStillSends() = runTest {
        val s = following()
        val old = s.repo
        s.store.save(HubAddress("http://other:8080"))
        old.send(StreamSignal.Change(roomVolume(99)))
        runCurrent()
        assertEquals(0, old.openStreams)
        assertNull(s.connected().snapshot)
        opened(s)
        assertEquals(50, s.shownVolume())
        old.send(StreamSignal.Change(roomVolume(99))); runCurrent()
        assertEquals(50, s.shownVolume())
        s.session.release()
    }

    // ---- A hub without the stream ------------------------------------------------------------------

    @Test
    fun aHubWithoutTheStreamIsPolledAndNotAskedForItAgainWhileReadsSucceed() = runTest {
        val s = setup()
        s.session.acquire(); runCurrent()
        repeat(8) {
            advanceTimeBy(2_500); runCurrent()
        }
        assertEquals(9, s.repo.snapshotCalls)
        assertEquals(1, s.repo.streamCalls)
        assertEquals(Connection.Live, s.connected().connection)
        s.session.release()
    }

    @Test
    fun theStreamIsAskedForAgainOnReturnAndForANewAddress() = runTest {
        val s = setup()
        s.session.acquire(); runCurrent()
        s.session.release()
        advanceTimeBy(1_000); runCurrent()
        s.session.acquire(); runCurrent()
        assertEquals(2, s.repo.streamCalls)
        val other = HubAddress("http://other:8080")
        s.store.save(other); runCurrent()
        assertEquals(1, s.factory.repositories.getValue(other).streamCalls)
        s.session.release()
    }

    @Test
    fun theStreamIsAskedForAgainAfterAFailedReadFollowedByAGoodOne() = runTest {
        val s = setup()
        s.session.acquire(); runCurrent()
        s.repo.snapshotResult = { unreachable }
        advanceTimeBy(2_500); runCurrent()
        advanceTimeBy(2_500); runCurrent()
        assertEquals(1, s.repo.streamCalls)
        s.repo.snapshotResult = { HubResult.Ok(oneRoomSnapshot) }
        advanceTimeBy(2_500); runCurrent()
        assertEquals(2, s.repo.streamCalls)
        assertEquals(Connection.Live, s.connected().connection)
        s.session.release()
    }

    @Test
    fun aRefusalIsPolledThroughAndTheStreamTakenOnceTheDelayHasPassed() = runTest {
        val s = setup(follow = true)
        s.session.acquire(); runCurrent()
        lose(s, StreamEnd.Refused(30_000))
        assertEquals(Connection.Live, s.connected().connection)
        repeat(11) {
            advanceTimeBy(2_500); runCurrent()
        }
        assertEquals(1, s.repo.streamCalls)
        advanceTimeBy(2_500); runCurrent()
        assertEquals(2, s.repo.streamCalls)
        assertEquals(30_000L, s.repo.streamTimes.last())

        val reads = s.repo.snapshotCalls
        opened(s)
        assertEquals(reads + 1, s.repo.snapshotCalls)
        advanceTimeBy(60_000); runCurrent()
        assertEquals(reads + 1, s.repo.snapshotCalls)
        s.session.release()
    }

    @Test
    fun aRetryThatIsTurnedDownAgainKeepsTheReadsOneIntervalApart() = runTest {
        for (again in listOf(StreamEnd.NotOffered, StreamEnd.Refused(30_000))) {
            val s = setup(follow = true)
            val start = currentTime
            s.session.acquire(); runCurrent()
            lose(s, StreamEnd.Refused(30_000))
            repeat(12) {
                advanceTimeBy(2_500); runCurrent()
            }
            assertEquals(2, s.repo.streamCalls)
            lose(s, again)
            repeat(2) {
                advanceTimeBy(2_500); runCurrent()
            }
            assertEquals((0..14).map { start + it * 2_500L }, s.repo.snapshotTimes, again.toString())
            assertEquals(2, s.repo.streamCalls)
            s.session.release()
        }
    }
}
