package sonora.multiroom.mobile.ui

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import sonora.multiroom.mobile.runViewModelTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ShowWhenVisibleTest {
    private class Screen : LifecycleOwner {
        private val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
        fun show() { registry.currentState = Lifecycle.State.RESUMED }
        fun leave() { registry.currentState = Lifecycle.State.CREATED }
    }

    /** A message that stays 4 s, as a snackbar does. */
    private class Shown(val at: MutableList<Long> = mutableListOf(), var count: Int = 0) {
        lateinit var job: Job
    }

    private fun TestScope.post(screen: Screen): Shown {
        val shown = Shown()
        shown.job = backgroundScope.launch {
            screen.lifecycle.showWhenVisible(
                "Refused",
                show = { shown.at += currentTime; delay(4_000) },
                shown = { shown.count++ },
            )
        }
        runCurrent()
        return shown
    }

    /** Ends the watch while `Main` is still the test's: it cancels on that dispatcher. */
    private fun TestScope.done(shown: Shown) {
        shown.job.cancel()
        runCurrent()
    }

    @Test
    fun aMessageThatArrivesInTheBackgroundWaitsForTheScreen() = runViewModelTest {
        val screen = Screen().apply { leave() }
        val shown = post(screen)
        advanceTimeBy(10_000); runCurrent()
        assertEquals(emptyList(), shown.at)
        assertEquals(0, shown.count)

        screen.show(); runCurrent()
        advanceTimeBy(4_001); runCurrent()
        assertEquals(listOf(10_000L), shown.at)
        assertEquals(1, shown.count)
        done(shown)
    }

    @Test
    fun aMessageCutShortByLeavingIsShownAgainInFull() = runViewModelTest {
        val screen = Screen().apply { show() }
        val shown = post(screen)
        advanceTimeBy(1_000); screen.leave(); runCurrent()
        advanceTimeBy(10_000); runCurrent()
        assertEquals(0, shown.count)

        screen.show(); runCurrent()
        advanceTimeBy(4_001); runCurrent()
        assertEquals(listOf(0L, 11_000L), shown.at)
        assertEquals(1, shown.count)
        done(shown)
    }

    @Test
    fun aMessageShownInFullDoesNotComeBack() = runViewModelTest {
        val screen = Screen().apply { show() }
        val shown = post(screen)
        advanceTimeBy(4_001); runCurrent()
        screen.leave(); runCurrent()
        screen.show(); runCurrent()
        assertEquals(listOf(0L), shown.at)
        assertEquals(1, shown.count)
        done(shown)
    }
}
