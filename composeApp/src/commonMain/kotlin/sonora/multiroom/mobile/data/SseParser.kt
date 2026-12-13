package sonora.multiroom.mobile.data

/** One server-sent event: the `event` field and its `data` lines joined. */
internal data class SseEvent(val event: String, val data: String)

/**
 * Gathers the lines of an event stream into events. Only `event` and `data` matter to the app:
 * comments, `id` and blocks that name no event produce nothing.
 */
internal class SseParser {
    private var event: String? = null
    private val data = mutableListOf<String>()

    /** Takes one line without its line end; returns the event a blank line completes. */
    fun feed(line: String): SseEvent? {
        if (line.isEmpty()) {
            val complete = event?.let { SseEvent(it, data.joinToString("\n")) }
            event = null
            data.clear()
            return complete
        }
        val colon = line.indexOf(':')
        // A line starting with a colon is a comment.
        if (colon == 0) return null
        val field = if (colon < 0) line else line.substring(0, colon)
        val value = if (colon < 0) "" else line.substring(colon + 1).removePrefix(" ")
        when (field) {
            "event" -> event = value
            "data" -> data += value
        }
        return null
    }
}
