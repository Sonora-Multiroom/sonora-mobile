package sonora.multiroom.mobile.ui.nav

import sonora.multiroom.mobile.AppGraph
import sonora.multiroom.mobile.ui.nowplaying.NowPlayingScreen
import sonora.multiroom.mobile.ui.radio.RadioScreen
import sonora.multiroom.mobile.ui.rooms.RoomsScreen
import sonora.multiroom.mobile.ui.session.AppCommand
import sonora.multiroom.mobile.ui.session.SettingsTab
import sonora.multiroom.mobile.ui.settings.SettingsScreen
import sonora.multiroom.mobile.ui.sharetargets.ShareTargetsScreen
import sonora.multiroom.mobile.ui.startplayback.StartPlaybackScreen
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.Modifier
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay

@Composable
fun AppNavigation(graph: AppGraph, backStack: AppBackStack, onExit: () -> Unit) {
    // The phone's region picks the first visit's country on the radio screen.
    val region = Locale.current.region
    // What app-wide code asks for, such as a share that arrived (MOB-011).
    LaunchedEffect(graph, backStack) {
        graph.commands.commands.collect { command ->
            when (command) {
                AppCommand.ShowRooms -> backStack.selectTab(Destination.Rooms)
                is AppCommand.OpenStartPlayback -> {
                    graph.settingsNavigator.dismissOverlays()
                    backStack.openShared(Destination.StartPlayback(null, shareId = command.shareId))
                }
            }
        }
    }
    Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
        NavDisplay(
            backStack = backStack.stack,
            onBack = {
                // System Back leaves Start Playback without its Close button: a start in flight must
                // report to Rooms, not to the closing screen (research R9).
                val closing = backStack.top as? Destination.StartPlayback
                closing?.let(graph.starter::detach)
                // A keep that fails from now on is said on Rooms, not on the closing screen.
                (backStack.top as? Destination.NowPlaying)?.let(graph.stationKeeper::detach)
                // Back from a share that started the app returns to the app the link came from.
                if (closing?.shareId?.let(graph.sharedDrafts::exitsOnClose) == true) onExit()
                else if (!backStack.pop()) onExit()
            },
            modifier = Modifier.weight(1f),
            // View models live in their entry's store, so each Now Playing entry gets its own and
            // it is cleared when the entry is popped (research R2).
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            entryProvider = entryProvider<Destination> {
                entry<Destination.Rooms> {
                    RoomsScreen(
                        viewModel = viewModel { graph.roomsViewModel() },
                        onOpenSettings = {
                            graph.settingsNavigator.openSheet()
                            backStack.selectTab(Destination.Settings)
                        },
                        onOpenCard = { routeId -> backStack.push(Destination.NowPlaying(routeId)) },
                        onPlayInRoom = { roomId -> backStack.push(Destination.StartPlayback(roomId)) },
                        onPlaySomething = { backStack.push(Destination.StartPlayback(null)) },
                    )
                }
                entry<Destination.Settings> {
                    SettingsScreen(
                        viewModel { graph.settingsViewModel() },
                        onOpenShareTargets = { backStack.push(Destination.ShareTargets) },
                    )
                }
                entry<Destination.ShareTargets> {
                    ShareTargetsScreen(
                        viewModel = viewModel { graph.shareTargetsViewModel() },
                        onBack = { backStack.pop() },
                    )
                }
                entry<Destination.NowPlaying> { key ->
                    NowPlayingScreen(
                        // One view model per entry (the decorators above), with its own saved state.
                        viewModel = viewModel { graph.nowPlayingViewModel(key, createSavedStateHandle()) },
                        onBack = {
                            graph.stationKeeper.detach(key)
                            backStack.pop()
                        },
                        onExit = { backStack.pop() },
                        onChangeSource = { target, name -> backStack.push(Destination.StartPlayback(null, target, name)) },
                    )
                }
                entry<Destination.Radio> {
                    RadioScreen(
                        viewModel = viewModel { graph.radioViewModel(createSavedStateHandle()) { region } },
                        // Back changes nothing; a chosen station was handed over before it closes.
                        onClose = { backStack.pop() },
                    )
                }
                entry<Destination.StartPlayback> { key ->
                    StartPlaybackScreen(
                        viewModel = viewModel { graph.startPlaybackViewModel(key, createSavedStateHandle()) },
                        onClose = { backStack.pop() },
                        // Back from Now Playing returns to where Start Playback was opened (FR-015).
                        onOpenRadio = { backStack.push(Destination.Radio) },
                        onStarted = { started ->
                            backStack.showStarted(Destination.NowPlaying(started.routeId, started.startedAfterSeq, started.targetName))
                        },
                        onOpenSettings = {
                            graph.settingsNavigator.openSheet()
                            backStack.selectTab(Destination.Settings)
                        },
                        onExitApp = onExit,
                    )
                }
            },
        )
        if (backStack.showsBottomBar) {
            BottomBar(
                selected = backStack.currentTab,
                onSelectRooms = { backStack.selectTab(Destination.Rooms) },
                onOpenSources = {
                    graph.settingsNavigator.select(SettingsTab.Sources)
                    backStack.selectTab(Destination.Settings)
                },
                onSelectSettings = { backStack.selectTab(Destination.Settings) },
            )
        }
    }
}
