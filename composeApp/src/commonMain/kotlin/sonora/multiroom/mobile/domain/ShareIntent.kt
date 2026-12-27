package sonora.multiroom.mobile.domain

/** What the Android side copies out of an intent; it decides nothing itself (MOB-011). */
data class IntentFields(
    val action: String?,
    val type: String?,
    val text: CharSequence?,
    /** Set by the share sheet for a direct-share target (Android 10+). */
    val shortcutId: String?,
    /** Carried by the app's own shortcuts, for a tap in the launcher's long-press menu. */
    val targetExtra: String?,
    val launchedFromHistory: Boolean,
    /** The activity was created with a saved state. */
    val restored: Boolean,
    val coldStart: Boolean,
)

/** A share, or a launcher entry, waiting to be handled. */
data class IncomingShare(
    val text: String,
    val shortcutId: String?,
    /** It started the app's activity, so closing what it opens leads back where it came from. */
    val coldStart: Boolean,
    val fromLauncher: Boolean = false,
)

private const val ACTION_SEND = "android.intent.action.SEND"
private const val ACTION_VIEW = "android.intent.action.VIEW"

/**
 * The share or launcher entry an intent brings, read once: a recreated activity and a relaunch
 * from Recents get the original intent again, and must not start it again.
 */
fun readIncoming(fields: IntentFields): IncomingShare? {
    if (fields.restored || fields.launchedFromHistory) return null
    return when (fields.action) {
        ACTION_SEND ->
            if (fields.type?.startsWith("text/") != true) null
            else IncomingShare(fields.text?.toString().orEmpty(), fields.shortcutId, fields.coldStart)

        ACTION_VIEW -> fields.targetExtra?.let { IncomingShare("", it, fields.coldStart, fromLauncher = true) }
        else -> null
    }
}
