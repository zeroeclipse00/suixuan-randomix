package com.suixuan.app.ui.tools

import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.suixuan.app.data.DecisionTemplate
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.InputValidator
import com.suixuan.app.ui.AppState
import com.suixuan.app.ui.templates.TemplateEditorDialog
import com.suixuan.app.ui.templates.TemplateItemListSaver
import java.util.UUID

@Composable
fun TemplatesScreen(
    state: AppState,
    create: (String) -> Boolean,
    update: (String, Long, String, List<ChoiceItem>) -> Boolean,
    delete: (String, Long) -> Unit,
    apply: (String, Long) -> Unit,
    importExamples: () -> Unit,
    updateSource: () -> Unit,
    refresh: () -> Unit,
    openRound: () -> Unit = {},
    startRound: (DecisionTemplate, String?, Long?) -> Unit = { _, _, _ -> },
) {
    var formOpen by rememberSaveable { mutableStateOf(false) }
    var formId by rememberSaveable { mutableStateOf<String?>(null) }
    var formRevision by rememberSaveable { mutableStateOf(0L) }
    var formDraftRevision by rememberSaveable { mutableStateOf(0L) }
    var formName by rememberSaveable { mutableStateOf("") }
    var originalName by rememberSaveable { mutableStateOf("") }
    var formItems by rememberSaveable(stateSaver = TemplateItemListSaver) { mutableStateOf(emptyList<ChoiceItem>()) }
    var originalItems by rememberSaveable(stateSaver = TemplateItemListSaver) { mutableStateOf(emptyList<ChoiceItem>()) }
    var newItem by rememberSaveable { mutableStateOf("") }
    var localError by rememberSaveable { mutableStateOf<String?>(null) }
    var discardForm by rememberSaveable { mutableStateOf(false) }
    var reloadForm by rememberSaveable { mutableStateOf(false) }
    var detailsId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingRevision by rememberSaveable { mutableStateOf(0L) }
    var deletingName by rememberSaveable { mutableStateOf("") }
    var applyingId by rememberSaveable { mutableStateOf<String?>(null) }
    var applyingRevision by rememberSaveable { mutableStateOf(0L) }
    var applyingName by rememberSaveable { mutableStateOf("") }
    var sourceConfirm by rememberSaveable { mutableStateOf(false) }
    var sourceDraftRevision by rememberSaveable { mutableStateOf(0L) }
    var importConfirm by rememberSaveable { mutableStateOf(false) }
    var pendingOperation by rememberSaveable { mutableStateOf<String?>(null) }
    var awaitedVersion by rememberSaveable { mutableStateOf(0L) }
    var roundTemplateId by rememberSaveable { mutableStateOf<String?>(null) }
    var roundTemplateRevision by rememberSaveable { mutableStateOf(0L) }
    var roundTemplateName by rememberSaveable { mutableStateOf("") }
    var replacedRoundId by rememberSaveable { mutableStateOf<String?>(null) }
    var replacedRoundRevision by rememberSaveable { mutableStateOf(0L) }
    var roundSubmitted by remember(state.round.session?.id, state.round.session?.revision,
        state.round.loading, state.round.busy, state.round.pending, state.round.error) { mutableStateOf(false) }
    val canInteract = state.editable && !state.templatesLoading && !state.templateBusy
    val canStartRound = canInteract && state.round.editable && !roundSubmitted
    val source = state.draft.sourceTemplate
    val sourceTemplate = state.templates.firstOrNull { it.id == source?.id }
    val formDirty = formName != originalName || formItems != originalItems || newItem.isNotEmpty()

    // Callback acceptance is not a commit; only the coordinator's success version closes dialogs.
    LaunchedEffect(state.templateSuccessVersion) {
        if (pendingOperation != null && state.templateSuccessVersion > awaitedVersion) {
            when (pendingOperation) {
                "create", "edit" -> { formOpen = false; discardForm = false; reloadForm = false }
                "delete" -> { if (detailsId == deletingId) detailsId = null; deletingId = null }
                "apply" -> { applyingId = null; detailsId = null }
                "source" -> sourceConfirm = false
                "examples" -> importConfirm = false
            }
            pendingOperation = null
        }
    }

    fun openCreate() {
        formId = null
        formRevision = 0L
        formDraftRevision = state.draft.revision
        formName = ""
        originalName = ""
        formItems = state.draft.items.map { it.copy() }
        originalItems = formItems
        newItem = ""
        localError = null
        pendingOperation = null
        formOpen = true
    }
    fun openEdit(template: DecisionTemplate) {
        formId = template.id
        formRevision = template.revision
        formName = template.name
        originalName = template.name
        formItems = template.items.map { it.copy() }
        originalItems = formItems
        newItem = ""
        localError = null
        pendingOperation = null
        detailsId = null
        formOpen = true
    }
    fun closeForm() {
        if (formDirty) discardForm = true
        else { formOpen = false; pendingOperation = null }
    }
    fun confirmApply(template: DecisionTemplate) {
        applyingId = template.id
        applyingRevision = template.revision
        applyingName = template.name
        pendingOperation = null
    }
    fun confirmDelete(template: DecisionTemplate) {
        deletingId = template.id
        deletingRevision = template.revision
        deletingName = template.name
        pendingOperation = null
    }
    fun requestRound(template: DecisionTemplate) {
        if (!canStartRound || roundSubmitted) return
        detailsId = null
        val activeRound = state.round.session
        if (activeRound == null) {
            roundSubmitted = true
            startRound(template, null, null)
        } else {
            roundTemplateId = template.id
            roundTemplateRevision = template.revision
            roundTemplateName = template.name
            replacedRoundId = activeRound.id
            replacedRoundRevision = activeRound.revision
        }
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).testTag("templatesList"), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("把常用选择留好", style = MaterialTheme.typography.headlineMedium)
                Text("套用后编辑转盘，不会自动覆盖原模板。", Modifier.padding(top = 6.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = refresh, enabled = !state.templateBusy && !state.templatesLoading,
                        modifier = Modifier.testTag("templatesRefresh")) { Text("刷新模板") }
                    TextButton(onClick = { importConfirm = true }, enabled = canInteract,
                        modifier = Modifier.testTag("templateImportExamples")) { Text("导入示例") }
                }
            }
            if (state.templatesLoading || state.templateBusy) item {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(if (state.templateBusy) "正在保存模板操作…" else "正在读取模板…",
                    style = MaterialTheme.typography.bodySmall)
            }
            state.round.session?.let { round -> item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("不重复抽签 · ${round.source.name}", style = MaterialTheme.typography.titleMedium)
                        Text("已抽 ${round.pickedIds.size} / ${round.items.size} · 剩余 ${round.remaining.size} 项",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = openRound, enabled = !state.round.loading && !state.round.busy,
                            modifier = Modifier.fillMaxWidth().testTag("roundResume")) { Text("继续不重复抽签") }
                    }
                }
            } }
            if (state.round.error != null && state.round.session == null) item {
                Text("抽签轮次暂时不可用，请先重新读取。", color = MaterialTheme.colorScheme.error)
                TextButton(onClick = openRound, enabled = !state.round.loading && !state.round.busy,
                    modifier = Modifier.testTag("roundOpenRecovery")) { Text("查看并重试抽签轮次") }
            }
            state.templateError?.let { message -> item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth().testTag("templateError")) {
                    Column(Modifier.padding(16.dp)) {
                        Text(message, color = MaterialTheme.colorScheme.onErrorContainer)
                        TextButton(onClick = refresh, enabled = !state.templateBusy) { Text("重新读取模板") }
                    }
                }
            } }
            state.templateNotice?.let { notice -> item {
                Text(notice, color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("templateNotice"))
            } }
            if (source != null) item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("当前草稿来源：${source.name} · v${source.revision}", style = MaterialTheme.typography.titleMedium)
                        Text(when {
                            sourceTemplate == null -> "暂未找到来源模板。当前选项仍保留，可以刷新确认或另存为新模板。"
                            sourceTemplate.revision != source.revision -> "来源已有其他版本；为避免覆盖，请另存，或套用最新模板。"
                            else -> "更新来源会使用当前已保存草稿。另存则创建独立模板。"
                        }, style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { sourceDraftRevision = state.draft.revision; sourceConfirm = true },
                                enabled = canInteract && state.draft.items.isNotEmpty() && sourceTemplate?.revision == source.revision,
                                modifier = Modifier.testTag("templateUpdateSource")) { Text("更新来源") }
                            TextButton(onClick = { openCreate() }, enabled = canInteract && state.draft.items.isNotEmpty(),
                                modifier = Modifier.testTag("templateSaveAs")) { Text("另存为新模板") }
                        }
                    }
                }
            }
            item { Text("我的模板 · ${state.templates.size}", style = MaterialTheme.typography.titleLarge) }
            if (!state.templatesLoading && state.templates.isEmpty()) item {
                Text("还没有模板。先在转盘保存选项，或明确导入一组示例。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(state.templates, key = { it.id }) { template ->
                Card(Modifier.fillMaxWidth().testTag("templateCard_${template.id}")) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Column(Modifier.fillMaxWidth().clickable(onClickLabel = "查看模板“${template.name}”详情",
                            role = Role.Button) { detailsId = template.id }
                            .testTag("templateDetails_${template.id}")) {
                            Text(template.name, style = MaterialTheme.typography.titleLarge)
                            Text("${template.items.size} 个选项 · v${template.revision}", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(template.items.take(3).joinToString(" / ") { it.label } +
                                if (template.items.size > 3) " …" else "", Modifier.padding(top = 6.dp))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = { confirmApply(template) }, enabled = canInteract,
                                modifier = Modifier.testTag("templateApply_${template.id}")) { Text("套用") }
                            TextButton(onClick = { openEdit(template) }, enabled = canInteract,
                                modifier = Modifier.testTag("templateEdit_${template.id}")) { Text("编辑") }
                            TextButton(onClick = { confirmDelete(template) }, enabled = canInteract,
                                modifier = Modifier.testTag("templateDelete_${template.id}")) { Text("删除") }
                        }
                    }
                }
            }
        }
        Button(onClick = { openCreate() }, enabled = canInteract && state.draft.items.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).heightIn(min = 52.dp)
                .testTag("templateCreate")) { Text("从当前草稿保存新模板") }
    }

    if (formOpen) {
        val creating = formId == null
        val changedDraft = creating && state.draft.revision != formDraftRevision
        val formError = localError ?: if (changedDraft) "已保存草稿发生变化，请取消并重新打开，确认要保存的选项。" else state.templateError
        TemplateEditorDialog(
            creating, formName, formItems, newItem, formRevision, state.templateBusy,
            canSave = formName.isNotBlank() && formItems.isNotEmpty() && newItem.isEmpty() && !changedDraft &&
                state.editable && !state.templatesLoading,
            error = formError,
            onName = { formName = it; localError = null },
            onItem = { id, label -> formItems = formItems.map { if (it.id == id) it.copy(label = label) else it }; localError = null },
            onRemove = { id -> formItems = formItems.filterNot { it.id == id }; localError = null },
            onMove = { from, to ->
                if (from in formItems.indices && to in formItems.indices) {
                    formItems = formItems.toMutableList().apply { add(to, removeAt(from)) }
                }
            },
            onNewItem = { newItem = it; localError = null },
            onAdd = {
                try {
                    formItems = InputValidator.wheelItems(formItems + ChoiceItem(UUID.randomUUID().toString(), newItem), allowEmpty = true)
                    newItem = ""
                    localError = null
                } catch (error: IllegalArgumentException) { localError = error.message }
            },
            onSave = {
                val accepted = if (creating) create(formName) else update(formId!!, formRevision, formName, formItems)
                if (accepted) { awaitedVersion = state.templateSuccessVersion; pendingOperation = if (creating) "create" else "edit" }
            },
            onClose = { closeForm() },
            onReload = if (creating) null else ({ refresh(); reloadForm = true }),
        )
    }
    if (discardForm) AlertDialog(onDismissRequest = { discardForm = false }, title = { Text("放弃本次模板修改？") },
        text = { Text("尚未保存的名称、选项和顺序会被放弃，原模板不会改变。") },
        confirmButton = { TextButton(onClick = { discardForm = false; formOpen = false; pendingOperation = null },
            modifier = Modifier.testTag("templateDiscardChanges")) { Text("放弃修改") } },
        dismissButton = { TextButton(onClick = { discardForm = false }) { Text("继续编辑") } })

    if (reloadForm) {
        val latest = state.templates.firstOrNull { it.id == formId }
        AlertDialog(onDismissRequest = { reloadForm = false }, title = { Text("重新载入当前版本？") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("这会放弃本地未保存的名称、选项和顺序，再载入当前模板。")
                Text(if (state.templatesLoading) "正在读取最新模板…" else if (latest == null) "模板已不存在，请保留文本或取消。"
                    else "当前可载入 v${latest.revision}。")
                state.templateError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            } },
            confirmButton = { TextButton(onClick = {
                latest?.let { template ->
                    formRevision = template.revision; formName = template.name; originalName = template.name
                    formItems = template.items.map { it.copy() }; originalItems = formItems
                    newItem = ""; localError = null; pendingOperation = null; reloadForm = false
                }
            }, enabled = !state.templatesLoading && !state.templateBusy && state.templateError == null && latest != null,
                modifier = Modifier.testTag("templateConfirmReload")) { Text("放弃并重新载入") } },
            dismissButton = { TextButton(onClick = { reloadForm = false }) { Text("保留本地修改") } })
    }
    detailsId?.let { id ->
        val template = state.templates.firstOrNull { it.id == id }
        AlertDialog(onDismissRequest = { if (!state.templateBusy) detailsId = null }, title = { Text(template?.name ?: "模板详情") },
            text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (template == null) Text("模板已不可用，请刷新列表。") else {
                    Text("v${template.revision} · ${template.items.size} 个选项")
                    Button(onClick = { requestRound(template) }, enabled = canStartRound && template.items.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().testTag("templateStartRound_${template.id}")
                            .semantics { contentDescription = "使用模板“${template.name}”开始不重复抽签" }) {
                        Text("开始不重复抽签")
                    }
                    Text("按本版选项开轮，每项在同一轮只会抽中一次。", style = MaterialTheme.typography.bodySmall)
                    template.items.forEachIndexed { index, item -> Text("${index + 1}. ${item.label}") }
                }
            } },
            confirmButton = { TextButton(onClick = { template?.let { confirmApply(it) } }, enabled = canInteract && template != null) { Text("套用这个模板") } },
            dismissButton = { TextButton(onClick = { detailsId = null }, enabled = !state.templateBusy) { Text("关闭") } })
    }
    roundTemplateId?.let { id ->
        val template = state.templates.firstOrNull { it.id == id && it.revision == roundTemplateRevision }
        val roundUnchanged = state.round.session?.id == replacedRoundId &&
            state.round.session?.revision == replacedRoundRevision
        AlertDialog(onDismissRequest = { if (!roundSubmitted) roundTemplateId = null },
            modifier = Modifier.testTag("roundReplaceConfirm"),
            title = { Text("替换当前抽签轮次？") },
            text = { Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("将用“$roundTemplateName” v$roundTemplateRevision 的选项开始新一轮。当前轮次的进度会被替换，已保存的历史记录会保留。")
                state.round.session?.let { Text("当前：${it.source.name} · 已抽 ${it.pickedIds.size} / ${it.items.size}") }
                if (template == null) Text("模板已变化或不可用，请取消后重新选择。", color = MaterialTheme.colorScheme.error)
                if (!roundUnchanged) Text("当前轮次发生变化，请取消后重新确认。", color = MaterialTheme.colorScheme.error)
            } },
            confirmButton = { TextButton(onClick = {
                if (canStartRound && !roundSubmitted && template != null && roundUnchanged) {
                    roundSubmitted = true
                    roundTemplateId = null
                    startRound(template, replacedRoundId, replacedRoundRevision)
                }
            }, enabled = canStartRound && template != null && roundUnchanged,
                modifier = Modifier.testTag("roundConfirmReplace")) { Text("替换并开始") } },
            dismissButton = { TextButton(onClick = { roundTemplateId = null }, enabled = !roundSubmitted,
                modifier = Modifier.testTag("roundCancelReplace")) { Text("保留当前轮次") } })
    }
    applyingId?.let { id ->
        TemplateOperationDialog("套用“$applyingName”？", "将替换当前已保存转盘草稿，原模板和历史记录不会改变。", state,
            "templateConfirmApply", "确认套用", onCancel = { applyingId = null; pendingOperation = null }) {
            awaitedVersion = state.templateSuccessVersion; pendingOperation = "apply"; apply(id, applyingRevision)
        }
    }
    deletingId?.let { id ->
        TemplateOperationDialog("删除“$deletingName”？", "只删除模板。当前草稿和过去的抽取快照会保留。", state,
            "templateConfirmDelete", "删除模板", onCancel = { deletingId = null; pendingOperation = null }) {
            awaitedVersion = state.templateSuccessVersion; pendingOperation = "delete"; delete(id, deletingRevision)
        }
    }
    if (sourceConfirm) TemplateOperationDialog("更新来源模板？", "用当前已保存草稿更新来源。原有历史快照不会改变。", state,
        "templateConfirmUpdateSource", "更新来源", onCancel = { sourceConfirm = false; pendingOperation = null },
        extraError = if (state.draft.revision != sourceDraftRevision) "草稿已经变化，请取消后重新确认。" else null) {
        awaitedVersion = state.templateSuccessVersion; pendingOperation = "source"; updateSource()
    }
    if (importConfirm) TemplateOperationDialog("导入示例模板？", "明确导入常用情境。现有模板不会自动覆盖，发生重名会给出提示。", state,
        "templateConfirmImport", "导入示例", onCancel = { importConfirm = false; pendingOperation = null }) {
        awaitedVersion = state.templateSuccessVersion; pendingOperation = "examples"; importExamples()
    }
}

@Composable
private fun TemplateOperationDialog(
    title: String,
    message: String,
    state: AppState,
    confirmTag: String,
    confirmLabel: String,
    onCancel: () -> Unit,
    extraError: String? = null,
    onConfirm: () -> Unit,
) {
    AlertDialog(onDismissRequest = { if (!state.templateBusy) onCancel() }, title = { Text(title) },
        text = { Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(message)
            (extraError ?: state.templateError)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.templateBusy) Text("正在保存，请稍等…", style = MaterialTheme.typography.bodySmall)
        } },
        confirmButton = { TextButton(onClick = onConfirm, enabled = state.editable && !state.templatesLoading && extraError == null,
            modifier = Modifier.testTag(confirmTag)) { Text(if (state.templateBusy) "正在保存…" else confirmLabel) } },
        dismissButton = { TextButton(onClick = onCancel, enabled = !state.templateBusy) { Text("取消") } })
}
