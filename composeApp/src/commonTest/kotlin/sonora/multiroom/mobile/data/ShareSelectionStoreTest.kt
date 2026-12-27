package sonora.multiroom.mobile.data

import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.ShareTargetKey
import sonora.multiroom.mobile.domain.Target
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

private class MemoryPreferences : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        val next = transform(state.value)
        state.value = next
        return next
    }
}

class ShareSelectionStoreTest {
    private val hub = HubAddress("http://hub:8080")
    private val other = HubAddress("http://other:8080")
    private val kitchen = ShareTargetKey(Target.Room("kitchen"))
    private val down = ShareTargetKey(Target.Group("down"))

    private suspend fun ShareSelectionStore.of(address: HubAddress) = selection(address).first()

    @Test
    fun aFreshStoreHasEverythingSelected() = runTest {
        assertEquals(ShareSelection(emptySet(), emptyList()), DataStoreShareSelectionStore(MemoryPreferences()).of(hub))
    }

    @Test
    fun switchingOffExcludesTheKeyAndOnRemovesIt() = runTest {
        val store = DataStoreShareSelectionStore(MemoryPreferences())
        store.setSelected(hub, kitchen, false)
        store.setSelected(hub, down, false)
        assertEquals(setOf("room:kitchen", "group:down"), store.of(hub).excluded)
        store.setSelected(hub, kitchen, true)
        assertEquals(setOf("group:down"), store.of(hub).excluded)
    }

    @Test
    fun aUseMovesTheKeyToTheFrontOfAtMostFifty() = runTest {
        val store = DataStoreShareSelectionStore(MemoryPreferences())
        repeat(51) { store.recordUse(hub, ShareTargetKey(Target.Room("$it"))) }
        assertEquals(50, store.of(hub).recent.size)
        assertEquals("room:50", store.of(hub).recent.first())
        store.recordUse(hub, ShareTargetKey(Target.Room("10")))
        assertEquals(listOf("room:10", "room:50"), store.of(hub).recent.take(2))
        assertEquals(50, store.of(hub).recent.size)
    }

    @Test
    fun eachHubHasItsOwnSelection() = runTest {
        val store = DataStoreShareSelectionStore(MemoryPreferences())
        store.setSelected(hub, kitchen, false)
        store.recordUse(other, down)
        assertEquals(ShareSelection(setOf("room:kitchen"), emptyList()), store.of(hub))
        assertEquals(ShareSelection(emptySet(), listOf("group:down")), store.of(other))
    }

    @Test
    fun anUnreadableValueCountsAsNothingStored() = runTest {
        val preferences = MemoryPreferences()
        preferences.edit { it[stringPreferencesKey("share_selection")] = "not json" }
        val store = DataStoreShareSelectionStore(preferences)
        assertEquals(ShareSelection(), store.of(hub))
        store.setSelected(hub, kitchen, false)
        assertEquals(setOf("room:kitchen"), store.of(hub).excluded)
    }

    @Test
    fun aSecondStoreOnTheSameFileReadsTheSame() = runTest {
        val preferences = MemoryPreferences()
        DataStoreShareSelectionStore(preferences).apply {
            // Nothing checks the key against the hub's list: a room that comes back keeps its choice.
            setSelected(hub, ShareTargetKey(Target.Room("gone")), false)
            recordUse(hub, kitchen)
        }
        assertEquals(
            ShareSelection(setOf("room:gone"), listOf("room:kitchen")),
            DataStoreShareSelectionStore(preferences).of(hub),
        )
    }
}
