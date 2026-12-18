package sonora.multiroom.mobile.ui.session

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class AppCommandsTest {
    @Test
    fun aCommandSentBeforeAnyoneCollectsArrivesOnce() = runTest {
        val commands = AppCommands()
        commands.send(AppCommand.ShowRooms)
        assertEquals(AppCommand.ShowRooms, commands.commands.first())
    }

    @Test
    fun aSecondCollectorGetsNothingOld() = runTest {
        val commands = AppCommands()
        commands.send(AppCommand.ShowRooms)
        commands.commands.first()
        val later = mutableListOf<AppCommand>()
        backgroundScope.launch { commands.commands.collect { later += it } }
        runCurrent()
        assertEquals(emptyList(), later)
        commands.send(AppCommand.OpenStartPlayback(7))
        runCurrent()
        assertEquals(listOf<AppCommand>(AppCommand.OpenStartPlayback(7)), later)
    }

    @Test
    fun twoCommandsArriveInOrder() = runTest {
        val commands = AppCommands()
        commands.send(AppCommand.OpenStartPlayback(1))
        commands.send(AppCommand.ShowRooms)
        assertEquals(
            listOf(AppCommand.OpenStartPlayback(1), AppCommand.ShowRooms),
            commands.commands.take(2).toList(),
        )
    }
}
