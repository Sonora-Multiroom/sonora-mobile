package sonora.multiroom.mobile.android

import sonora.multiroom.mobile.R
import sonora.multiroom.mobile.ui.session.PublishedShareTarget
import sonora.multiroom.mobile.ui.session.ShareTargetPublisher
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat

/**
 * The direct-share targets as Android's sharing shortcuts (MOB-011). Only from Android 10: below
 * it the share sheet has no way to use them.
 */
class ShortcutSharePublisher(private val context: Context) : ShareTargetPublisher {
    private val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    override val maxCount: Int
        get() = if (supported) ShortcutManagerCompat.getMaxShortcutCountPerActivity(context) else 0

    override fun publish(targets: List<PublishedShareTarget>): Boolean {
        if (!supported) return true
        return attempt("publish") {
            ShortcutManagerCompat.setDynamicShortcuts(context, targets.mapIndexed(::shortcut))
        }
    }

    override fun clear() {
        if (!supported) return
        attempt("clear") {
            ShortcutManagerCompat.removeAllDynamicShortcuts(context)
            true
        }
    }

    override fun reportUsed(id: String) {
        if (!supported) return
        attempt("report") {
            ShortcutManagerCompat.reportShortcutUsed(context, id)
            true
        }
    }

    private fun shortcut(rank: Int, target: PublishedShareTarget): ShortcutInfoCompat {
        // Android rejects an empty label.
        val name = target.name.ifBlank { target.id }
        return ShortcutInfoCompat.Builder(context, target.id)
            .setShortLabel(name)
            .setLongLabel(name)
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setCategories(setOf(SHARE_CATEGORY))
            .setLongLived(true)
            .setRank(rank)
            // For a tap in the launcher's long-press menu. ACTION_SEND here would keep the
            // shortcut out of the share sheet.
            .setIntent(
                Intent(Intent.ACTION_DEFAULT)
                    .setComponent(ComponentName(context, MainActivity::class.java))
                    .putExtra(MainActivity.EXTRA_TARGET, target.id),
            )
            .build()
    }

    /** The share sheet is a convenience: a refusal of the system service must not end the app. */
    private fun attempt(what: String, call: () -> Boolean): Boolean =
        try {
            call()
        } catch (e: RuntimeException) {
            Log.w("ShareTargets", "Could not $what the share targets", e)
            false
        }

    private companion object {
        /** The same as in res/xml/shortcuts.xml. */
        const val SHARE_CATEGORY = "sonora.multiroom.mobile.category.SHARE_TARGET"
    }
}
