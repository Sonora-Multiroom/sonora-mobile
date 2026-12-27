package sonora.multiroom.mobile.ui.rooms

import sonora.multiroom.mobile.data.HubError
import sonora.multiroom.mobile.data.HubResult
import sonora.multiroom.mobile.data.InMemoryHubAddressStore
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.RoomsContent
import sonora.multiroom.mobile.domain.StartNames
import sonora.multiroom.mobile.domain.StartWhat
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.runViewModelTest
import sonora.multiroom.mobile.ui.session.AppMessages
import sonora.multiroom.mobile.ui.session.HubSession
import sonora.multiroom.mobile.ui.session.PlaybackStarter
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class RoomsViewModelStartingTest {
    private class Setup(
        val vm: RoomsViewModel,
        val factory: FakeFactory,
        val starter: PlaybackStarter,
        val messages: AppMessages,
        val addresses: InMemoryHubAddressStore,
    ) {
        val repo get() = factory.last
        val content get() = assertIs<RoomsContent.Rooms>(assertIs<RoomsUiState.Connected>(vm.state.value).content)
    }

    private fun TestScope.live(): Setup {
        val factory = FakeFactory { currentTime }
        val addresses = InMemoryHubAddressStore(HubAddress("http://hub:8080"))
        val session = HubSession(addresses, factory, backgroundScope, now = { currentTime })
        val messages = AppMessages()
        val starter = PlaybackStarter(backgroundScope, session, messages)
        val vm = RoomsViewModel(session, messages, starter)
        runCurrent()
        vm.onVisible()
        runCurrent()
        return Setup(vm, factory, starter, messages, addresses)
    }

    private fun TestScope.startInA(s: Setup) {
        backgroundScope.launch { s.starter.run(StartWhat.Link("https://x.org/a"), Target.Room("a"), StartNames(null, "A")) }
        runCurrent()
    }

    @Test
    fun theCardAppearsWithThePendingStartAndLeavesWithItWhileTheSnapshotIsTheSame() = runViewModelTest {
        val s = live()
        assertNull(s.content.starting)
        s.repo.startDelayMs = 100
        s.repo.startResults += HubResult.Err(HubError.Rejected(502, null))
        startInA(s)
        assertEquals("A", s.content.starting?.title)
        assertEquals(1, s.repo.snapshotCalls)
        advanceTimeBy(100); runCurrent()
        assertNull(s.content.starting)
        s.vm.onHidden()
    }

    @Test
    fun theSameSnapshotAndPendingStartAreBuiltOnce() = runViewModelTest {
        val s = live()
        s.repo.startDelayMs = 100
        startInA(s)
        val built = s.content
        s.messages.post("something else changes")
        runCurrent()
        assertSame(built, s.content)
        advanceTimeBy(100); runCurrent()
        s.vm.onHidden()
    }

    @Test
    fun aStartSentToAnotherHubShowsNoCard() = runViewModelTest {
        val s = live()
        s.repo.startDelayMs = 100
        startInA(s)
        assertNotNull(s.content.starting)
        s.addresses.save(HubAddress("http://other:8080"))
        runCurrent()
        assertNull(s.content.starting)
        advanceTimeBy(100); runCurrent()
        s.vm.onHidden()
    }
}
