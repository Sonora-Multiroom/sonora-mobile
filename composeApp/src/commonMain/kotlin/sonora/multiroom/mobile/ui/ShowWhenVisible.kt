package sonora.multiroom.mobile.ui

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle

/**
 * Shows [message] only while the screen is visible, and reports it [shown] once [show] has finished
 * there. A snackbar's time runs out in the background too, so a notice posted while the app was left
 * would never be seen; one cut short by leaving is shown again in full.
 */
suspend fun Lifecycle.showWhenVisible(message: String, show: suspend (String) -> Unit, shown: () -> Unit) {
    var done = false
    repeatOnLifecycle(Lifecycle.State.STARTED) {
        if (done) return@repeatOnLifecycle
        show(message)
        done = true
        shown()
    }
}
