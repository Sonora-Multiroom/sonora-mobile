package sonora.multiroom.mobile.ui.sharetargets

/** The words of "Play from other apps" and of its row in Settings (design/screens/ShareTargets.dc.html). */
object ShareTargetsText {
    const val TITLE = "Play from other apps"
    const val BACK = "Back"
    const val INTRO =
        "When you share a link from YouTube, SoundCloud or another app, Sonora offers the rooms and groups " +
            "switched on here. Pick one and the link plays there."
    const val RANKING = "Android decides how many the share sheet shows. The ones you use most come first."
    const val ROOMS = "Rooms"
    const val GROUPS = "Groups"
    const val OFF_NOTE = "Off · not offered while off"

    fun offeredLine(selected: Int, total: Int) = "$selected of $total rooms and groups offered"

    /** What a switch is for; its on or off state is announced by the role. */
    fun switchLabel(name: String, turnedOffNote: Boolean): String {
        val label = "$name, offered when you share a link from another app"
        return if (turnedOffNote) "$label. Off, not offered while off" else label
    }
}
