package com.macjuu.nanoclawtalk.diagnostics

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.macjuu.nanoclawtalk.BuildConfig
import com.macjuu.nanoclawtalk.R
import com.macjuu.nanoclawtalk.push.PushDiagnostics
import com.macjuu.nanoclawtalk.ui.components.ScreenTopBar
import com.macjuu.nanoclawtalk.ui.components.SectionCard
import com.macjuu.nanoclawtalk.ui.theme.AppTheme
import com.macjuu.nanoclawtalk.ui.theme.CodeShape
import com.macjuu.nanoclawtalk.ui.theme.MonoCode
import com.macjuu.nanoclawtalk.ui.theme.MonoLabel
import com.macjuu.nanoclawtalk.ui.theme.Spacing
import com.macjuu.nanoclawtalk.voice.VoiceDiagnostics
import kotlinx.coroutines.launch

fun currentDiagnosticsSnapshot(context: Context): DiagnosticsSnapshot {
    val runtime = Runtime.getRuntime()
    val usedMb = ((runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)).toInt()
    val maxMb = (runtime.maxMemory() / (1024 * 1024)).toInt()
    val heapClassMb = context.getSystemService(ActivityManager::class.java)?.memoryClass ?: 0
    return DiagnosticsSnapshot(
        appVersionName = BuildConfig.VERSION_NAME,
        appVersionCode = BuildConfig.VERSION_CODE,
        manufacturer = Build.MANUFACTURER,
        model = Build.MODEL,
        androidRelease = Build.VERSION.RELEASE,
        sdkInt = Build.VERSION.SDK_INT,
        supportedAbis = Build.SUPPORTED_ABIS.toList(),
        memoryUsedMb = usedMb,
        memoryMaxMb = maxMb,
        heapClassMb = heapClassMb,
    )
}

@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val voiceMetrics by VoiceDiagnostics.metrics.collectAsStateWithLifecycle()
    val pushMetrics by PushDiagnostics.metrics.collectAsStateWithLifecycle()
    val snapshot = remember { currentDiagnosticsSnapshot(context) }
    val sections = DiagnosticsFormatter.sections(snapshot, voiceMetrics, pushMetrics)
    val report = DiagnosticsFormatter.format(snapshot, voiceMetrics, pushMetrics)
    DiagnosticsScreenContent(
        snapshot = snapshot,
        sections = sections,
        report = report,
        onBack = onBack,
        onCopy = { copyReport(context, report) },
        onShare = { shareReport(context, report) },
    )
}

internal fun copyReport(
    context: Context,
    report: String,
) {
    context
        .getSystemService(ClipboardManager::class.java)
        ?.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.diagnostics_title), report))
}

internal fun shareReport(
    context: Context,
    report: String,
) {
    val send =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, report)
        }
    context.startActivity(Intent.createChooser(send, context.getString(R.string.diagnostics_share_chooser)))
}

@Composable
internal fun DiagnosticsScreenContent(
    snapshot: DiagnosticsSnapshot,
    sections: List<DiagnosticsSection>,
    report: String,
    onBack: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    val colors = AppTheme.colors
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val copiedText = stringResource(R.string.diagnostics_copied)
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            ScreenTopBar(
                title = stringResource(R.string.diagnostics_title),
                onBack = onBack,
                modifier = Modifier.statusBarsPadding(),
            )
        },
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = colors.savedSnackbar,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                )
            }
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text(
                text = DiagnosticsFormatter.header(snapshot),
                style = MonoLabel.copy(letterSpacing = 1.2.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            sections.forEach { section ->
                SectionCard(title = stringResource(sectionTitleRes(section.kind))) {
                    Column(modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm)) {
                        section.rows.forEachIndexed { index, row ->
                            if (index > 0) {
                                androidx.compose.material3.HorizontalDivider(
                                    color = colors.divider,
                                    modifier = Modifier.padding(vertical = Spacing.xs),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                Text(
                                    text = row.label.uppercase(),
                                    style = MonoLabel,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(0.42f),
                                )
                                Text(
                                    text = row.value,
                                    style = MonoCode.copy(fontSize = 12.sp, lineHeight = 17.sp),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(0.58f),
                                )
                            }
                        }
                    }
                }
            }
            SectionCard(title = stringResource(R.string.diagnostics_section_report)) {
                Column(
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Text(
                        text = report,
                        style = MonoCode.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        color = colors.codeForeground,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(CodeShape)
                                .background(colors.codeBackground)
                                .border(1.dp, colors.codeBorder, CodeShape)
                                .padding(Spacing.md),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        OutlinedButton(
                            onClick = {
                                onCopy()
                                scope.launch { snackbarHostState.showSnackbar(copiedText) }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_copy),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.diagnostics_copy),
                                modifier = Modifier.padding(start = Spacing.sm),
                            )
                        }
                        Button(
                            onClick = onShare,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_share),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.diagnostics_share),
                                modifier = Modifier.padding(start = Spacing.sm),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun sectionTitleRes(kind: DiagnosticsSectionKind): Int =
    when (kind) {
        DiagnosticsSectionKind.APP -> R.string.diagnostics_section_app
        DiagnosticsSectionKind.VOICE -> R.string.diagnostics_section_voice
        DiagnosticsSectionKind.PUSH -> R.string.diagnostics_section_push
    }
