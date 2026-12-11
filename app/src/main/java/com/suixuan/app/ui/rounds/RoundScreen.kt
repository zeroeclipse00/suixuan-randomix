package com.suixuan.app.ui.rounds

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Displays persisted round progress. Random selection and retry identity belong to the coordinator. */
@Composable
fun RoundScreen(
    state: RoundUiState,
    roundDraw: () -> Unit,
    retry: () -> Unit,
    restart: (id: String, revision: Long) -> Unit,
    back: () -> Unit,
) {
    val session = state.session
    var restartRevision by rememberSaveable(session?.id) { mutableStateOf<Long?>(null) }
    // Close the same-frame double-tap gap before the coordinator's busy state is recomposed.
    var submitted by remember(session?.id, session?.revision, state.loading, state.busy, state.pending, state.error) {
        mutableStateOf(false)
    }
    val canAct = state.editable && !submitted
    val picked = session?.pickedIds.orEmpty().mapNotNull { id -> session?.items?.firstOrNull { it.id == id } }
    val latest = picked.lastOrNull()

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("roundList"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "roundHeader") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("不重复抽签", style = MaterialTheme.typography.headlineMedium)
                    Text("一轮中每项只抽一次，进度保存在本机。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (state.loading || state.busy) item(key = "roundLoading") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().testTag("roundLoading"))
                    Text(if (state.loading) "正在读取抽签轮次…" else "正在确认保存…", style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (state.error != null || state.pending || state.readFailed) item(key = "roundError") {
                Card(Modifier.fillMaxWidth().testTag("roundError"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(state.error ?: if (state.pending) "保存状态待确认。" else "读取轮次失败。",
                            color = MaterialTheme.colorScheme.onErrorContainer)
                        Text(if (state.pending) "当前操作会被保留。重试同一次保存，不会另抽一次；确认保存后再揭示新结果。"
                            else if (state.readFailed) "重新读取当前轮次，已保存进度不会重置。"
                            else "请核对当前已保存的名单和进度，再重试操作。", style = MaterialTheme.typography.bodySmall)
                        if (state.pending || state.readFailed) {
                            TextButton(onClick = {
                                if (!submitted) { submitted = true; retry() }
                            }, enabled = !state.loading && !state.busy && !submitted,
                                modifier = Modifier.testTag("roundRetry")) {
                                Text(if (state.pending) "重试同一次保存" else "重新读取轮次")
                            }
                        }
                    }
                }
            }
            if (session == null && !state.loading && !state.busy && state.error == null && !state.pending) {
                item(key = "roundEmpty") {
                    Text("还没有抽签轮次。返回模板，选择一个模板开始。",
                        modifier = Modifier.testTag("roundEmpty"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = back, modifier = Modifier.testTag("roundBack")) { Text("去模板") }
                }
            }
            if (session != null) {
                item(key = "roundSource") {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("来源模板：${session.source.name} · v${session.source.revision}",
                                modifier = Modifier.testTag("roundSource"), style = MaterialTheme.typography.titleMedium)
                            Text("按开轮时的 ${session.items.size} 个选项抽取。修改或删除模板不会改变本轮名单。",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("已抽 ${session.pickedIds.size} / ${session.items.size} · 剩余 ${session.remaining.size} 项",
                                modifier = Modifier.testTag("roundProgress"), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                item(key = "roundResult") {
                    Card(Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (state.pending || state.busy) "上次已保存结果" else "最近一次已保存结果",
                                style = MaterialTheme.typography.labelLarge)
                            Text(latest?.label ?: "尚未抽取", modifier = Modifier.testTag("roundResult")
                                .semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                item(key = "roundActions") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (session.remaining.isEmpty()) {
                            Text("本轮已抽完", modifier = Modifier.testTag("roundExhausted"),
                                style = MaterialTheme.typography.titleLarge)
                            Text("全部选项都已抽中一次。确认重新开始后，会清空本轮顺序并恢复全部选项。",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { restartRevision = session.revision }, enabled = canAct,
                            modifier = Modifier.fillMaxWidth().testTag("roundRestart")) { Text("重新开始这一轮") }
                    }
                }
                item(key = "roundPickedHeader") {
                    Text("已抽顺序 · ${picked.size}", style = MaterialTheme.typography.titleLarge)
                }
                if (picked.isEmpty()) item(key = "roundPickedEmpty") {
                    Text("还没有已抽项目。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                itemsIndexed(picked, key = { _, item -> "picked:${item.id}" }) { index, item ->
                    Text("${index + 1}. ${item.label}", modifier = Modifier.fillMaxWidth().testTag("roundPicked_${item.id}"))
                }
                item(key = "roundRemainingHeader") {
                    Text("剩余选项 · ${session.remaining.size}", style = MaterialTheme.typography.titleLarge)
                }
                itemsIndexed(session.remaining, key = { _, item -> "remaining:${item.id}" }) { _, item ->
                    Text(item.label, modifier = Modifier.fillMaxWidth().testTag("roundRemaining_${item.id}"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (session != null) {
            Button(onClick = {
                if (canAct && !submitted && session.remaining.isNotEmpty()) { submitted = true; roundDraw() }
            }, enabled = canAct && session.remaining.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                    .heightIn(min = 52.dp).testTag("roundDraw")) {
                Text(if (state.busy) "正在确认保存…" else if (session.remaining.isEmpty()) "本轮已抽完" else "抽取下一项")
            }
        }
    }

    val expectedRevision = restartRevision
    if (expectedRevision != null && session != null) {
        val stillCurrent = expectedRevision == session.revision
        AlertDialog(onDismissRequest = { restartRevision = null },
            modifier = Modifier.testTag("roundRestartConfirm"),
            title = { Text("重新开始这一轮？") },
            text = { Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("清空本轮已抽顺序，恢复开轮时的 ${session.items.size} 个选项。已保存的历史记录会保留。")
                Text("来源仍为：${session.source.name} · v${session.source.revision}，不会载入模板的新版本。")
                if (!stillCurrent) Text("本轮进度已变化，请关闭后重新确认。")
            } },
            confirmButton = { TextButton(onClick = {
                if (canAct && !submitted && stillCurrent) {
                    submitted = true
                    restartRevision = null
                    restart(session.id, expectedRevision)
                }
            }, enabled = canAct && stillCurrent, modifier = Modifier.testTag("roundConfirmRestart")) { Text("确认重新开始") } },
            dismissButton = { TextButton(onClick = { restartRevision = null },
                modifier = Modifier.testTag("roundCancelRestart")) { Text("保留本轮进度") } })
    }
}
