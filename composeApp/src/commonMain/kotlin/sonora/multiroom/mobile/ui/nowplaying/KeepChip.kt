package sonora.multiroom.mobile.ui.nowplaying

import sonora.multiroom.mobile.domain.KeepState
import sonora.multiroom.mobile.ui.theme.SonoraIcons
import sonora.multiroom.mobile.ui.theme.SonoraTheme
import sonora.multiroom.mobile.ui.theme.minTouchTarget
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class KeepChipState { Offer, Keeping, Kept }

/** What the chip shows, or null for none. The hub's "kept" wins over a request still awaited. */
fun keepChipState(keep: KeepState, keeping: Boolean): KeepChipState? = when (keep) {
    KeepState.None -> null
    KeepState.Kept -> KeepChipState.Kept
    KeepState.Offer -> if (keeping) KeepChipState.Keeping else KeepChipState.Offer
}

/**
 * The art panel's bottom right chip (design/screens/NowPlayingKeep.dc.html): "Keep station", then
 * "Keeping…", then a plain "Kept" label. One node in all three states, so that the change to "Kept"
 * is announced. [enabled] is false while the hub cannot be reached.
 */
@Composable
fun KeepChip(state: KeepChipState, enabled: Boolean, onKeep: () -> Unit, modifier: Modifier = Modifier) {
    val colors = SonoraTheme.colors
    val kept = state == KeepChipState.Kept
    val offer = state == KeepChipState.Offer
    val clickable = offer && enabled
    val description = when (state) {
        KeepChipState.Offer -> "Keep this station"
        KeepChipState.Keeping -> "Keeping this station"
        KeepChipState.Kept -> "Kept"
    }
    val color = if (kept) colors.positive else colors.warningText

    Box(
        modifier = modifier
            .height(minTouchTarget)
            .alpha(if (kept || clickable) 1f else 0.5f)
            .then(if (kept) Modifier else Modifier.clickable(enabled = clickable, role = Role.Button, onClick = onKeep))
            .semantics(mergeDescendants = true) {
                contentDescription = description
                if (kept) liveRegion = LiveRegionMode.Polite
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .background(colors.badgeScrim, SonoraTheme.shapes.chip)
                .then(if (offer) Modifier.border(1.dp, colors.accent, SonoraTheme.shapes.chip) else Modifier)
                .padding(horizontal = 8.dp, vertical = 5.dp)
                .clearAndSetSemantics { },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (kept) SonoraIcons.Check else SonoraIcons.Bookmark, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
            Text(
                when (state) {
                    KeepChipState.Offer -> "KEEP STATION"
                    KeepChipState.Keeping -> "KEEPING…"
                    KeepChipState.Kept -> "KEPT"
                },
                style = SonoraTheme.type.label12.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.88.sp),
                color = color,
            )
        }
    }
}
