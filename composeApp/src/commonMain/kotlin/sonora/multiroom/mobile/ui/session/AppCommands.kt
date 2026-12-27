package sonora.multiroom.mobile.ui.session

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/** Where the app is told to go from outside a screen. */
sealed interface AppCommand {
    data object ShowRooms : AppCommand

    /** The draft waits in [SharedDrafts] under [shareId]. */
    data class OpenStartPlayback(val shareId: Long) : AppCommand
}

/**
 * Navigation asked for by app-wide code (MOB-011). Each command is delivered once, also when it was
 * sent before the navigation started collecting, as on a cold start.
 */
class AppCommands {
    private val channel = Channel<AppCommand>(Channel.BUFFERED)
    val commands: Flow<AppCommand> = channel.receiveAsFlow()

    fun send(command: AppCommand) {
        channel.trySend(command)
    }
}
