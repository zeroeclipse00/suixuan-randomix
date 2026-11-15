package com.suixuan.app.ui.templates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.suixuan.app.domain.ChoiceItem

internal val TemplateItemListSaver = listSaver<List<ChoiceItem>, String>(
    save = { items -> items.flatMap { listOf(it.id, it.label) } },
    restore = { values -> values.chunked(2).filter { it.size == 2 }.map { ChoiceItem(it[0], it[1]) } },
)

/** Form state is owned by the screen so failures, refreshes and recreation retain local edits. */
@Composable
internal fun TemplateEditorDialog(
    creating: Boolean,
    name: String,
    items: List<ChoiceItem>,
    newItem: String,
    revision: Long,
    busy: Boolean,
    canSave: Boolean,
    error: String?,
    onName: (String) -> Unit,
    onItem: (String, String) -> Unit,
    onRemove: (String) -> Unit,
    onMove: (Int, Int) -> Unit,
    onNewItem: (String) -> Unit,
    onAdd: () -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
    onReload: (() -> Unit)?,
) {
    val scroll = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(error) { if (error != null) scroll.animateScrollToItem(0) }
    Dialog(onDismissRequest = { if (!busy) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth().fillMaxHeight(0.94f).imePadding(),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 4.dp,
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (creating) "从当前草稿保存模板" else "编辑情境模板",
                    style = MaterialTheme.typography.headlineSmall)
                Text(if (creating) "只保存已经加入转盘的选项。" else "当前编辑版本 v$revision，保存后才更新模板。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("templateEditorList"), state = scroll,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        OutlinedTextField(value = name, onValueChange = onName, enabled = !busy,
                            label = { Text("模板名称") }, singleLine = true,
                            supportingText = { Text("${name.trim().codePointCount(0, name.trim().length)} / 30 字符") },
                            modifier = Modifier.fillMaxWidth().testTag("templateNameInput"))
                        error?.let {
                            Text(it, color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 8.dp).testTag("templateFormError"))
                        }
                    }
                    if (onReload != null) item {
                        TextButton(onClick = onReload, enabled = !busy,
                            modifier = Modifier.testTag("templateReload")) { Text("重新载入当前版本") }
                    }
                    item {
                        Text(if (creating) "已保存草稿 · ${items.size} 个选项" else "模板选项 · ${items.size} / 20",
                            style = MaterialTheme.typography.titleMedium)
                        if (creating) Text("如需更改选项，先回转盘保存草稿；也可以创建后再编辑模板。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                        Card(Modifier.fillMaxWidth().testTag("templateItem_${item.id}")) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (creating) {
                                    Text("${index + 1}. ${item.label}")
                                } else {
                                    OutlinedTextField(value = item.label, onValueChange = { onItem(item.id, it) },
                                        enabled = !busy, label = { Text("选项 ${index + 1}") }, maxLines = 3,
                                        modifier = Modifier.fillMaxWidth().testTag("templateItemInput$index"))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        IconButton(onClick = { onMove(index, index - 1) }, enabled = !busy && index > 0,
                                            modifier = Modifier.testTag("templateMoveUp$index")) {
                                            Icon(Icons.Outlined.KeyboardArrowUp, "上移选项 ${index + 1}")
                                        }
                                        IconButton(onClick = { onMove(index, index + 1) }, enabled = !busy && index < items.lastIndex,
                                            modifier = Modifier.testTag("templateMoveDown$index")) {
                                            Icon(Icons.Outlined.KeyboardArrowDown, "下移选项 ${index + 1}")
                                        }
                                        IconButton(onClick = { onRemove(item.id) }, enabled = !busy,
                                            modifier = Modifier.testTag("templateRemoveItem$index")) {
                                            Icon(Icons.Outlined.Close, "删除选项 ${index + 1}")
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (!creating) item {
                        OutlinedTextField(
                            value = newItem, onValueChange = onNewItem, enabled = !busy,
                            label = { Text("添加模板选项") }, maxLines = 3,
                            trailingIcon = {
                                if (newItem.isNotEmpty()) IconButton(onClick = { onNewItem("") }, enabled = !busy) {
                                    Icon(Icons.Outlined.Close, "清空尚未添加的选项")
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { if (!busy) onAdd() }),
                            modifier = Modifier.fillMaxWidth().testTag("templateNewItemInput"),
                        )
                        TextButton(onClick = onAdd, enabled = !busy && newItem.isNotBlank() && items.size < 20,
                            modifier = Modifier.testTag("templateAddItem")) { Text("加入模板选项") }
                        if (newItem.isNotEmpty()) Text("先加入或清空这条选项，再保存整个模板。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (items.isEmpty()) Text("模板至少需要一个选项。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onClose, enabled = !busy, modifier = Modifier.testTag("templateCancel")) { Text("取消") }
                    Button(onClick = { keyboard?.hide(); onSave() }, enabled = !busy && canSave,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("templateSave")) {
                        Text(if (busy) "正在保存…" else if (creating) "保存新模板" else "保存修改")
                    }
                }
            }
        }
    }
}
