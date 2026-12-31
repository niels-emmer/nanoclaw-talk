package com.macjuu.nanoclawtalk.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.macjuu.nanoclawtalk.R
import com.macjuu.nanoclawtalk.data.HostState
import com.macjuu.nanoclawtalk.ui.ActivityAge
import com.macjuu.nanoclawtalk.ui.activityAge
import com.macjuu.nanoclawtalk.ui.shortModelName
import com.macjuu.nanoclawtalk.ui.theme.MonoLabel
import com.macjuu.nanoclawtalk.ui.theme.Spacing
import java.time.Instant

/**
 * The state chip (D31): one quiet monospace line under the top bar saying who answers, with
 * what model, how full the context window is and when the host was last active — e.g.
 * `MARVIN · CLAUDE-SONNET-4-5 · CTX 12% · 4M AGO`. Read-only; renders nothing until the host
 * state has loaded.
 */
@Composable
fun StateChip(
    state: HostState?,
    modifier: Modifier = Modifier,
    now: Instant = Instant.now(),
) {
    if (state == null) return
    val parts =
        buildList {
            state.agent?.let { add(it) }
            state.model?.let { add(shortModelName(it)) }
            state.contextPercent?.let { add(stringResource(R.string.state_chip_context, it)) }
            activityAge(state.lastActive, now)?.let { age ->
                add(
                    when (age) {
                        ActivityAge.Now -> stringResource(R.string.state_chip_active_now)
                        is ActivityAge.Minutes -> stringResource(R.string.state_chip_active_minutes, age.value)
                        is ActivityAge.Hours -> stringResource(R.string.state_chip_active_hours, age.value)
                        is ActivityAge.Days -> stringResource(R.string.state_chip_active_days, age.value)
                    },
                )
            }
        }
    if (parts.isEmpty()) return
    Text(
        text = parts.joinToString(" · ").uppercase(),
        style = MonoLabel,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.xxs),
    )
}
