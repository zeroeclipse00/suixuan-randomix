package com.suixuan.app.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.suixuan.app.data.StoredDraw
import com.suixuan.app.domain.ToolType
import com.suixuan.app.ui.displayName
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun HistoryScreen(
    state: HistoryUiState,
    canClear: Boolean,
    clear: () -> Unit,
    selectFilter: (ToolType?) -> Unit,
    loadMore: () -> Unit,
    retry: () -> Unit,
) {
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var detail by remember { mutableStateOf<StoredDraw?>(null) }
    val listState = rememberLazyListState()
    val formatter = remember { DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault()) }
    LaunchedEffect(state.filter) {
        detail = null
        listState.scrollToItem(0)
    }
    LaunchedEffect(state.totalCount, state.loading) {
        if (!state.loading && state.totalCount == 0) detail = null
    }
    // The header scrolls together with the rows, so large fonts or landscape never
    // consume all of the available height before the list can be reached.
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("historyList"), state = listState,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "historyHeader") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("选择的足迹", style = MaterialTheme.typography.headlineMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${state.totalCount} 条已保存记录", Modifier.weight(1f).testTag("historyTotalCount"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { confirmClear = true }, enabled = canClear && state.totalCount > 0,
                        modifier = Modifier.testTag("historyClear")) { Text("清空") }
                }
                Text("${state.filter?.displayName() ?: "全部工具"} · 当前筛选 ${state.filteredCount} 条",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("historyFilterCount"))
                Text("已加载 ${state.items.size} / ${state.filteredCount} 条",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("historyLoadedCount"))
            }
        }
        item(key = "historyFilters") {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = state.filter == null, onClick = { selectFilter(null) }, label = { Text("全部") },
                    modifier = Modifier.testTag("historyFilterAll"))
                ToolType.entries.forEach { tool ->
                    FilterChip(selected = state.filter == tool, onClick = { selectFilter(tool) },
                        label = { Text(tool.displayName()) }, modifier = Modifier.testTag("historyFilter${tool.name}"))
                }
            }
        }
        if (state.loading) item(key = "historyLoading") {
            Column(Modifier.testTag("historyLoading"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("正在读取历史…", style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (!state.loading && state.items.isEmpty() && state.error == null) item(key = "historyEmpty") {
            Text(when {
                state.totalCount == 0 -> "还没有记录。完成一次选择后，它会出现在这里。"
                state.filteredCount == 0 -> "这类工具还没有记录。"
                else -> "暂时没有可显示的记录，请重新读取。"
            }, Modifier.padding(vertical = 24.dp).testTag("historyEmpty"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(state.items, key = { "draw:${it.result.request.id}" }) { record ->
            Card(Modifier.fillMaxWidth().clickable { detail = record }.testTag("historyItem_${record.result.request.id}")) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(record.result.displayText, style = MaterialTheme.typography.titleLarge)
                    val toolLabel = if (record.result.request.round != null) "不重复抽签" else record.result.request.tool.displayName()
                    Text("$toolLabel · ${formatter.format(Instant.ofEpochMilli(record.committedAtMillis))}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(summary(record), style = MaterialTheme.typography.bodyMedium)
                    record.result.request.sourceTemplate?.let {
                        Text("来源：${it.name} · 版本 ${it.revision}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        state.error?.let { message -> item(key = "historyError") {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth().testTag("historyError")) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(message, color = MaterialTheme.colorScheme.onErrorContainer)
                    Text("已加载的记录会保留，可以重试读取。", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = retry, enabled = !state.loading && !state.loadingMore,
                        modifier = Modifier.testTag("historyRetry")) { Text("重试加载") }
                }
            }
        } }
        if (state.loadingMore) item(key = "historyLoadingMore") {
            Column(Modifier.testTag("historyLoadingMore"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("正在加载更多…", style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (!state.loading && state.nextCursor != null && state.error == null) item(key = "historyMore") {
            Button(onClick = loadMore, enabled = !state.loadingMore,
                modifier = Modifier.fillMaxWidth().testTag("historyLoadMore")) {
                Text(if (state.loadingMore) "正在加载…" else "加载更多")
            }
        }
        if (!state.loading && !state.loadingMore && state.nextCursor == null && state.error == null && state.items.isNotEmpty()) {
            item(key = "historyEnd") { Text("已经到底了", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("historyEnd")) }
        }
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false },
        title = { Text("清空全部历史记录？") },
        text = { Text("将删除所有工具的 ${state.totalCount} 条历史，包含当前筛选以外的记录。候选、模板、工具配置和抽签轮次会保留。") },
        confirmButton = { TextButton(onClick = { clear(); confirmClear = false; detail = null }, enabled = canClear,
            modifier = Modifier.testTag("historyConfirmClear")) { Text("清空") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } })
    detail?.let { record ->
        AlertDialog(onDismissRequest = { detail = null }, title = { Text(record.result.displayText) },
            text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()).testTag("historyDetails")) {
                record.result.request.round?.let {
                    Text("不重复抽签 · 本轮第 ${it.drawNumber} 次", style = MaterialTheme.typography.titleSmall)
                }
                Text(details(record))
                record.result.request.sourceTemplate?.let {
                    Text("\n来源模板：${it.name}\n当时版本：${it.revision}\n来源后续修改或删除不会改变这条记录。")
                }
            } },
            confirmButton = { TextButton(onClick = { detail = null }, modifier = Modifier.testTag("historyCloseDetails")) { Text("关闭") } })
    }
}

private fun summary(record: StoredDraw): String = when (record.result.request.tool) {
    ToolType.WHEEL -> "从 ${record.result.request.items.size} 个选项中选出"
    ToolType.MAGIC_BALL -> "从当时的 ${record.result.request.items.size} 条答案中抽取"
    ToolType.DICE -> "${record.result.request.diceCount} 颗六面骰 · 总和 ${record.result.values.sum()}"
    ToolType.COIN -> "正面与反面等概率"
    ToolType.LETTER -> "从 A—Z 中抽取"
}

private fun details(record: StoredDraw): String = when (record.result.request.tool) {
    ToolType.WHEEL -> "当时的选项\n\n" + record.result.request.items.joinToString("\n") { it.label }
    ToolType.MAGIC_BALL -> "当时的答案池\n\n" + record.result.request.items.joinToString("\n") { it.label }
    ToolType.DICE -> "当时的骰子数量：${record.result.request.diceCount}\n各骰点数：${record.result.values.joinToString("、")}\n总和：${record.result.values.sum()}"
    ToolType.COIN -> "硬币结果：${record.result.displayText}\n候选范围：正面、反面"
    ToolType.LETTER -> "字母结果：${record.result.displayText}\n候选范围：A—Z"
}
