package sonora.multiroom.mobile

import sonora.multiroom.mobile.data.ClientIdStore
import sonora.multiroom.mobile.data.DataStoreClientIdStore
import sonora.multiroom.mobile.data.DataStoreHubAddressStore
import sonora.multiroom.mobile.data.DataStoreRadioStore
import sonora.multiroom.mobile.data.DataStoreShareSelectionStore
import sonora.multiroom.mobile.data.ShareSelectionStore
import sonora.multiroom.mobile.data.RadioStore
import sonora.multiroom.mobile.data.createPreferencesDataStore
import sonora.multiroom.mobile.data.HubAddressStore
import sonora.multiroom.mobile.data.HubRepositoryFactory
import sonora.multiroom.mobile.data.KtorHubRepositoryFactory
import sonora.multiroom.mobile.data.createHubHttpClient
import sonora.multiroom.mobile.data.httpEngine
import sonora.multiroom.mobile.ui.nav.Destination
import sonora.multiroom.mobile.ui.nowplaying.NowPlayingViewModel
import sonora.multiroom.mobile.ui.radio.RadioViewModel
import sonora.multiroom.mobile.ui.rooms.RoomsViewModel
import sonora.multiroom.mobile.ui.session.AppCommands
import sonora.multiroom.mobile.ui.session.AppMessages
import sonora.multiroom.mobile.ui.session.HubSession
import sonora.multiroom.mobile.ui.session.PlaybackStarter
import sonora.multiroom.mobile.ui.session.RadioAvailability
import sonora.multiroom.mobile.ui.session.RecentStationTracker
import sonora.multiroom.mobile.ui.session.StationKeeper
import sonora.multiroom.mobile.ui.session.StationPicker
import sonora.multiroom.mobile.ui.session.SettingsActions
import sonora.multiroom.mobile.ui.session.SettingsNavigator
import sonora.multiroom.mobile.ui.session.ShareCoordinator
import sonora.multiroom.mobile.ui.session.ShareTargetPublisher
import sonora.multiroom.mobile.ui.session.ShareTargetSync
import sonora.multiroom.mobile.ui.session.ShareUse
import sonora.multiroom.mobile.ui.sharetargets.ShareTargetsViewModel
import sonora.multiroom.mobile.ui.session.SharedDrafts
import sonora.multiroom.mobile.ui.startplayback.StartPlaybackViewModel
import sonora.multiroom.mobile.ui.settings.SettingsViewModel
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Manual wiring of the few app-wide objects (no DI library, research R8). */
class AppGraph(
    val addressStore: HubAddressStore,
    val radioStore: RadioStore,
    clientIdStore: ClientIdStore,
    private val shareSelectionStore: ShareSelectionStore,
    val repositoryFactory: HubRepositoryFactory = KtorHubRepositoryFactory(createHubHttpClient(httpEngine().create())),
    /** The platform's direct-share targets; null where there are none (MOB-011). */
    private val publisher: ShareTargetPublisher? = null,
) {
    /**
     * Production wiring: the platform only supplies where the two preferences files live.
     * [clientIdPath] must be a file that backups leave out.
     */
    constructor(dataStorePath: String, clientIdPath: String, publisher: ShareTargetPublisher? = null) :
        this(createPreferencesDataStore(dataStorePath), createPreferencesDataStore(clientIdPath), publisher)

    // One DataStore for the one preferences file, shared by both stores.
    private constructor(
        dataStore: DataStore<Preferences>,
        clientIds: DataStore<Preferences>,
        publisher: ShareTargetPublisher?,
    ) : this(
        DataStoreHubAddressStore(dataStore),
        DataStoreRadioStore(dataStore),
        DataStoreClientIdStore(clientIds),
        DataStoreShareSelectionStore(dataStore),
        publisher = publisher,
    )

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The one connection to the hub of the app, shared by every screen. */
    val session = HubSession(addressStore, repositoryFactory, appScope, clientId = clientIdStore::clientId)

    /** Whether the hub offers radio; asked when Start Playback opens (MOB-009). */
    val radioAvailability = RadioAvailability(session, appScope)

    /** Watches started stations and adds each to "Recent" after 30 seconds of play. */
    private val recentTracker = RecentStationTracker(appScope, session, radioStore)

    /** Hands the station chosen on the radio screen back to Start Playback. */
    val stationPicker = StationPicker()

    /** One-shot messages that cross screens. */
    val messages = AppMessages()

    /** Runs starts so they outlive their screen (research R9). */
    val starter = PlaybackStarter(appScope, session, messages, recentTracker)

    /** Runs "Keep station" so it outlives Now Playing (MOB-012). */
    val stationKeeper = StationKeeper(appScope, session, messages)

    /** The Settings tab and the sheet request, which outlive the Settings entry (research R2). */
    val settingsNavigator = SettingsNavigator()

    /** Runs Settings' switch changes so they outlive the screen (research R5). */
    val settingsActions = SettingsActions(appScope, session, messages)

    /** Drafts for the Start Playback a share opens (MOB-011). */
    val sharedDrafts = SharedDrafts()

    /** Navigation asked for from outside a screen. */
    val commands = AppCommands()

    /** Takes every share and launcher entry the platform receives. */
    private val shareUse = ShareUse(session, publisher, shareSelectionStore, appScope)
    val shareCoordinator = ShareCoordinator(appScope, session, starter, sharedDrafts, commands, messages, shareUse)

    init {
        // Follows the session in the app's scope; nothing else needs to hold on to it.
        publisher?.let { ShareTargetSync(appScope, session, it, shareSelectionStore) }
    }

    fun settingsViewModel() = SettingsViewModel(
        session, addressStore, settingsNavigator, settingsActions, repositoryFactory, shareSelectionStore,
    )

    fun shareTargetsViewModel() = ShareTargetsViewModel(session, shareSelectionStore)

    fun nowPlayingViewModel(key: Destination.NowPlaying, savedState: SavedStateHandle) =
        NowPlayingViewModel(
            key.routeId, savedState, session, messages, stationKeeper, owner = key,
            startedAfterSeq = key.startedAfterSeq, targetName = key.targetName,
        )

    fun startPlaybackViewModel(key: Destination.StartPlayback, savedState: SavedStateHandle) =
        StartPlaybackViewModel(
            key.targetId, key.fixedTarget, key.fixedName, savedState, session, starter, key, radioAvailability,
            stationPicker, radioStore, key.shareId, sharedDrafts, shareUse,
        )

    fun radioViewModel(savedState: SavedStateHandle, region: () -> String) =
        RadioViewModel(savedState, session, radioAvailability, stationPicker, radioStore, region)

    fun roomsViewModel() = RoomsViewModel(session, messages, starter)
}
