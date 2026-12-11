package com.suixuan.app.ui.tools

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.suixuan.app.ui.AppState

/** Keeps the action visible while tool content scrolls on short screens and with large text. */
@Composable
internal fun ToolScaffold(
    state: AppState,
    title: String,
    subtitle: String,
    actionLabel: String,
    actionTag: String,
    draw: () -> Unit,
    retry: () -> Unit,
    enabled: Boolean = true,
    showError: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().imePadding()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.loading || state.savingConfig) {
                LinearProgressIndicator(Modifier.fillMaxWidth().testTag("toolLoading"))
                Text(if (state.loading) "正在读取配置…" else "正在保存配置…",
                    style = MaterialTheme.typography.bodySmall)
            }
            content()
            if (showError) ToolErrorPanel(state, retry)
        }
        Button(
            onClick = draw,
            enabled = state.editable && enabled,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                .heightIn(min = 52.dp).testTag(actionTag),
        ) {
            Text(
                when {
                    state.animating -> "正在揭示…"
                    state.busy -> "正在确认保存…"
                    state.savingConfig -> "正在保存配置…"
                    else -> actionLabel
                },
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
internal fun ToolErrorPanel(state: AppState, retry: () -> Unit) {
    state.error?.let { message ->
        Card(
            modifier = Modifier.fillMaxWidth().testTag("toolError"),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(message, color = MaterialTheme.colorScheme.onErrorContainer)
                if (state.pendingSave) {
                    TextButton(onClick = retry, enabled = !state.busy,
                        modifier = Modifier.testTag("retrySave")) { Text("重试保存") }
                }
            }
        }
    }
}

internal fun AppState.canRevealToolResult(): Boolean =
    !loading && !animating && !busy && !pendingSave && result != null

@Composable
internal fun ToolResultPanel(
    state: AppState,
    emptyText: String,
    resultText: String? = null,
    resultTag: String = "toolResult",
    resultLabel: String = "这次的结果",
    animatingLabel: String = "正在揭示结果",
) {
    val canReveal = state.canRevealToolResult()
    val resultLocation = remember { BringIntoViewRequester() }
    LaunchedEffect(canReveal, state.result?.request?.id) {
        if (canReveal) resultLocation.bringIntoView()
    }
    Card(
        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(resultLocation),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                when {
                    state.animating -> animatingLabel
                    state.busy -> "正在确认保存"
                    state.pendingSave -> "保存状态待确认"
                    else -> resultLabel
                },
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                when {
                    canReveal -> resultText ?: state.result!!.displayText
                    state.animating -> "稍等片刻…"
                    state.busy || state.pendingSave -> "确认保存后再揭示"
                    else -> emptyText
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag(resultTag).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** Only reveals an already-persisted result: no random generation or history writes. */
@Composable
internal fun toolRevealProgress(state: AppState, finish: (String?) -> Unit, durationMillis: Int = 1000): Float {
    val progress = remember { Animatable(1f) }
    val onFinished by rememberUpdatedState(finish)
    LaunchedEffect(state.result?.request?.id, state.animating, state.reduceMotion) {
        val id = state.result?.request?.id
        if (state.animating && id != null) {
            if (!state.reduceMotion) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(durationMillis, easing = FastOutSlowInEasing))
            } else {
                progress.snapTo(1f)
            }
            onFinished(id)
        } else {
            progress.snapTo(1f)
        }
    }
    return progress.value
}
