package sonora.multiroom.mobile.android

import sonora.multiroom.mobile.App
import sonora.multiroom.mobile.domain.IntentFields
import sonora.multiroom.mobile.domain.readIncoming
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.pm.ShortcutManagerCompat

/** One instance (`singleTask`), so a share always reaches the one back stack (MOB-011). */
class MainActivity : ComponentActivity() {
    private val graph get() = (application as SonoraApplication).graph

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        receive(intent, restored = savedInstanceState != null, coldStart = true)
        val graph = graph
        setContent { App(graph, onExit = { finish() }) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent, restored = false, coldStart = false)
    }

    /** Only copies the intent's fields; what they mean is decided in shared code. */
    private fun receive(intent: Intent, restored: Boolean, coldStart: Boolean) {
        val fields = IntentFields(
            action = intent.action,
            type = intent.type,
            text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT),
            shortcutId = intent.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID),
            targetExtra = intent.getStringExtra(EXTRA_TARGET),
            launchedFromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0,
            restored = restored,
            coldStart = coldStart,
        )
        readIncoming(fields)?.let(graph.shareCoordinator::receive)
    }

    companion object {
        /** Carried by the app's own shortcuts: the shortcut id of the room or group. */
        const val EXTRA_TARGET = "sonora.multiroom.mobile.extra.TARGET"
    }
}
