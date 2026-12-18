package sonora.multiroom.mobile.ui.rooms

import sonora.multiroom.mobile.domain.StartingCard
import sonora.multiroom.mobile.domain.SourceKind
import sonora.multiroom.mobile.domain.CardStatus
import sonora.multiroom.mobile.domain.NowPlayingCard
import sonora.multiroom.mobile.domain.kindLabel

internal fun statusWord(status: CardStatus): String = when (status) {
    CardStatus.Playing -> "Playing"
    CardStatus.Paused -> "Paused"
    CardStatus.LiveStream -> "Live stream"
    CardStatus.Starting -> "Starting…"
    CardStatus.Stopping -> "Stopping…"
    CardStatus.Failed -> "Couldn't play"
    CardStatus.Unknown -> "Unknown"
}

/**
 * The card's third line (data-model.md "CardStatus"). A single room prefixes the kind to the plain
 * "Playing"/"Paused" states ("File · Paused"); a group prefixes its members instead
 * ("Living Room + Kitchen · Live stream"). A single room playing a radio station says so too
 * ("Radio · Live stream", MOB-009). A card needing attention appends "Not connected".
 */
fun statusLine(card: NowPlayingCard): String {
    val word = statusWord(card.status)
    val line = if (card.isGroup) {
        (card.memberNames.joinToString(" + ").takeIf { it.isNotEmpty() }?.let { "$it · $word" }) ?: word
    } else if (card.status == CardStatus.Playing || card.status == CardStatus.Paused ||
        (card.status == CardStatus.LiveStream && card.kind == SourceKind.Radio)
    ) {
        "${kindLabel(card.kind)} · $word"
    } else {
        word
    }
    return if (card.notConnected) "$line · Not connected" else line
}

/** What TalkBack says for the "Starting…" card. */
internal fun startingCardSpoken(card: StartingCard): String {
    // A link has no name yet; "a link" reads as a sentence.
    val what = if (card.kind == SourceKind.Link && card.what == "Link") "a link" else card.what
    return "Starting $what in ${card.title}"
}
