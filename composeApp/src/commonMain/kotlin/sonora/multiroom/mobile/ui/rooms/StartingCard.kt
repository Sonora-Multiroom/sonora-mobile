package sonora.multiroom.mobile.ui.rooms

import sonora.multiroom.mobile.domain.StartingCard
import sonora.multiroom.mobile.ui.theme.SonoraTheme
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The app's own start that the hub has not shown yet (design/screens/RoomsStarting.dc.html). No
 * control and nothing like progress: the hub has no playback to act on.
 */
@Composable
internal fun StartingCardView(card: StartingCard, stale: Boolean, modifier: Modifier = Modifier) {
    val colors = SonoraTheme.colors
    val type = SonoraTheme.type
    val kind = colors.forKind(card.kind)
    val primary = if (stale) colors.textMuted else colors.text
    val outline = colors.sheetHandle
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surfaceSunken, SonoraTheme.shapes.card)
            // The design's dashed outline, inside the card's rounded corners.
            .drawBehind {
                val stroke = 1.dp.toPx()
                drawRoundRect(
                    color = outline,
                    topLeft = Offset(stroke / 2, stroke / 2),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(22.dp.toPx()),
                    style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                )
            }
            .padding(14.dp)
            // Read as one status, once.
            .clearAndSetSemantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = startingCardSpoken(card)
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier.size(56.dp).background(kind.tile, SonoraTheme.shapes.tile),
            contentAlignment = Alignment.Center,
        ) {
            Icon(iconForKind(card.kind), contentDescription = null, tint = kind.icon, modifier = Modifier.size(26.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    card.title,
                    style = type.cardTitle,
                    color = primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (card.isGroup) {
                    Text(
                        "Group",
                        style = type.label12.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.badgeText,
                        modifier = Modifier
                            .background(colors.badge, SonoraTheme.shapes.badge)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(card.what, style = type.body14, color = primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PulseDot(still = stale)
                Text("Starting…", style = type.body13, color = if (stale) colors.textMuted else colors.textSoft)
            }
        }
    }
}

/** The dot that says something is on its way. It stands still when stale or with animations off. */
@Composable
internal fun PulseDot(still: Boolean = false, modifier: Modifier = Modifier) {
    val moving = canScroll(stale = still, windowFocused = true, animationScale = animationScale())
    val alpha = if (moving) {
        val transition = rememberInfiniteTransition()
        val value by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.3f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 700), RepeatMode.Reverse),
        )
        value
    } else {
        1f
    }
    Box(
        modifier
            .size(7.dp)
            .graphicsLayer { this.alpha = alpha }
            .background(SonoraTheme.colors.accent, CircleShape),
    )
}
