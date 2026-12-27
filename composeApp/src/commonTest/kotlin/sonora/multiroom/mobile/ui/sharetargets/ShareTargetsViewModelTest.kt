package sonora.multiroom.mobile.ui.sharetargets

import sonora.multiroom.mobile.data.HubResult
import sonora.multiroom.mobile.data.InMemoryHubAddressStore
import sonora.multiroom.mobile.data.InMemoryShareSelectionStore
import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.HubSnapshot
import sonora.multiroom.mobile.domain.Room
import sonora.multiroom.mobile.domain.ShareSelectionRow
import sonora.multiroom.mobile.domain.ShareTargetKey
import sonora.multiroom.mobile.domain.Target
import sonora.multiroom.mobile.ui.rooms.FakeFactory
import sonora.multiroom.mobile.ui.session.HubSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class ShareTargetsViewModelTest {
    private val hub = HubAddress("http://hub:8080")
    private val kitchen = ShareTargetKey(Target.Room("kitchen"))

    private val snapshot = HubSnapshot(
        listOf(Room("kitchen", "Kitchen", 50, muted = false, enabled = true, available = true)),
        emptyList(), emptyList(), emptyList(), masterMuted = false,
    )

    private class Setup(
        val vm: ShareTargetsViewModel,
        val factory: FakeFactory,
        val addresses: InMemoryHubAddressStore,
        val selections: InMemoryShareSelectionStore,
    ) {
        val repo get() = factory.last
        val content get() = vm.state.value.content
    }

    private fun viewModelTest(body: suspend TestScope.() -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            body()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun TestScope.setup(address: HubAddress? = hub): Setup {
        val factory = FakeFactory { currentTime }
        factory.onCreate = { it.snapshotResult = { HubResult.Ok(snapshot) } }
        val addresses = InMemoryHubAddressStore(address)
        val selections = InMemoryShareSelectionStore()
        val session = HubSession(addresses, factory, backgroundScope, now = { currentTime })
        val vm = ShareTargetsViewModel(session, selections)
        runCurrent()
        return Setup(vm, factory, addresses, selections)
    }

    @Test
    fun theRoomsAreReadWhileTheScreenIsVisible() = viewModelTest {
        val s = setup()
        assertNull(s.content)
        assertEquals(0, s.repo.snapshotCalls)
        s.vm.onVisible(); runCurrent()
        assertEquals(listOf("Kitchen"), s.content?.rooms?.map { it.name })
        assertEquals(true, s.content?.rooms?.single()?.selected)
        s.vm.onHidden()
    }

    @Test
    fun aSwitchIsKeptOnThePhoneAndNothingIsSentToTheHub() = viewModelTest {
        val s = setup()
        s.vm.onVisible(); runCurrent()
        s.vm.onToggle(kitchen, false); runCurrent()
        assertEquals(setOf("room:kitchen"), s.selections.current(hub).excluded)
        assertEquals(listOf(false), s.content?.rooms?.map(ShareSelectionRow::selected))
        assertEquals(0, s.content?.selectedCount)
        s.vm.onToggle(kitchen, true); runCurrent()
        assertEquals(emptySet(), s.selections.current(hub).excluded)
        assertEquals(emptyList(), s.repo.calls)
        s.vm.onHidden()
    }

    @Test
    fun withNoHubNothingIsListed() = viewModelTest {
        val s = setup(address = null)
        s.vm.onVisible(); runCurrent()
        assertNull(s.content)
        s.vm.onHidden()
    }

    @Test
    fun anotherHubShowsItsOwnSelection() = viewModelTest {
        val s = setup()
        s.vm.onVisible(); runCurrent()
        s.vm.onToggle(kitchen, false); runCurrent()
        s.addresses.save(HubAddress("http://other:8080")); runCurrent()
        assertEquals(listOf(true), s.content?.rooms?.map { it.selected })
        s.vm.onHidden()
    }
}
