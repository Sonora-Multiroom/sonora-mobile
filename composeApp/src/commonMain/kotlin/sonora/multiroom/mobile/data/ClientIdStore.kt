package sonora.multiroom.mobile.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlin.random.Random

/**
 * The name this installation gives itself when it asks for the event stream, so that its
 * reconnect replaces its own old stream (MOB-010). Random, not derived from the person or device.
 */
interface ClientIdStore {
    suspend fun clientId(): String
}

/** 32 random hex characters. */
internal fun randomClientId(): String =
    Random.nextBytes(16).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

/**
 * Kept in a preferences file of its own that the platform leaves out of backups: two phones with
 * one id would keep taking the stream from each other. If it cannot be stored, one value is used
 * for the life of the object.
 */
class DataStoreClientIdStore(private val dataStore: DataStore<Preferences>) : ClientIdStore {
    private val fresh by lazy { randomClientId() }

    override suspend fun clientId(): String = try {
        dataStore.data.first()[KEY]?.takeIf(VALID::matches)
            ?: fresh.also { id -> dataStore.edit { it[KEY] = id } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        fresh
    }

    private companion object {
        val KEY = stringPreferencesKey("client_id")

        /** What the hub accepts. */
        val VALID = Regex("[A-Za-z0-9_-]{1,64}")
    }
}
