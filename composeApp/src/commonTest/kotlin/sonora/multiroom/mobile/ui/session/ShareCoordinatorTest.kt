package sonora.multiroom.mobile.ui.session

import sonora.multiroom.mobile.data.HubAddressStore
import sonora.multiroom.mobile.data.HubResult
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.HubSnapshot
import sonora.multiroom.mobile.domain.IncomingShare
import sonora.multiroom.mobile.domain.Room
import sonora.multiroom.mobile.domain.ShareTargetKey
import sonora.multiroom.mobile.domain.hubKeyOf
import sonora.multiroom.mobile.domain.shareTargetId
import sonora.multiroom.mobile.domain.StartNames
import sonora.multiroom.mobile.domain.StartOrigin
import sonora.multiroom.mobile.domain.StartWhat
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.ui.rooms.FakeFactory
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
        val drafts = SharedDrafts(now = { 1L })
        val commands = AppCommands()
        val received = mutableListOf<AppCommand>()
        backgroundScope.launch { commands.commands.collect { received += it } }
        val coordinator = ShareCoordinator(backgroundScope, session, starter, drafts, commands)
        runCurrent()
        return Setup(coordinator, session, starter, factory, drafts, received, store)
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
}
