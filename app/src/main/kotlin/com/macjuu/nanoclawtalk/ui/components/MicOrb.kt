package com.macjuu.nanoclawtalk.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.macjuu.nanoclawtalk.R
import com.macjuu.nanoclawtalk.ui.theme.AppTheme
import com.macjuu.nanoclawtalk.ui.theme.OrbShape

enum class OrbState { IDLE, LISTENING, SPEAKING }

/**
 * The voice control: a 52 dp rounded-square orb. Idle shows the mic; listening shows a stop
 * glyph inside an accent ring; speaking shows the mic tinted active. A static ring (not an
 * infinite pulse) keeps compose tests and Roborazzi screenshots deterministic.
 */
@Composable
fun MicOrb(
    state: OrbState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = AppTheme.colors
    val active = state != OrbState.IDLE
    val background = if (active) colors.orbActiveBackground else colors.orbIdleBackground
    val foreground = if (active) colors.orbActiveForeground else colors.orbIdleForeground
    val description =
        stringResource(
            when (state) {
                OrbState.IDLE -> R.string.conversation_orb_idle
                OrbState.LISTENING -> R.string.conversation_orb_listening
                OrbState.SPEAKING -> R.string.conversation_stop_speaking
            },
        )
    val shape = OrbShape
    Box(
        modifier =
            modifier
                .size(52.dp)
                .clip(shape)
                .background(background)
                .border(
                    width = if (state == OrbState.LISTENING) 2.dp else 1.dp,
                    color = if (active) colors.orbListeningRing else colors.fieldBorder,
                    shape = shape,
                ).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(if (state == OrbState.LISTENING) R.drawable.ic_stop else R.drawable.ic_mic),
            contentDescription = null,
            tint = foreground,
            modifier = Modifier.size(22.dp),
        )
    }
}
