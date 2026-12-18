package sonora.multiroom.mobile.data

import sonora.multiroom.mobile.domain.HubAddress
import sonora.multiroom.mobile.domain.ShareTargetKey
import sonora.multiroom.mobile.domain.storeKey
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * What the share sheet offers, as chosen on this phone (MOB-011). Keys are
 * [storeKey]s: those in [excluded] are not offered; [recent] are the used ones, latest first.
 */
data class ShareSelection(val excluded: Set<String> = emptySet(), val recent: List<String> = emptyList())

/** One selection per hub; nothing of it is sent there. */
interface ShareSelectionStore {
    fun selection(address: HubAddress): Flow<ShareSelection>

    suspend fun setSelected(address: HubAddress, key: ShareTargetKey, selected: Boolean)

    /** Moves [key] to the front of the recent ones. */
    suspend fun recordUse(address: HubAddress, key: ShareTargetKey)
}

@Serializable
private data class SelectionJson(val excluded: List<String> = emptyList(), val recent: List<String> = emptyList())

private val SelectionsSerializer = MapSerializer(String.serializer(), SelectionJson.serializer())

private val SelectionJsonFormat = Json { ignoreUnknownKeys = true }

private const val MAX_RECENT = 50

private fun decodeSelections(text: String?): Map<String, SelectionJson> =
    text?.let { runCatching { SelectionJsonFormat.decodeFromString(SelectionsSerializer, it) }.getOrNull() }.orEmpty()

private fun SelectionJson?.toSelection(): ShareSelection =
    if (this == null) ShareSelection() else ShareSelection(excluded.toSet(), recent)

/** JSON in the app's one preferences file, by hub address. An unreadable value counts as nothing stored. */
class DataStoreShareSelectionStore(private val dataStore: DataStore<Preferences>) : ShareSelectionStore {
    override fun selection(address: HubAddress): Flow<ShareSelection> =
        dataStore.data.map { decodeSelections(it[SELECTION])[address.baseUrl].toSelection() }.distinctUntilChanged()

    override suspend fun setSelected(address: HubAddress, key: ShareTargetKey, selected: Boolean) =
        change(address) {
            val excluded = if (selected) it.excluded - key.storeKey() else it.excluded + key.storeKey()
            it.copy(excluded = excluded)
        }

    override suspend fun recordUse(address: HubAddress, key: ShareTargetKey) = change(address) {
        it.copy(recent = (listOf(key.storeKey()) + (it.recent - key.storeKey())).take(MAX_RECENT))
    }

    private suspend fun change(address: HubAddress, edit: (ShareSelection) -> ShareSelection) {
        dataStore.edit { preferences ->
            val all = decodeSelections(preferences[SELECTION])
            val next = edit(all[address.baseUrl].toSelection())
            val json = SelectionJson(next.excluded.toList(), next.recent)
            preferences[SELECTION] = SelectionJsonFormat.encodeToString(SelectionsSerializer, all + (address.baseUrl to json))
        }
    }

    private companion object {
        val SELECTION = stringPreferencesKey("share_selection")
    }
}
