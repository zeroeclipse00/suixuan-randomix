package com.suixuan.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Toll
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.suixuan.app.ui.history.HistoryScreen
import com.suixuan.app.ui.rounds.RoundScreen
import com.suixuan.app.ui.tools.CoinScreen
import com.suixuan.app.ui.tools.DiceScreen
import com.suixuan.app.ui.tools.MagicBallScreen
import com.suixuan.app.ui.tools.LetterScreen
import com.suixuan.app.ui.tools.TemplatesScreen
import com.suixuan.app.ui.wheel.WheelScreen
import com.suixuan.app.ui.settings.SettingsScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuixuanApp(model: AppViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    var pageDirty by remember { mutableStateOf(false) }
    var pendingDestination by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExit by rememberSaveable { mutableStateOf(false) }
    var lastTool by rememberSaveable { mutableStateOf(Destination.WHEEL.name) }
    val activity = LocalActivity.current
    val largeText = LocalDensity.current.fontScale > 1.3f
    LaunchedEffect(state.destination) {
        if (state.destination.tool != null) lastTool = state.destination.name
    }
    fun navigate(destination: Destination) {
        if (destination == state.destination) return
        if (pageDirty) pendingDestination = destination.name else model.navigate(destination)
    }
    val backDestination = when (state.destination) {
        Destination.ROUND -> Destination.TEMPLATES
        Destination.LETTER -> Destination.WHEEL
        else -> Destination.valueOf(lastTool)
    }
    BackHandler(enabled = pageDirty || state.destination.tool == null || state.destination == Destination.LETTER) {
        if (pageDirty) {
            if (state.destination.tool == null || state.destination == Destination.LETTER) {
                pendingDestination = backDestination.name
            } else pendingExit = true
        } else model.navigate(backDestination)
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, model) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) model.finishAnimation()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    Scaffold(
        topBar = {
            TopAppBar(navigationIcon = {
                if (state.destination.tool == null) IconButton(onClick = { navigate(backDestination) },
                    modifier = Modifier.testTag("backToTool")) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = if (state.destination == Destination.ROUND) "返回模板" else "返回工具")
                }
            }, title = {
                Column {
                    Text("随选", style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!largeText) Text("${state.destination.label} · 离线", style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }, actions = {
                if (state.destination == Destination.WHEEL || state.destination == Destination.LETTER) {
                    val showLetter = state.destination == Destination.WHEEL
                    TextButton(onClick = { navigate(if (showLetter) Destination.LETTER else Destination.WHEEL) },
                        modifier = Modifier.testTag(if (showLetter) "modeLetter" else "modeWheel").semantics {
                            contentDescription = if (showLetter) "切换到字母抽取" else "切换到转盘"
                        }) {
                        Text(if (showLetter) "A—Z" else "转盘")
                    }
                }
                IconButton(onClick = { navigate(Destination.TEMPLATES) }, modifier = Modifier.testTag("templatesButton")) {
                    Icon(Icons.Outlined.Style, contentDescription = "情境模板")
                }
                IconButton(onClick = { navigate(Destination.HISTORY) }, modifier = Modifier.testTag("historyButton")) {
                    Icon(Icons.Outlined.History, contentDescription = "历史记录")
                }
                IconButton(onClick = { navigate(Destination.SETTINGS) }, modifier = Modifier.testTag("settingsButton")) {
                    Icon(Icons.Outlined.Settings, contentDescription = "设置")
                }
            })
        },
        bottomBar = {
            NavigationBar {
                listOf(Destination.WHEEL, Destination.COIN, Destination.DICE, Destination.MAGIC).forEach { destination ->
                    val icon = when (destination) {
                        Destination.WHEEL -> Icons.Outlined.PieChart
                        Destination.COIN -> Icons.Outlined.Toll
                        Destination.DICE -> Icons.Outlined.Casino
                        else -> Icons.Outlined.AutoAwesome
                    }
                    NavigationBarItem(selected = state.destination == destination ||
                        (destination == Destination.WHEEL && state.destination == Destination.LETTER),
                        onClick = { navigate(destination) }, modifier = Modifier.testTag("nav${destination.name}"),
                        icon = { Icon(icon, contentDescription = null) }, label = { Text(destination.label) })
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.resultRestoreError != null) {
                TextButton(onClick = model::retryResultRestoration, enabled = !state.busy && !state.pendingSave,
                    modifier = Modifier.testTag("retryResultRestoration")) { Text("重试恢复上次结果") }
            }
            if (state.settingsError != null && state.destination != Destination.SETTINGS) {
                TextButton(onClick = { navigate(Destination.SETTINGS) }, modifier = Modifier.testTag("settingsWarning")) {
                    Text("偏好设置尚未保存，可在设置中重试。")
                }
            }
            if (state.pendingSave && state.pendingTool != state.destination.tool) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${state.pendingTool?.displayName().orEmpty()}结果尚待确认保存。", Modifier.weight(1f))
                    TextButton(onClick = model::retrySave, enabled = !state.busy) { Text("重试保存") }
                }
            }
            when (state.destination) {
                Destination.WHEEL -> WheelScreen(state, model::addCandidate, model::editCandidate,
                    model::removeCandidate, model::loadExample, model::spin, model::retrySave, model::finishAnimation,
                    openTemplates = { navigate(Destination.TEMPLATES) }, dirtyChanged = { pageDirty = it })
                Destination.HISTORY -> HistoryScreen(state.historyState, state.editable, model::clearHistory,
                    model::selectHistoryFilter, model::loadMoreHistory, model::retryHistory)
                Destination.COIN -> CoinScreen(state, model::flipCoin, model::retrySave, model::finishAnimation)
                Destination.DICE -> DiceScreen(state, model::changeDiceCount, model::rollDice, model::retrySave, model::finishAnimation)
                Destination.MAGIC -> MagicBallScreen(state, model::changeAnswerMode, model::addAnswer,
                    model::editAnswer, model::removeAnswer, model::askMagicBall, model::retrySave, model::finishAnimation,
                    dirtyChanged = { pageDirty = it })
                Destination.LETTER -> LetterScreen(state, model::drawLetter, model::retrySave, model::finishAnimation)
                Destination.TEMPLATES -> TemplatesScreen(state, model::createTemplate, model::updateTemplate,
                    model::deleteTemplate, model::applyTemplate, model::importExampleTemplates,
                    model::updateSourceTemplate, model::refreshTemplates,
                    openRound = { navigate(Destination.ROUND) }, startRound = model::startRound)
                Destination.ROUND -> RoundScreen(state.round, model::drawRound, model::retryRound,
                    model::restartRound, back = { navigate(Destination.TEMPLATES) })
                Destination.SETTINGS -> SettingsScreen(state.settings, state.settingsError, model::setThemeMode,
                    model::setReduceMotion, model::setRestoreLastTool, model::retryReadSettings)
            }
        }
    }
    if (pendingDestination != null || pendingExit) AlertDialog(
        onDismissRequest = { pendingDestination = null; pendingExit = false },
        title = { Text("放弃尚未保存的输入？") },
        text = { Text(if (state.savingDraft || state.savingConfig || state.templateBusy) {
            if (pendingExit) "请等待当前保存完成后再退出。未提交的输入会放弃，已保存的数据保留。"
            else "已发起的保存会继续完成；离开将放弃尚未提交的输入。已保存的数据保留。"
        } else "输入框中的内容尚未保存。已保存的候选、答案和结果会保留。") },
        confirmButton = { TextButton(onClick = {
            val destination = pendingDestination
            val exit = pendingExit
            pendingDestination = null; pendingExit = false; pageDirty = false
            if (exit) activity?.finish() else if (destination != null) model.navigate(Destination.valueOf(destination))
        }, enabled = !pendingExit || (!state.savingDraft && !state.savingConfig && !state.templateBusy),
            modifier = Modifier.testTag("discardNavigation")) { Text("放弃并离开") } },
        dismissButton = { TextButton(onClick = { pendingDestination = null; pendingExit = false },
            modifier = Modifier.testTag("keepEditing")) { Text("继续编辑") } },
    )
}
