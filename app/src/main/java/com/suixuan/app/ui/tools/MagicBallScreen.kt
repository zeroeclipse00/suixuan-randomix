package com.suixuan.app.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.suixuan.app.domain.DefaultAnswers
import com.suixuan.app.domain.InputValidator
import com.suixuan.app.ui.AppState
import kotlin.math.sin

@Composable
fun MagicBallScreen(
    state: AppState,
    changeMode: (Boolean) -> Unit,
    addAnswer: (String) -> Boolean,
    editAnswer: (String, String) -> Boolean,
    removeAnswer: (String) -> Unit,
    draw: () -> Unit,
    retry: () -> Unit,
    finish: (String?) -> Unit,
    dirtyChanged: (Boolean) -> Unit = {},
) {
    val progress = toolRevealProgress(state, finish)
    val answers = state.toolConfig.customAnswers
    var input by rememberSaveable { mutableStateOf("") }
    var pendingAddText by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingAddRevision by rememberSaveable { mutableStateOf(-1L) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var editText by rememberSaveable { mutableStateOf("") }
    var originalEditText by rememberSaveable { mutableStateOf("") }
    var pendingEditRevision by rememberSaveable { mutableStateOf(-1L) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteRevision by rememberSaveable { mutableStateOf(-1L) }
    var discardEdit by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(input, editingId, editText, originalEditText) {
        dirtyChanged(input.isNotEmpty() || (editingId != null && originalEditText != editText))
    }
    DisposableEffect(Unit) { onDispose { dirtyChanged(false) } }
    fun closeEditor() {
        if (state.savingConfig) return
        if (originalEditText != editText) discardEdit = true
        else { editingId = null; pendingEditRevision = -1L }
    }

    // Boolean callbacks acknowledge validation/dispatch, not an asynchronous database commit.
    LaunchedEffect(state.toolConfig.revision, state.savingConfig) {
        if (!state.savingConfig) {
            val revision = state.toolConfig.revision
            pendingAddText?.let { submitted ->
                if (revision > pendingAddRevision && answers.any { it.label == submitted.trim() }) {
                    if (input == submitted) input = ""
                    pendingAddText = null
                    pendingAddRevision = -1L
                }
            }
            if (editingId != null && pendingEditRevision >= 0 && revision > pendingEditRevision &&
                answers.any { it.id == editingId && it.label == editText.trim() }) {
                editingId = null
                pendingEditRevision = -1L
            }
            if (deletingId != null && pendingDeleteRevision >= 0 && revision > pendingDeleteRevision &&
                answers.none { it.id == deletingId }) {
                deletingId = null
                pendingDeleteRevision = -1L
            }
        }
    }

    fun submitAnswer() {
        if (state.editable && input.isNotBlank() && addAnswer(input)) {
            pendingAddText = input
            pendingAddRevision = state.toolConfig.revision
        }
    }

    val customMode = state.toolConfig.useCustomAnswers
    ToolScaffold(
        state, "给灵感一点空间", "先想一个问题，再从答案池里遇见一个回应。",
        "问一次灵感球", "magicDraw", draw, retry,
        enabled = (!customMode || answers.isNotEmpty()) && input.isEmpty(), showError = false,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("使用自定义答案", style = MaterialTheme.typography.titleMedium)
                Text(if (customMode) "当前使用我的答案池" else "当前使用 ${DefaultAnswers.items.size} 条内置默认答案",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = customMode, onCheckedChange = changeMode, enabled = state.editable,
                modifier = Modifier.testTag("customAnswerMode").semantics { contentDescription = "使用自定义答案" })
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(148.dp).graphicsLayer {
                    if (state.animating && !state.reduceMotion) {
                        val pulse = 0.94f + sin(progress * Math.PI * 3).toFloat() * 0.06f
                        scaleX = pulse
                        scaleY = pulse
                    }
                }.background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null,
                    modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
        ToolResultPanel(state, "一个随机回应，等你来发现")
        Text(
            when {
                customMode && answers.isEmpty() -> "自定义答案池还是空的。先添加一条答案；不会回退到默认答案。"
                customMode && answers.size == 1 -> "当前只有一条自定义答案，点击将直接返回它。"
                customMode -> "每条自定义答案被选中的机会相同。修改答案不改变旧历史。"
                else -> "这是来自本地答案池的随机回答。也可以在下面准备自己的答案。"
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("我的答案", style = MaterialTheme.typography.titleLarge)
                Text("${answers.size} / ${InputValidator.MAX_MAGIC_ANSWERS}", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input, onValueChange = { input = it }, enabled = state.editable,
                    label = { Text("添加一句答案") }, minLines = 1, maxLines = 3,
                    supportingText = { Text("${input.trim().codePointCount(0, input.trim().length)} / 80 字符") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitAnswer() }),
                    modifier = Modifier.weight(1f).testTag("answerInput"),
                )
                IconButton(onClick = { submitAnswer() },
                    enabled = state.editable && input.isNotBlank() && answers.size < InputValidator.MAX_MAGIC_ANSWERS,
                    modifier = Modifier.testTag("addAnswer")) {
                    Icon(Icons.Outlined.Add, contentDescription = "添加答案")
                }
            }
            if (answers.size == InputValidator.MAX_MAGIC_ANSWERS) {
                Text("已达 30 条上限，可以编辑或删除已有答案。", style = MaterialTheme.typography.bodySmall)
            }
            if (input.isNotEmpty()) TextButton(onClick = { input = "" }, enabled = state.editable,
                modifier = Modifier.testTag("clearAnswerInput")) { Text("清空未添加的输入") }
            if (editingId == null && deletingId == null) ToolErrorPanel(state, retry)
        }
        if (answers.isEmpty()) {
            Text("还没有自定义答案。试着写一句自己的行动建议。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        answers.forEach { item ->
            Card(Modifier.fillMaxWidth().testTag("answer_${item.id}")) {
                Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.label, Modifier.weight(1f).padding(vertical = 12.dp))
                    IconButton(onClick = { editingId = item.id; editText = item.label; originalEditText = item.label; pendingEditRevision = -1L },
                        enabled = state.editable, modifier = Modifier.testTag("editAnswer_${item.id}")) {
                        Icon(Icons.Outlined.Edit, contentDescription = "编辑 ${item.label}")
                    }
                    IconButton(onClick = { deletingId = item.id; pendingDeleteRevision = -1L },
                        enabled = state.editable, modifier = Modifier.testTag("deleteAnswer_${item.id}")) {
                        Icon(Icons.Outlined.Close, contentDescription = "删除 ${item.label}")
                    }
                }
            }
        }
    }

    editingId?.let { id ->
        AlertDialog(
            onDismissRequest = ::closeEditor,
            title = { Text("编辑答案") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = editText, onValueChange = { editText = it }, enabled = state.editable,
                        minLines = 1, maxLines = 4, label = { Text("答案内容") },
                        modifier = Modifier.testTag("editAnswerInput"))
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (state.savingConfig) Text("正在保存…", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (editAnswer(id, editText)) pendingEditRevision = state.toolConfig.revision
                }, enabled = state.editable, modifier = Modifier.testTag("saveAnswer")) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = ::closeEditor,
                    enabled = !state.savingConfig) { Text("取消") }
            },
        )
    }
    deletingId?.let { id ->
        val answer = answers.firstOrNull { it.id == id }
        AlertDialog(
            onDismissRequest = { if (!state.savingConfig) { deletingId = null; pendingDeleteRevision = -1L } },
            title = { Text("删除这条答案？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(answer?.label ?: "此答案已不存在。")
                    Text("过去的抽取记录会保留原答案。", style = MaterialTheme.typography.bodySmall)
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDeleteRevision = state.toolConfig.revision
                    removeAnswer(id)
                }, enabled = state.editable && answer != null, modifier = Modifier.testTag("confirmDeleteAnswer")) {
                    Text(if (state.savingConfig) "正在删除…" else "删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingId = null; pendingDeleteRevision = -1L },
                    enabled = !state.savingConfig) { Text("取消") }
            },
        )
    }
    if (discardEdit && editingId != null) AlertDialog(
        onDismissRequest = { discardEdit = false }, title = { Text("放弃答案修改？") },
        text = { Text("这次编辑尚未保存，原答案会保留。") },
        confirmButton = { TextButton(onClick = { discardEdit = false; editingId = null; pendingEditRevision = -1L },
            modifier = Modifier.testTag("discardAnswerEdit")) { Text("放弃修改") } },
        dismissButton = { TextButton(onClick = { discardEdit = false }) { Text("继续编辑") } },
    )
}
