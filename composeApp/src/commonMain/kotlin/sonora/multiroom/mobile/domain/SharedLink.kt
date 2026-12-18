package sonora.multiroom.mobile.domain

/**
 * The link taken from text another app shared (MOB-011). [explicit] is true when an `http(s)`
 * address was found in it; only then may a direct share start without a tap.
 */
data class SharedLink(val text: String, val explicit: Boolean)

private val HTTP_ADDRESS = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

private const val SENTENCE_MARKS = ".,;:"
private val BRACKETS = mapOf(')' to '(', ']' to '[', '}' to '{')

/**
 * The first `http(s)` address of [text], up to the first whitespace and without the punctuation
 * that closes the sentence around it; the whole text, trimmed, when there is none. Nothing inside
 * the address is rewritten.
 */
fun extractSharedLink(text: String): SharedLink {
    val found = HTTP_ADDRESS.find(text) ?: return SharedLink(text.trim(), explicit = false)
    var address = found.value
    while (address.isNotEmpty() && closesTheSentence(address)) address = address.dropLast(1)
    return SharedLink(address, explicit = true)
}

/** A closing bracket stays while the address opened as many as it closes, as in `/Foo_(bar)`. */
private fun closesTheSentence(address: String): Boolean {
    val last = address.last()
    if (last in SENTENCE_MARKS) return true
    val opening = BRACKETS[last] ?: return false
    return address.count { it == last } > address.count { it == opening }
}
