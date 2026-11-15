package com.suixuan.app.ui

import androidx.core.content.edit
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.suixuan.app.AppContainer
import com.suixuan.app.data.DecisionRepository
import com.suixuan.app.data.DraftState
import com.suixuan.app.data.StoredDraw
import com.suixuan.app.data.ToolConfiguration
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.DefaultAnswers
import com.suixuan.app.domain.DrawEngine
import com.suixuan.app.domain.DrawRequest
import com.suixuan.app.domain.DrawResult
import com.suixuan.app.domain.InputValidator
import com.suixuan.app.domain.ToolType
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Destination(val label: String, val tool: ToolType? = null) {
    WHEEL("转盘", ToolType.WHEEL), COIN("硬币", ToolType.COIN), DICE("骰子", ToolType.DICE),
    MAGIC("灵感球", ToolType.MAGIC_BALL), LETTER("字母", ToolType.LETTER), HISTORY("历史"), TEMPLATES("模板")
}

data class AppState(
    val loading: Boolean = true,
    val destination: Destination = Destination.WHEEL,
    val draft: DraftState = DraftState(),
    val toolConfig: ToolConfiguration = ToolConfiguration(),
    val history: List<StoredDraw> = emptyList(),
    val result: DrawResult? = null,
    val busy: Boolean = false,
    val animating: Boolean = false,
    val savingDraft: Boolean = false,
    val savingConfig: Boolean = false,
    val pendingSave: Boolean = false,
    val pendingTool: ToolType? = null,
    val reduceMotion: Boolean = false,
    val error: String? = null,
) {
    val editable get() = !loading && !busy && !savingDraft && !savingConfig && !pendingSave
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
) : ViewModel() {
    private val initialRoute = Destination.entries.find { it.name == savedState.get<String>("destination") }
        ?: initialDestination
    private val mutable = MutableStateFlow(AppState(destination = initialRoute, reduceMotion = initialReduceMotion))
    val state = mutable.asStateFlow()
    private var pending: DrawResult? = null
    private var draftReady = false
    private var configReady = false
    private var interactionRevision = 0L
    // A null entry intentionally hides an old result after its input was edited.
    private val lastResults = mutableMapOf<ToolType, DrawResult?>()

    init {
        viewModelScope.launch {
            try {
                repository.observeDraft().collect { draft ->
                    draftReady = true
                    mutable.update { it.copy(draft = draft, loading = !(draftReady && configReady)) }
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
                    mutable.update { it.copy(toolConfig = config, loading = !(draftReady && configReady)) }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.update { it.copy(error = "读取工具配置失败，请重新打开应用。") }
            }
        }
        viewModelScope.launch {
            try {
                var first = true
                repository.observeHistory().collect { records ->
                    mutable.update { it.copy(history = records) }
                    if (first) {
                        first = false
                        val activeId = savedState.get<String>("activeDrawId")
                        val revision = interactionRevision
                        try {
                            val active = if (activeId != null) repository.find(activeId) else null
                            if (revision == interactionRevision && savedState.get<String>("activeDrawId") == activeId &&
                                !mutable.value.busy && pending == null) {
                                records.forEach {
                                    if (!lastResults.containsKey(it.result.request.tool)) {
                                        lastResults[it.result.request.tool] = it.result
                                    }
                                }
                                active?.let { lastResults[it.result.request.tool] = it.result }
                                mutable.update { it.copy(result = visibleResult(it.destination)) }
                            }
                        } catch (error: Exception) {
                            if (error is CancellationException) throw error
                            if (revision == interactionRevision) {
                                mutable.update { it.copy(error = "历史已加载，上一条结果暂时无法恢复。") }
                            }
                        }
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.update { it.copy(error = "读取历史失败，暂时无法确认保存状态。") }
            }
        }
    }

    private fun visibleResult(destination: Destination): DrawResult? {
        val tool = destination.tool ?: return null
        return if (lastResults.containsKey(tool)) lastResults[tool]
            else mutable.value.history.firstOrNull { it.result.request.tool == tool }?.result
    }

    fun navigate(destination: Destination) {
        finishAnimation()
        interactionRevision++
        savedState["destination"] = destination.name
        if (destination.tool != null) saveDestinationPreference(destination)
        mutable.update { it.copy(destination = destination, result = visibleResult(destination),
            error = if (it.pendingSave) it.error else null) }
    }

    fun setReduceMotion(value: Boolean) {
        saveMotionPreference(value)
        mutable.update { it.copy(reduceMotion = value) }
        if (value) finishAnimation()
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
            val result = engine.generate(DrawRequest(UUID.randomUUID().toString(), tool, items, diceCount))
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
        mutable.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                repository.clearHistory()
                val currentResult = current.result
                lastResults.clear()
                current.destination.tool?.let { lastResults[it] = currentResult }
                savedState.remove<String>("activeDrawId")
                mutable.update { it.copy(busy = false, history = emptyList(), result = visibleResultAfterClear(it.destination)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.update { it.copy(busy = false, error = "历史未清空，请重试。") }
            }
        }
    }

    fun dismissError() { if (!mutable.value.pendingSave) mutable.update { it.copy(error = null) } }

    private fun visibleResultAfterClear(destination: Destination): DrawResult? = lastResults[destination.tool]

    companion object {
        fun factory(container: AppContainer) = viewModelFactory {
            initializer {
                AppViewModel(repository = container.repository, engine = container.engine,
                    savedState = createSavedStateHandle(),
                    initialReduceMotion = container.preferences.getBoolean("reduce_motion", false),
                    saveMotionPreference = { value -> container.preferences.edit { putBoolean("reduce_motion", value) } },
                    initialDestination = Destination.entries.find { it.name == container.preferences.getString("last_tool", null) }
                        ?: Destination.WHEEL,
                    saveDestinationPreference = { route -> container.preferences.edit { putString("last_tool", route.name) } })
            }
        }
    }
}
