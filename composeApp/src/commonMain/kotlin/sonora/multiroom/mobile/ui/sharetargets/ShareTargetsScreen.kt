package sonora.multiroom.mobile.ui.sharetargets

import sonora.multiroom.mobile.domain.ShareSelectionRow
import sonora.multiroom.mobile.domain.ShareTargetKey
import sonora.multiroom.mobile.ui.rooms.IconCircleButton
import sonora.multiroom.mobile.ui.settings.SectionHeading
import sonora.multiroom.mobile.ui.settings.SettingsCard
import sonora.multiroom.mobile.ui.settings.SonoraSwitch
import sonora.multiroom.mobile.ui.theme.SonoraIcons
import sonora.multiroom.mobile.ui.theme.SonoraTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation

@Composable
fun ShareTargetsScreen(viewModel: ShareTargetsViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsState()

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.onVisible()
            try {
                awaitCancellation()
            } finally {
                viewModel.onHidden()
            }
        }
    }

    ShareTargetsView(state, onBack, viewModel::onToggle, modifier)
}

@Composable
fun ShareTargetsView(
    state: ShareTargetsUiState,
    onBack: () -> Unit,
    onToggle: (ShareTargetKey, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SonoraTheme.colors
    val type = SonoraTheme.type
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconCircleButton(
                icon = SonoraIcons.Back,
                label = ShareTargetsText.BACK,
                background = Color.Transparent,
                tint = colors.textSoft,
                size = 44.dp,
                onClick = onBack,
            )
            Text(ShareTargetsText.TITLE, style = type.cardTitle.copy(fontSize = 20.sp), color = colors.text)
        }

        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(top = 14.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                ShareTargetsText.INTRO,
                style = type.body14.copy(lineHeight = 21.sp),
                color = colors.textSoft,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Text(
                ShareTargetsText.RANKING,
                style = type.body13.copy(lineHeight = 18.85.sp),
                color = colors.textMuted,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp),
            )
            val content = state.content ?: return@Column
            if (content.rooms.isNotEmpty()) {
                SectionHeading(ShareTargetsText.ROOMS)
                SettingsCard(content.rooms) { row -> TargetRow(row, SonoraIcons.Room, 56, onToggle) }
            }
            if (content.groups.isNotEmpty()) {
                SectionHeading(ShareTargetsText.GROUPS, Modifier.padding(top = 6.dp))
                SettingsCard(content.groups) { row -> TargetRow(row, SonoraIcons.GroupStack, 60, onToggle) }
            }
        }
    }
}

/** The whole row is the switch; a chosen target that is turned off keeps it on, dimmed. */
@Composable
private fun TargetRow(
    row: ShareSelectionRow,
    icon: ImageVector,
    minHeight: Int,
    onToggle: (ShareTargetKey, Boolean) -> Unit,
) {
    val colors = SonoraTheme.colors
    val type = SonoraTheme.type
    val offNote = row.selected && row.turnedOff
    val label = ShareTargetsText.switchLabel(row.name, offNote)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight.dp)
            .toggleable(value = row.selected, role = Role.Switch, onValueChange = { onToggle(row.key, it) })
            .semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).background(colors.surfaceRaised, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (row.turnedOff) colors.chevron else colors.textSoft,
                modifier = Modifier.size(18.dp),
            )
        }
        // The description above says it all; the texts would only be read a second time.
        Column(Modifier.weight(1f).clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                row.name,
                style = type.body15.copy(fontWeight = FontWeight.SemiBold),
                color = if (row.turnedOff) colors.textMuted else colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val line = if (offNote) ShareTargetsText.OFF_NOTE else row.memberNames.joinToString(", ")
            if (line.isNotEmpty()) {
                Text(line, style = type.label12, color = colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        SonoraSwitch(checked = row.selected, modifier = Modifier.alpha(if (offNote) 0.5f else 1f))
    }
}
