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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.unit.dp
import com.suixuan.app.data.StoredDraw
import com.suixuan.app.domain.ToolType
import com.suixuan.app.ui.displayName
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun HistoryScreen(history: List<StoredDraw>, canClear: Boolean, clear: () -> Unit) {
    var confirmClear by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<StoredDraw?>(null) }
    var filter by rememberSaveable { mutableStateOf("ALL") }
    val displayed = history.filter { filter == "ALL" || it.result.request.tool.name == filter }
    val formatter = remember { DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault()) }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("选择的足迹", style = MaterialTheme.typography.headlineMedium)
                Text("${history.size} 条已保存记录", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { confirmClear = true }, enabled = canClear && history.isNotEmpty()) { Text("清空") }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = filter == "ALL", onClick = { filter = "ALL" }, label = { Text("全部") },
                modifier = Modifier.testTag("historyFilterAll"))
            ToolType.entries.forEach { tool ->
                FilterChip(selected = filter == tool.name, onClick = { filter = tool.name },
                    label = { Text(tool.displayName()) }, modifier = Modifier.testTag("historyFilter${tool.name}"))
            }
        }
        if (displayed.isEmpty()) {
            Text(if (history.isEmpty()) "还没有记录。完成一次选择后，它会出现在这里。" else "这类工具还没有记录。",
                Modifier.padding(vertical = 32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(displayed, key = { it.result.request.id }) { record ->
                Card(Modifier.fillMaxWidth().clickable { detail = record }) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(record.result.displayText, style = MaterialTheme.typography.titleLarge)
                        Text("${record.result.request.tool.displayName()} · ${formatter.format(Instant.ofEpochMilli(record.committedAtMillis))}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(summary(record), style = MaterialTheme.typography.bodyMedium)
                        record.result.request.sourceTemplate?.let {
                            Text("来源：${it.name} · 版本 ${it.revision}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false },
        title = { Text("清空全部历史记录？") }, text = { Text("所有工具的历史将被删除，候选项和工具配置会保留。") },
        confirmButton = { TextButton(onClick = { clear(); confirmClear = false }, enabled = canClear) { Text("清空") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } })
    detail?.let { record ->
        AlertDialog(onDismissRequest = { detail = null }, title = { Text(record.result.displayText) },
            text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text(details(record))
                record.result.request.sourceTemplate?.let {
                    Text("\n来源模板：${it.name}\n当时版本：${it.revision}\n来源后续修改或删除不会改变这条记录。")
                }
            } },
            confirmButton = { TextButton(onClick = { detail = null }) { Text("关闭") } })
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
