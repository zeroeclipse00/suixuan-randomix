package com.suixuan.app.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.suixuan.app.AppContainer
import com.suixuan.app.data.DecisionRepository
import com.suixuan.app.data.DraftState
import com.suixuan.app.data.DrawRoundRepository
import com.suixuan.app.data.StoredDraw
import com.suixuan.app.data.HistoryOverview
import com.suixuan.app.data.ToolConfiguration
import com.suixuan.app.data.DecisionTemplate
import com.suixuan.app.data.TemplateConflictException
import com.suixuan.app.data.TemplateNotFoundException
import com.suixuan.app.data.MissingTemplateSourceException
import com.suixuan.app.data.DraftConflictException
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.DefaultAnswers
import com.suixuan.app.domain.DrawEngine
import com.suixuan.app.domain.DrawRequest
import com.suixuan.app.domain.DrawResult
import com.suixuan.app.domain.InputValidator
import com.suixuan.app.domain.ToolType
import com.suixuan.app.settings.AppSettings
import com.suixuan.app.settings.ThemeMode
import com.suixuan.app.ui.history.HistoryUiState
import com.suixuan.app.ui.rounds.RoundController
import com.suixuan.app.ui.rounds.RoundUiState
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Destination(val label: String, val tool: ToolType? = null) {
    WHEEL("转盘", ToolType.WHEEL), COIN("硬币", ToolType.COIN), DICE("骰子", ToolType.DICE),
    MAGIC("灵感球", ToolType.MAGIC_BALL), LETTER("字母", ToolType.LETTER), HISTORY("历史"), TEMPLATES("模板"),
    SETTINGS("设置"), ROUND("不重复抽签")
}

data class AppState(
    val loading: Boolean = true,
    val destination: Destination = Destination.WHEEL,
    val draft: DraftState = DraftState(),
    val toolConfig: ToolConfiguration = ToolConfiguration(),
    val historyState: HistoryUiState = HistoryUiState(),
    val resultRestoreError: String? = null,
    val result: DrawResult? = null,
    val busy: Boolean = false,
    val animating: Boolean = false,
    val savingDraft: Boolean = false,
    val savingConfig: Boolean = false,
    val pendingSave: Boolean = false,
    val pendingTool: ToolType? = null,
    val settings: AppSettings = AppSettings(),
    val settingsError: String? = null,
    val templates: List<DecisionTemplate> = emptyList(),
    val templatesLoading: Boolean = true,
    val templateBusy: Boolean = false,
    val templateError: String? = null,
    val templateNotice: String? = null,
    val templateSuccessVersion: Long = 0,
    val round: RoundUiState = RoundUiState(),
    val error: String? = null,
) {
    val history get() = historyState.items
    val reduceMotion get() = settings.reduceMotion
    val editable get() = !loading && !busy && !savingDraft && !savingConfig && !pendingSave && !templateBusy
}

/** One commit/retry gate shared by every tool. UI never generates a second result. */
class AppViewModel(
    private val repository: DecisionRepository,
    private val engine: DrawEngine,
    private val savedState: SavedStateHandle = SavedStateHandle(),
    initialReduceMotion: Boolean = false,
    private val saveMotionPreference: (Boolean) -> Unit = {},
    initialDestination: Destination = Destination.WHEEL,
    private val saveDestinationPreference: (Destination) -> Unit = {},
    initialSettings: AppSettings? = null,
    initialSettingsError: String? = null,
    private val settingsWriter: (AppSettings) -> Boolean = { true },
    private val settingsReader: (() -> AppSettings)? = null,
    roundRepository: DrawRoundRepository? = null,
) : ViewModel() {
    private val initialRoute = Destination.entries.find { it.name == savedState.get<String>("destination") }
        ?: initialDestination
    private val mutable = MutableStateFlow(AppState(destination = initialRoute,
        settings = initialSettings ?: AppSettings(reduceMotion = initialReduceMotion), settingsError = initialSettingsError))
    val state = mutable.asStateFlow()
    private var pending: DrawResult? = null
    private var draftReady = false
    private var configReady = false
    private var interactionRevision = 0L
    private var templateSubscription: Job? = null
    private var pendingSettings: AppSettings? = null
    private var settingsReadUnavailable = initialSettingsError != null
    // A null entry intentionally hides an old result after its input was edited.
    private val lastResults = mutableMapOf<ToolType, DrawResult?>()
    private var historyRestorationStarted = false
    private var historyRestoreFailed = false
    private var historyRestoreJob: Job? = null
    private var historyClearEpoch = 0L
    private val historyPager = HistoryPagingController(repository, viewModelScope,
        initialFilter = ToolType.entries.firstOrNull { it.name == savedState.get<String>("historyFilter") },
        changed = { history -> mutable.update { it.copy(historyState = history) } },
        overviewChanged = ::onHistoryOverview)
    private val rounds = roundRepository?.let { store ->
        RoundController(store, engine, viewModelScope) { round -> mutable.update { it.copy(round = round) } }
    }

    init {
        refreshTemplates()
        historyPager.start()
        rounds?.load()
        viewModelScope.launch {
            try {
                repository.observeDraft().collect { draft ->
                    draftReady = true
                    mutable.update { it.copy(draft = if (draft.revision >= it.draft.revision) draft else it.draft,
                        loading = !(draftReady && configReady)) }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.update { it.copy(error = "读取选项失败，请重新打开应用。") }
            }
        }
        viewModelScope.launch {
            try {
                repository.observeToolConfiguration().collect { config ->
                    configReady = true
                    mutable.update { it.copy(toolConfig = if (config.revision >= it.toolConfig.revision) config else it.toolConfig,
                        loading = !(draftReady && configReady)) }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.update { it.copy(error = "读取工具配置失败，请重新打开应用。") }
            }
        }
    }

    private fun onHistoryOverview(@Suppress("UNUSED_PARAMETER") overview: HistoryOverview) {
        if (!historyRestorationStarted) {
            historyRestorationStarted = true
            restoreHistoryResults()
        }
    }

    private fun restoreHistoryResults() {
        historyRestoreJob?.cancel()
        val epoch = historyClearEpoch
        val activeId = savedState.get<String>("activeDrawId")
        historyRestoreJob = viewModelScope.launch {
            try {
                val latest = repository.latestResults()
                val active = if (activeId != null) repository.find(activeId) else null
                if (epoch == historyClearEpoch) {
                    val protectedTools = lastResults.keys.toSet()
                    latest.forEach {
                        if (!lastResults.containsKey(it.result.request.tool)) lastResults[it.result.request.tool] = it.result
                    }
                    if (savedState.get<String>("activeDrawId") == activeId && !mutable.value.busy && pending == null) {
                        active?.takeIf { it.result.request.tool !in protectedTools }?.let {
                            lastResults[it.result.request.tool] = it.result
                        }
                    }
                    historyRestoreFailed = false
                    mutable.update { it.copy(result = if (!it.busy && pending == null) visibleResult(it.destination) else it.result,
                        resultRestoreError = null, error = if (it.error == it.resultRestoreError) null else it.error) }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (epoch == historyClearEpoch && pending == null) {
                    historyRestoreFailed = true
                    val message = "部分工具的上次结果暂时无法恢复，请重试。"
                    mutable.update { it.copy(error = message, resultRestoreError = message) }
                }
            }
        }
    }

    fun selectHistoryFilter(tool: ToolType?) {
        savedState["historyFilter"] = tool?.name
        historyPager.selectFilter(tool)
    }
    fun loadMoreHistory() = historyPager.loadMore()
    fun retryHistory() {
        historyPager.retry()
        retryResultRestoration()
    }
    fun retryResultRestoration() {
        if (historyRestoreFailed && !mutable.value.busy && pending == null) restoreHistoryResults()
    }

    fun startRound(template: DecisionTemplate, expectedId: String?, expectedRevision: Long?) {
        if (rounds?.start(template, expectedId, expectedRevision) == true) navigate(Destination.ROUND)
    }

    fun drawRound() { rounds?.draw() }
    fun retryRound() { rounds?.retry() }
    fun restartRound(id: String, expectedRevision: Long) { rounds?.restart(id, expectedRevision) }

    private fun visibleResult(destination: Destination): DrawResult? {
        val tool = destination.tool ?: return null
        return lastResults[tool]
    }

    fun navigate(destination: Destination) {
        finishAnimation()
        interactionRevision++
        savedState["destination"] = destination.name
        if (destination.tool != null) {
            if (pendingSettings != null) pendingSettings = pendingSettings?.copy(lastTool = destination.name)
            else updateSettings { it.copy(lastTool = destination.name) }
            saveDestinationPreference(destination)
        }
        mutable.update { it.copy(destination = destination, result = visibleResult(destination),
            error = if (it.pendingSave) it.error else null) }
    }

    fun setReduceMotion(value: Boolean) {
        if (updateSettings { it.copy(reduceMotion = value) }) {
            saveMotionPreference(value)
            if (value) finishAnimation()
        }
    }

    fun setThemeMode(value: ThemeMode) { updateSettings { it.copy(themeMode = value) } }
    fun setRestoreLastTool(value: Boolean) { updateSettings { it.copy(restoreLastTool = value) } }

    private fun updateSettings(change: (AppSettings) -> AppSettings): Boolean {
        if (settingsReadUnavailable) {
            mutable.update { it.copy(settingsError = "尚未读取原设置，请先重试读取；当前使用默认值。") }
            return false
        }
        val next = change(pendingSettings ?: mutable.value.settings)
        return try {
            check(settingsWriter(next)) { "设置未保存" }
            pendingSettings = null
            mutable.update { it.copy(settings = next, settingsError = null) }
            true
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            pendingSettings = next
            mutable.update { it.copy(settingsError = "设置未保存，请重试；仍使用原来的设置。") }
            false
        }
    }

    fun retryReadSettings() {
        pendingSettings?.let {
            if (updateSettings { settings -> settings } && mutable.value.reduceMotion) finishAnimation()
            return
        }
        val read = settingsReader ?: return
        try {
            val settings = read()
            settingsReadUnavailable = false
            mutable.update { it.copy(settings = settings, settingsError = null) }
            if (settings.reduceMotion) finishAnimation()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            mutable.update { it.copy(settingsError = "设置读取失败，当前使用默认值。可重试读取。") }
        }
    }

    fun refreshTemplates() {
        templateSubscription?.cancel()
        mutable.update { it.copy(templatesLoading = true, templateError = null) }
        templateSubscription = viewModelScope.launch {
            try {
                repository.observeTemplates().collect { templates ->
                    mutable.update { it.copy(templates = templates, templatesLoading = false) }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.update { it.copy(templatesLoading = false, templateError = "模板读取失败，请重试载入。") }
            }
        }
    }

    fun createTemplate(name: String): Boolean {
        val draft = mutable.value.draft
        return templateOperation("已保存新模板") { repository.createTemplate(name, draft.revision).draft }
    }

    fun updateTemplate(id: String, revision: Long, name: String, items: List<ChoiceItem>): Boolean =
        templateOperation("模板已更新；已套用的草稿保持原样") {
            repository.updateTemplate(id, revision, name, items); null
        }

    fun deleteTemplate(id: String, revision: Long) {
        templateOperation("模板已删除；草稿和历史已保留") { repository.deleteTemplate(id, revision); null }
    }

    fun applyTemplate(id: String, revision: Long) {
        val current = mutable.value
        templateOperation("已套用到转盘", openWheel = true) {
            repository.applyTemplate(id, revision, current.draft.revision)
        }
    }

    fun updateSourceTemplate() {
        val draft = mutable.value.draft
        templateOperation("已更新原模板") { repository.updateTemplateFromDraft(draft.revision).draft }
    }

    fun importExampleTemplates() {
        templateOperation("示例已检查导入，同名模板保持原样") { repository.importExampleTemplates(); null }
    }

    private fun templateOperation(notice: String, openWheel: Boolean = false, action: suspend () -> DraftState?): Boolean {
        val current = mutable.value
        if (!current.editable || current.templatesLoading) return false
        interactionRevision++
        val revision = interactionRevision
        mutable.update { it.copy(templateBusy = true, templateError = null, templateNotice = null) }
        viewModelScope.launch {
            try {
                val draft = action()
                if (draft != null) {
                    lastResults[ToolType.WHEEL] = null
                    savedState.remove<String>("activeDrawId")
                }
                mutable.update { it.copy(templateBusy = false,
                    draft = if (draft != null && draft.revision >= it.draft.revision) draft else it.draft,
                    result = visibleResult(it.destination), templateNotice = notice,
                    templateSuccessVersion = it.templateSuccessVersion + 1) }
                if (openWheel && revision == interactionRevision && mutable.value.destination == Destination.TEMPLATES) {
                    navigate(Destination.WHEEL)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.update { it.copy(templateBusy = false,
                    templateError = when (error) {
                        is IllegalArgumentException, is TemplateConflictException,
                        is TemplateNotFoundException, is MissingTemplateSourceException,
                        is DraftConflictException -> error.message ?: "请检查模板内容。"
                        else -> "模板操作未完成，请重试。"
                    }) }
            }
        }
        return true
    }

    fun addCandidate(label: String): Boolean = updateDraft {
        it + ChoiceItem(UUID.randomUUID().toString(), label)
    }

    fun editCandidate(id: String, label: String): Boolean = updateDraft { items ->
        items.map { if (it.id == id) it.copy(label = label) else it }
    }

    fun removeCandidate(id: String) = updateDraft { items -> items.filterNot { it.id == id } }

    fun loadExample() {
        if (mutable.value.draft.items.isEmpty()) updateDraft {
            listOf("食堂", "面馆", "盖饭", "水饺").map { ChoiceItem(UUID.randomUUID().toString(), it) }
        }
    }

    private fun updateDraft(change: (List<ChoiceItem>) -> List<ChoiceItem>): Boolean {
        val current = mutable.value
        if (!current.editable) return false
        val next = try { InputValidator.wheelItems(change(current.draft.items), allowEmpty = true) }
        catch (error: IllegalArgumentException) {
            mutable.update { it.copy(error = error.message ?: "请检查选项内容。") }; return false
        }
        interactionRevision++
        mutable.update { it.copy(savingDraft = true, error = null) }
        viewModelScope.launch {
            try {
                val saved = repository.saveDraft(current.draft.revision, next)
                lastResults[ToolType.WHEEL] = null
                savedState.remove<String>("activeDrawId")
                mutable.update { it.copy(draft = if (saved.revision >= it.draft.revision) saved else it.draft,
                    savingDraft = false, result = visibleResult(it.destination)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.update { it.copy(savingDraft = false, error = "选项未保存，请重试。${error.message.orEmpty()}") }
            }
        }
        return true
    }

    fun changeDiceCount(count: Int) { updateToolConfiguration(ToolType.DICE) { it.copy(diceCount = count) } }
    fun changeAnswerMode(custom: Boolean) { updateToolConfiguration(ToolType.MAGIC_BALL) { it.copy(useCustomAnswers = custom) } }
    fun addAnswer(label: String): Boolean = updateToolConfiguration(ToolType.MAGIC_BALL) {
        it.copy(customAnswers = it.customAnswers + ChoiceItem(UUID.randomUUID().toString(), label))
    }
    fun editAnswer(id: String, label: String): Boolean = updateToolConfiguration(ToolType.MAGIC_BALL) { config ->
        config.copy(customAnswers = config.customAnswers.map { if (it.id == id) it.copy(label = label) else it })
    }
    fun removeAnswer(id: String) {
        updateToolConfiguration(ToolType.MAGIC_BALL) { config ->
            config.copy(customAnswers = config.customAnswers.filterNot { it.id == id })
        }
    }

    private fun updateToolConfiguration(tool: ToolType, change: (ToolConfiguration) -> ToolConfiguration): Boolean {
        val current = mutable.value
        if (!current.editable) return false
        val config = try {
            val proposed = change(current.toolConfig)
            proposed.copy(diceCount = InputValidator.diceCount(proposed.diceCount),
                customAnswers = InputValidator.magicAnswers(proposed.customAnswers, allowEmpty = true))
        } catch (error: IllegalArgumentException) {
            mutable.update { it.copy(error = error.message ?: "请检查配置内容。") }; return false
        }
        interactionRevision++
        mutable.update { it.copy(savingConfig = true, error = null) }
        viewModelScope.launch {
            try {
                val saved = repository.saveToolConfiguration(current.toolConfig.revision,
                    config.diceCount, config.useCustomAnswers, config.customAnswers)
                lastResults[tool] = null
                savedState.remove<String>("activeDrawId")
                mutable.update { it.copy(toolConfig = if (saved.revision >= it.toolConfig.revision) saved else it.toolConfig,
                    savingConfig = false, result = visibleResult(it.destination)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.update { it.copy(savingConfig = false, error = "配置未保存，请重试。${error.message.orEmpty()}") }
            }
        }
        return true
    }

    fun spin() {
        if (mutable.value.destination == Destination.WHEEL && mutable.value.draft.items.isNotEmpty()) {
            draw(ToolType.WHEEL, mutable.value.draft.items)
        }
    }
    fun flipCoin() { if (mutable.value.destination == Destination.COIN) draw(ToolType.COIN) }
    fun rollDice() { if (mutable.value.destination == Destination.DICE) draw(ToolType.DICE, diceCount = mutable.value.toolConfig.diceCount) }
    fun drawLetter() { if (mutable.value.destination == Destination.LETTER) draw(ToolType.LETTER) }
    fun askMagicBall() {
        if (mutable.value.destination != Destination.MAGIC) return
        val config = mutable.value.toolConfig
        // Empty custom mode stays empty: it never silently falls back to built-in answers.
        draw(ToolType.MAGIC_BALL, if (config.useCustomAnswers) config.customAnswers else DefaultAnswers.items)
    }

    private fun draw(tool: ToolType, items: List<ChoiceItem> = emptyList(), diceCount: Int = 1) {
        if (!mutable.value.editable) return
        interactionRevision++
        lastResults[tool] = null
        mutable.update { it.copy(busy = true, result = null, error = null) }
        try {
            val result = engine.generate(DrawRequest(UUID.randomUUID().toString(), tool, items, diceCount,
                sourceTemplate = if (tool == ToolType.WHEEL) mutable.value.draft.sourceTemplate else null))
            pending = result
            savedState["activeDrawId"] = result.request.id
            viewModelScope.launch { persistPending(result) }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            mutable.update { it.copy(busy = false, error = error.message ?: "暂时无法抽取。") }
        }
    }

    fun retrySave() {
        val result = pending ?: return
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true, error = null) }
        viewModelScope.launch { persistPending(result) }
    }

    private suspend fun persistPending(result: DrawResult) {
        try {
            val existing = repository.find(result.request.id)
            val stored = if (existing != null) {
                check(existing.result == result) { "已保存结果与当前请求不一致。" }; existing
            } else repository.commit(result)
            pending = null
            lastResults[stored.result.request.tool] = stored.result
            val animate = mutable.value.destination.tool == result.request.tool && !mutable.value.reduceMotion &&
                (result.request.tool !in listOf(ToolType.WHEEL, ToolType.MAGIC_BALL) || result.request.items.size > 1)
            mutable.update { it.copy(result = visibleResult(it.destination), busy = animate,
                animating = animate, pendingSave = false, pendingTool = null, error = null) }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            mutable.update { it.copy(busy = false, animating = false, pendingSave = true,
                pendingTool = result.request.tool, error = "尚未确认保存成功。请重试保存，结果不会重新生成。") }
        }
    }

    fun finishAnimation(drawId: String? = null) {
        val current = mutable.value
        if (current.animating && (drawId == null || drawId == current.result?.request?.id)) {
            mutable.update { it.copy(animating = false, busy = false) }
        }
    }

    fun clearHistory() {
        val current = mutable.value
        if (!current.editable) return
        interactionRevision++
        historyClearEpoch++
        historyRestoreJob?.cancel()
        historyPager.pauseForClear()
        mutable.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                repository.clearHistory()
                val currentResult = current.result
                lastResults.clear()
                current.destination.tool?.let { lastResults[it] = currentResult }
                savedState.remove<String>("activeDrawId")
                mutable.update { it.copy(busy = false, result = visibleResultAfterClear(it.destination)) }
                historyPager.resumeAfterClear(success = true)
                restoreHistoryResults()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.update { it.copy(busy = false, error = "历史未清空，请重试。") }
                historyPager.resumeAfterClear(success = false)
                restoreHistoryResults()
            }
        }
    }

    fun dismissError() { if (!mutable.value.pendingSave) mutable.update { it.copy(error = null) } }

    private fun visibleResultAfterClear(destination: Destination): DrawResult? = lastResults[destination.tool]

    companion object {
        fun factory(container: AppContainer) = viewModelFactory {
            initializer {
                val loaded = runCatching { container.settings.read() }
                val settings = loaded.getOrDefault(AppSettings())
                AppViewModel(repository = container.repository, engine = container.engine,
                    savedState = createSavedStateHandle(),
                    initialSettings = settings,
                    initialSettingsError = if (loaded.isFailure) "设置读取失败，当前使用默认值。可重试读取。" else null,
                    settingsWriter = container.settings::write, settingsReader = container.settings::read,
                    roundRepository = container.repository,
                    initialDestination = Destination.entries.find { settings.restoreLastTool && it.tool != null && it.name == settings.lastTool }
                        ?: Destination.WHEEL,
                )
            }
        }
    }
}
