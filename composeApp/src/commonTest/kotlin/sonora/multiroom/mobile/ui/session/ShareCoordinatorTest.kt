package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.data.HubAddressStore
import sonora.multiroom.mobile.data.HubError
import sonora.multiroom.mobile.data.InMemoryShareSelectionStore
import sonora.multiroom.mobile.data.HubResult
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.HubSnapshot
import sonora.multiroom.mobile.domain.IncomingShare
import sonora.multiroom.mobile.domain.Room
import sonora.multiroom.mobile.domain.Route
import sonora.multiroom.mobile.domain.RouteStatus
import sonora.multiroom.mobile.domain.ShareTargetKey
import sonora.multiroom.mobile.domain.hubKeyOf
import sonora.multiroom.mobile.domain.shareTargetId
import sonora.multiroom.mobile.domain.StartNames
import sonora.multiroom.mobile.domain.StartOrigin
import sonora.multiroom.mobile.domain.StartWhat
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.ui.StartFailure
import sonora.multiroom.mobile.ui.rooms.FakeFactory
import sonora.multiroom.mobile.ui.startFailureMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ShareCoordinatorTest {
    private val address = HubAddress("http://hub:8080")
    private val bedroom = Target.Room("bedroom")

    private fun room(id: String, name: String) = Room(id, name, 50, muted = false, enabled = true, available = true)

    private fun snapshot() =
        HubSnapshot(listOf(room("bedroom", "Bedroom")), emptyList(), emptyList(), emptyList(), masterMuted = false)

    /** An address store that has not been read yet when the share arrives. */
    private class LateAddressStore : HubAddressStore {
        val stored = MutableSharedFlow<HubAddress?>(replay = 1)
        override val address: Flow<HubAddress?> = stored
        override suspend fun save(address: HubAddress) = stored.emit(address)
    }

    private class Setup(
        val coordinator: ShareCoordinator,
        val session: HubSession,
        val starter: PlaybackStarter,
        val factory: FakeFactory,
        val drafts: SharedDrafts,
        val commands: MutableList<AppCommand>,
        val store: LateAddressStore,
        val publisher: FakeShareTargetPublisher,
        val posted: MutableList<String>,
        val selections: InMemoryShareSelectionStore,
    ) {
        val repo get() = factory.last

        /** The draft behind the [index]th OpenStartPlayback command. */
        fun draft(index: Int = 0): SharedDraft =
            drafts.take((commands.filterIsInstance<AppCommand.OpenStartPlayback>()[index]).shareId)!!

        val actions get() = factory.repositories.values.flatMap { it.calls }
    }

    private fun TestScope.setup(addressKnown: Boolean = true, initial: HubSnapshot = snapshot()): Setup {
        val factory = FakeFactory { currentTime }
        factory.onCreate = { it.snapshotResult = { HubResult.Ok(initial) } }
        val store = LateAddressStore()
        if (addressKnown) store.stored.tryEmit(address)
        val session = HubSession(store, factory, backgroundScope, now = { currentTime })
        val messages = AppMessages()
        val starter = PlaybackStarter(backgroundScope, session, messages)
        val posted = mutableListOf<String>()
        backgroundScope.launch { messages.messages.collect { posted += it } }
        val publisher = FakeShareTargetPublisher()
        val selections = InMemoryShareSelectionStore()
        val drafts = SharedDrafts(now = { 1L })
        val commands = AppCommands()
        val received = mutableListOf<AppCommand>()
        backgroundScope.launch { commands.commands.collect { received += it } }
        val coordinator = ShareCoordinator(
            backgroundScope, session, starter, drafts, commands, messages,
            ShareUse(session, publisher, selections, backgroundScope),
        )
        runCurrent()
        return Setup(coordinator, session, starter, factory, drafts, received, store, publisher, posted, selections)
    }

    private fun share(text: String = "Title https://youtu.be/abc", cold: Boolean = false, id: String? = null) =
        IncomingShare(text, id, coldStart = cold)

    // ---- A share without a target ----------------------------------------------------------------

    @Test
    fun aShareOpensStartPlaybackWithTheExtractedLink() = runTest {
        val s = setup()
        s.coordinator.receive(share()); runCurrent()
        assertEquals(1, s.commands.size)
        assertEquals(SharedDraft("https://youtu.be/abc", null, null, exitOnClose = false), s.draft())
    }

    @Test
    fun aShareThatStartedTheAppLeavesItOnClose() = runTest {
        val s = setup()
        s.coordinator.receive(share(cold = true)); runCurrent()
        assertEquals(true, s.draft().exitOnClose)
    }

    @Test
    fun nothingIsSentToTheHub() = runTest {
        val s = setup()
        s.session.acquire()
        s.coordinator.receive(share()); runCurrent()
        assertEquals(emptyList(), s.actions)
        s.session.release()
    }

    @Test
    fun aShareWaitsWhileAStartIsPending() = runTest {
        val s = setup()
        s.session.acquire(); runCurrent()
        s.repo.startDelayMs = 100
        s.starter.start(StartWhat.Source("jazz"), bedroom, StartNames("Jazz24", "Bedroom"), StartOrigin.StartPlayback, "screen")
        s.coordinator.receive(share()); runCurrent()
        assertEquals(emptyList(), s.commands)
        advanceTimeBy(101); runCurrent()
        assertIs<AppCommand.OpenStartPlayback>(s.commands.single())
        s.session.release()
    }

    @Test
    fun aShareWaitsUntilTheAddressIsKnown() = runTest {
        val s = setup(addressKnown = false)
        s.coordinator.receive(share()); runCurrent()
        assertEquals(emptyList(), s.commands)
        s.store.stored.tryEmit(address); runCurrent()
        assertEquals(1, s.commands.size)
    }

    @Test
    fun aNewerWaitingShareReplacesAnOlderOne() = runTest {
        val s = setup(addressKnown = false)
        s.coordinator.receive(share("https://x.org/old")); runCurrent()
        s.coordinator.receive(share("https://x.org/new")); runCurrent()
        s.store.stored.tryEmit(address); runCurrent()
        assertEquals(1, s.commands.size)
        assertEquals("https://x.org/new", s.draft().link)
    }

    // ---- A launcher entry ------------------------------------------------------------------------

    private fun launcher(id: String, cold: Boolean = true) =
        IncomingShare("", id, coldStart = cold, fromLauncher = true)

    private val bedroomId get() = shareTargetId(hubKeyOf(address), ShareTargetKey(bedroom))

    @Test
    fun aLauncherEntryOpensStartPlaybackForItsRoomWithAnEmptyLink() = runTest {
        val s = setup()
        s.coordinator.receive(launcher(bedroomId)); runCurrent()
        assertEquals(SharedDraft("", bedroom, null, exitOnClose = true), s.draft())
        assertEquals(emptyList(), s.actions)
    }

    @Test
    fun aLauncherEntryIntoTheRunningAppDoesNotExitOnClose() = runTest {
        val s = setup()
        s.coordinator.receive(launcher(bedroomId, cold = false)); runCurrent()
        assertEquals(false, s.draft().exitOnClose)
    }

    @Test
    fun aColdStartFromTheLauncherWaitsForTheAddressToKnowItsTarget() = runTest {
        val s = setup(addressKnown = false)
        s.coordinator.receive(launcher(bedroomId)); runCurrent()
        assertEquals(emptyList(), s.commands)
        s.store.stored.tryEmit(address); runCurrent()
        assertEquals(bedroom, s.draft().target)
    }

    @Test
    fun aLauncherEntryOfAnotherHubHasNoTarget() = runTest {
        val s = setup()
        s.coordinator.receive(launcher(shareTargetId("0000", ShareTargetKey(bedroom)))); runCurrent()
        assertEquals(null, s.draft().target)
    }

    // ---- A direct share --------------------------------------------------------------------------

    private val url = "https://youtu.be/abc"
    private val hub2 = HubAddress("http://other:8080")

    private fun direct(id: String = bedroomId, text: String = "Title $url", cold: Boolean = false) =
        IncomingShare(text, id, coldStart = cold)

    private fun busySnapshot() = snapshot().copy(
        routes = listOf(Route("r1", "news", bedroom, RouteStatus.Active, false, false, true)),
    )

    /** A screen is visible and the hub has been read. */
    private fun TestScope.held(initial: HubSnapshot = snapshot()): Setup {
        val s = setup(initial = initial)
        s.session.acquire(); runCurrent()
        return s
    }

    private val Setup.starts get() = actions.filter { it.name == "playLink" }

    @Test
    fun withNoAddressADirectShareOpensStartPlaybackWithoutWaiting() = runTest {
        val s = setup(addressKnown = false)
        s.coordinator.receive(direct(cold = true)); runCurrent()
        assertEquals(emptyList(), s.commands)
        s.store.stored.tryEmit(null); runCurrent()
        assertEquals(0L, currentTime)
        assertEquals(SharedDraft(url, null, null, exitOnClose = true), s.draft())
    }

    @Test
    fun anIdleTargetShowsRoomsRecordsTheUseAndStarts() = runTest {
        val s = held()
        s.coordinator.receive(direct()); runCurrent()
        assertEquals(listOf<AppCommand>(AppCommand.ShowRooms), s.commands)
        assertEquals(listOf(bedroomId), s.publisher.used)
        assertEquals(listOf("room:bedroom"), s.selections.current(address).recent)
        assertEquals(listOf<Any>(url, bedroom), s.starts.single().args)
        assertEquals(emptyList(), s.posted)
        s.session.release()
    }

    @Test
    fun theIdIsReadAgainstTheAddressOfTheSnapshotItIsDecidedOn() = runTest {
        val s = setup()
        s.repo.snapshotDelayMs = 100
        s.session.acquire(); runCurrent()
        s.coordinator.receive(direct(id = shareTargetId(hubKeyOf(hub2), ShareTargetKey(bedroom)))); runCurrent()
        s.store.stored.tryEmit(hub2); runCurrent()
        advanceTimeBy(101); runCurrent()
        assertEquals(1, s.factory.repositories.getValue(hub2).calls.count { it.name == "playLink" })
        s.session.release()
    }

    @Test
    fun theCoordinatorNeverHoldsTheSession() = runTest {
        val s = setup()
        s.coordinator.receive(direct()); runCurrent()
        advanceTimeBy(5_001); runCurrent()
        assertEquals(0, s.repo.snapshotCalls)
        assertEquals(emptyList(), s.starts)
        assertEquals(SharedDraft(url, bedroom, null, exitOnClose = false), s.draft())
    }

    @Test
    fun aFailedStartReturnsToStartPlaybackWithItsMessage() = runTest {
        val s = held()
        s.repo.startResult = { HubResult.Err(HubError.Unexpected) }
        s.coordinator.receive(direct(cold = true)); runCurrent()
        assertEquals(AppCommand.ShowRooms, s.commands.first())
        assertEquals(
            SharedDraft(url, bedroom, startFailureMessage(StartFailure.Other), exitOnClose = true),
            s.draft(),
        )
        assertEquals(emptyList(), s.posted)
        s.session.release()
    }

    @Test
    fun aFailureAfterTheAppWasLeftBecomesTheNoticeOnly() = runTest {
        val s = held()
        s.repo.startDelayMs = 2_000
        s.repo.startResult = { HubResult.Err(HubError.Unexpected) }
        s.coordinator.receive(direct()); runCurrent()
        s.session.release()
        advanceTimeBy(8_000); runCurrent()
        assertEquals(listOf(startFailureMessage(StartFailure.Other)), s.posted)
        assertEquals(listOf<AppCommand>(AppCommand.ShowRooms), s.commands)
    }

    @Test
    fun aFailureWithAnotherShareWaitingBecomesTheNoticeOnly() = runTest {
        val s = held()
        s.repo.startDelayMs = 100
        s.repo.startResult = { HubResult.Err(HubError.Unexpected) }
        s.coordinator.receive(direct()); runCurrent()
        s.coordinator.receive(share("https://x.org/second")); runCurrent()
        advanceTimeBy(101); runCurrent()
        // Start Playback for the first would be covered at once, and its message with it.
        assertEquals(listOf(startFailureMessage(StartFailure.Other)), s.posted)
        assertEquals(1, s.commands.filterIsInstance<AppCommand.OpenStartPlayback>().size)
        assertEquals("https://x.org/second", s.draft().link)
        s.session.release()
    }

    @Test
    fun aStartDroppedByAnAddressChangeSaysNothing() = runTest {
        val s = held()
        s.repo.startDelayMs = 100
        s.coordinator.receive(direct()); runCurrent()
        s.store.stored.tryEmit(hub2); runCurrent()
        advanceTimeBy(101); runCurrent()
        assertEquals(listOf<AppCommand>(AppCommand.ShowRooms), s.commands)
        assertEquals(emptyList(), s.posted)
        s.session.release()
    }

    @Test
    fun theSecondOfTwoDirectSharesIsDecidedAfterTheFirstOnANewRead() = runTest {
        val s = held()
        s.repo.startDelayMs = 100
        s.coordinator.receive(direct()); runCurrent()
        s.coordinator.receive(direct(text = "https://x.org/second")); runCurrent()
        assertEquals(1, s.starts.size)
        val reads = s.repo.snapshotCalls
        s.repo.snapshotResult = { HubResult.Ok(busySnapshot()) }
        advanceTimeBy(101); runCurrent()
        assertTrue(s.repo.snapshotCalls > reads)
        assertEquals(1, s.starts.size)
        assertEquals(SharedDraft("https://x.org/second", bedroom, null, exitOnClose = false), s.draft())
        s.session.release()
    }

    @Test
    fun aScreenStartBegunWhileReadingMakesTheDecisionStale() = runTest {
        val s = setup()
        s.repo.snapshotDelayMs = 100
        s.session.acquire(); runCurrent()
        s.coordinator.receive(direct()); runCurrent()
        s.repo.startDelayMs = 500
        s.starter.start(StartWhat.Source("jazz"), bedroom, StartNames("Jazz24", "Bedroom"), StartOrigin.StartPlayback, "screen")
        advanceTimeBy(200); runCurrent()
        assertEquals(emptyList(), s.starts)
        assertEquals(emptyList(), s.commands)
        advanceTimeBy(1_000); runCurrent()
        assertEquals(1, s.starts.size)
        assertEquals(listOf<AppCommand>(AppCommand.ShowRooms), s.commands)
        s.session.release()
    }

    @Test
    fun aNewerShareReplacesADirectOneNotYetStarted() = runTest {
        val s = setup()
        s.repo.snapshotDelayMs = 100
        s.session.acquire(); runCurrent()
        s.coordinator.receive(direct()); runCurrent()
        s.coordinator.receive(share("https://x.org/new")); runCurrent()
        // The fresh read is the one after that already running.
        advanceTimeBy(201); runCurrent()
        assertEquals(emptyList(), s.starts)
        assertEquals(1, s.commands.size)
        assertEquals("https://x.org/new", s.draft().link)
        s.session.release()
    }

    @Test
    fun aDirectShareForAnotherHubOpensStartPlaybackWithNoTarget() = runTest {
        val s = held()
        s.coordinator.receive(direct(id = shareTargetId("0000", ShareTargetKey(bedroom)))); runCurrent()
        assertEquals(SharedDraft(url, null, null, exitOnClose = false), s.draft())
        assertEquals(emptyList(), s.starts)
        s.session.release()
    }

    // ---- A direct share that must be confirmed ---------------------------------------------------

    private fun TestScope.confirmed(s: Setup, text: String = "Title $url", cold: Boolean): SharedDraft {
        s.coordinator.receive(direct(text = text, cold = cold)); runCurrent()
        advanceTimeBy(5_001); runCurrent()
        assertEquals(emptyList(), s.starts, "nothing is sent")
        assertEquals(1, s.commands.size, "only Start Playback is asked for")
        assertEquals(emptyList(), s.publisher.used)
        return s.draft()
    }

    @Test
    fun aBusyTargetOpensStartPlaybackForItAndSendsNothing() = runTest {
        for (cold in listOf(false, true)) {
            val s = held(busySnapshot())
            assertEquals(SharedDraft(url, bedroom, null, exitOnClose = cold), confirmed(s, cold = cold))
            s.session.release()
        }
    }

    @Test
    fun aTargetThatIsGoneOrCannotPlayOpensStartPlaybackWithNoTarget() = runTest {
        val gone = snapshot().copy(rooms = emptyList())
        val off = snapshot().copy(rooms = listOf(room("bedroom", "Bedroom").copy(enabled = false)))
        for (hub in listOf(gone, off)) {
            val s = held(hub)
            assertEquals(SharedDraft(url, null, null, exitOnClose = true), confirmed(s, cold = true))
            s.session.release()
        }
    }

    @Test
    fun textWithoutAnAddressOpensStartPlaybackForTheTarget() = runTest {
        val s = held()
        assertEquals(SharedDraft("Despacito", bedroom, null, exitOnClose = true), confirmed(s, "Despacito", cold = true))
        s.session.release()
    }

    @Test
    fun aHubThatCannotBeReadOpensStartPlaybackForTheTarget() = runTest {
        val s = setup()
        s.repo.snapshotResult = { HubResult.Err(HubError.Unexpected) }
        s.session.acquire(); runCurrent()
        assertEquals(SharedDraft(url, bedroom, null, exitOnClose = true), confirmed(s, cold = true))
        s.session.release()
    }

    @Test
    fun tenSharesToABusyRoomSendNothingToTheHub() = runTest {
        val s = held(busySnapshot())
        repeat(10) {
            s.coordinator.receive(direct()); runCurrent()
        }
        assertEquals(10, s.commands.filterIsInstance<AppCommand.OpenStartPlayback>().size)
        assertEquals(emptyList(), s.actions)
        s.session.release()
    }
}
