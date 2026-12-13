package sonora.multiroom.mobile.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private class FailableDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> = state
    var failWrites = false

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        if (failWrites) throw IOException("disk full")
        val next = transform(state.value)
        state.value = next
        return next
    }
}

class ClientIdStoreTest {
    private val key = stringPreferencesKey("client_id")
    private val hex = Regex("[0-9a-f]{32}")

    @Test
    fun theIdIsThirtyTwoHexCharactersAndStaysTheSame() = runTest {
        val dataStore = FailableDataStore()
        val store = DataStoreClientIdStore(dataStore)
        val id = store.clientId()
        assertTrue(hex.matches(id), id)
        assertEquals(id, store.clientId())
        // A second store on the same file, as after a restart of the app.
        assertEquals(id, DataStoreClientIdStore(dataStore).clientId())
        assertEquals(id, dataStore.data.first()[key])
    }

    @Test
    fun eachInstallationGetsItsOwn() = runTest {
        assertNotEquals(
            DataStoreClientIdStore(FailableDataStore()).clientId(),
            DataStoreClientIdStore(FailableDataStore()).clientId(),
        )
    }

    @Test
    fun aStoredValueTheHubWouldRefuseIsReplaced() = runTest {
        for (bad in listOf("", "has space", "x".repeat(65), "né")) {
            val dataStore = FailableDataStore()
            dataStore.edit { it[key] = bad }
            val id = DataStoreClientIdStore(dataStore).clientId()
            assertTrue(hex.matches(id), "$bad -> $id")
            assertEquals(id, dataStore.data.first()[key])
        }
    }

    @Test
    fun whenTheFileCannotBeWrittenOneValueIsKeptForTheLifeOfTheStore() = runTest {
        val dataStore = FailableDataStore().apply { failWrites = true }
        val store = DataStoreClientIdStore(dataStore)
        val id = store.clientId()
        assertTrue(hex.matches(id), id)
        assertEquals(id, store.clientId())
    }
}
