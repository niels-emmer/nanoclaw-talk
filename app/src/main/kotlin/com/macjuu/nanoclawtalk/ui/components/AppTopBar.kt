package com.macjuu.nanoclawtalk.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.macjuu.nanoclawtalk.R
import com.macjuu.nanoclawtalk.ui.theme.AppTheme
import com.macjuu.nanoclawtalk.ui.theme.MonoLabel
import com.macjuu.nanoclawtalk.ui.theme.MonoWordmark
import com.macjuu.nanoclawtalk.ui.theme.Spacing

/**
 * Top bar: brand mark, wordmark + host label, connection status pill and an overflow menu
 * (Search, Sessions, New session, Compact context, Settings, Diagnostics). Replaces the
 * earlier two text buttons.
 */
@Composable
fun AppTopBar(
    statusText: String,
    statusTone: StatusTone,
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onSearch: () -> Unit = {},
    onSessions: () -> Unit = {},
    onNewSession: () -> Unit = {},
    onCompact: () -> Unit = {},
    /** Compact is a turn for the active session: disabled while an older one is shown (D33). */
    compactEnabled: Boolean = true,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.app_name),
    subtitle: String? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val colors = AppTheme.colors
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .background(colors.topBarBackground)
                .padding(start = Spacing.lg, end = Spacing.xs, top = Spacing.sm, bottom = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        BrandMark()
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title.uppercase(),
                style = MonoWordmark,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MonoLabel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        StatusPill(text = statusText, tone = statusTone)
        Box {
            IconButton(
                onClick = { menuOpen = true },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_more_vert),
                    contentDescription = stringResource(R.string.action_more),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_search)) },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.ic_search), contentDescription = null)
                    },
                    onClick = {
                        menuOpen = false
                        onSearch()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_sessions)) },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.ic_sessions), contentDescription = null)
                    },
                    onClick = {
                        menuOpen = false
                        onSessions()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_new_session)) },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                    },
                    onClick = {
                        menuOpen = false
                        onNewSession()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_compact)) },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.ic_compact), contentDescription = null)
                    },
                    enabled = compactEnabled,
                    onClick = {
                        menuOpen = false
                        onCompact()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_settings)) },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = null)
                    },
                    onClick = {
                        menuOpen = false
                        onOpenSettings()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_diagnostics)) },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.ic_activity), contentDescription = null)
                    },
                    onClick = {
                        menuOpen = false
                        onOpenDiagnostics()
                    },
                )
            }
        }
    }
}
