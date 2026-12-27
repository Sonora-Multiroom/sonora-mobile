package sonora.multiroom.mobile.data

import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.ShareTargetKey
import sonora.multiroom.mobile.domain.storeKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class InMemoryShareSelectionStore : ShareSelectionStore {
    private val stored = MutableStateFlow<Map<HubAddress, ShareSelection>>(emptyMap())

    fun current(address: HubAddress): ShareSelection = stored.value[address] ?: ShareSelection()

    override fun selection(address: HubAddress): Flow<ShareSelection> =
        stored.map { it[address] ?: ShareSelection() }.distinctUntilChanged()

    override suspend fun setSelected(address: HubAddress, key: ShareTargetKey, selected: Boolean) = change(address) {
        it.copy(excluded = if (selected) it.excluded - key.storeKey() else it.excluded + key.storeKey())
    }

    override suspend fun recordUse(address: HubAddress, key: ShareTargetKey) = change(address) {
        it.copy(recent = listOf(key.storeKey()) + (it.recent - key.storeKey()))
    }

    private fun change(address: HubAddress, edit: (ShareSelection) -> ShareSelection) {
        stored.update { it + (address to edit(it[address] ?: ShareSelection())) }
    }
}
