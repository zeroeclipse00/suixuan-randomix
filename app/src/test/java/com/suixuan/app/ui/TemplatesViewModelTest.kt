package com.suixuan.app.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.suixuan.app.data.DecisionRepository
import com.suixuan.app.data.HistoryCursor
import com.suixuan.app.data.HistoryOverview
import com.suixuan.app.data.HistoryPage
import com.suixuan.app.data.DecisionTemplate
import com.suixuan.app.data.DraftConflictException
import com.suixuan.app.data.DraftState
import com.suixuan.app.data.MissingTemplateSourceException
import com.suixuan.app.data.StoredDraw
import com.suixuan.app.data.TemplateConflictException
import com.suixuan.app.data.TemplateDraftResult
import com.suixuan.app.data.TemplateNameConflictException
import com.suixuan.app.data.TemplateNotFoundException
import com.suixuan.app.data.ToolConfiguration
import com.suixuan.app.data.ToolConfigurationConflictException
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.DrawEngine
import com.suixuan.app.domain.DrawResult
import com.suixuan.app.domain.InputValidator
import com.suixuan.app.domain.RandomSource
import com.suixuan.app.domain.TemplateRef
import com.suixuan.app.domain.ToolType
import com.suixuan.app.settings.AppSettings
import com.suixuan.app.settings.ThemeMode
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TemplatesViewModelTest {
    private lateinit var dispatcher: TestDispatcher
    private lateinit var store: ViewModelStore

    @Before
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        store = ViewModelStore()
    }

    @After
    fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun templateOperationLocksSynchronouslyBeforeCoroutineAndBlocksDrawApplyAndClear() = runTest(dispatcher) {
        val repository = FakeRepository().apply { createGate = CompletableDeferred() }
        val random = CountingRandomSource()
        val model = createViewModel(repository, random)
        advanceUntilIdle()

        assertTrue(model.createTemplate("新模板"))
        assertTrue(model.state.value.templateBusy)
        assertFalse(model.createTemplate("第二次点击"))
        model.spin()
        model.applyTemplate("template-one", 1)
        model.clearHistory()
        runCurrent()
        assertEquals(1, repository.createCalls)
        assertEquals(0, repository.applyCalls)
        assertEquals(0, repository.clearCalls)
        assertEquals(0, random.calls)

        requireNotNull(repository.createGate).complete(Unit)
        advanceUntilIdle()
        assertFalse(model.state.value.templateBusy)
        assertEquals(1L, model.state.value.templateSuccessVersion)
    }

    @Test
    fun applyingFromTemplatesOpensWheelOnlyAfterSuccessfulSave() = runTest(dispatcher) {
        val repository = FakeRepository()
        val model = createViewModel(repository)
        advanceUntilIdle()
        model.navigate(Destination.TEMPLATES)
        val template = repository.templates.value.single()

        model.applyTemplate(template.id, template.revision)
        advanceUntilIdle()

        assertEquals(Destination.WHEEL, model.state.value.destination)
        assertEquals(template.items, model.state.value.draft.items)
        assertEquals(TemplateRef(template.id, template.revision, template.name), model.state.value.draft.sourceTemplate)
        assertEquals(1L, model.state.value.templateSuccessVersion)
        assertNull(model.state.value.templateError)
    }

    @Test
    fun lateApplySuccessDoesNotStealNavigationFromAnotherTool() = runTest(dispatcher) {
        val repository = FakeRepository().apply { applyGate = CompletableDeferred() }
        val model = createViewModel(repository)
        advanceUntilIdle()
        model.navigate(Destination.TEMPLATES)
        val template = repository.templates.value.single()
        model.applyTemplate(template.id, template.revision)
        runCurrent()
        assertTrue(model.state.value.templateBusy)

        model.navigate(Destination.COIN)
        requireNotNull(repository.applyGate).complete(Unit)
        advanceUntilIdle()

        assertEquals(Destination.COIN, model.state.value.destination)
        assertEquals(template.items, model.state.value.draft.items)
        assertNull(model.state.value.result)
        assertFalse(model.state.value.templateBusy)
    }

    @Test
    fun failedTemplateWritePreservesDraftAndSuccessVersionThenCanRetry() = runTest(dispatcher) {
        val repository = FakeRepository().apply { nextTemplateFailure = IOException("Injected template rollback") }
        val model = createViewModel(repository)
        advanceUntilIdle()
        val originalDraft = model.state.value.draft
        val originalTemplates = model.state.value.templates

        assertTrue(model.createTemplate("重试模板"))
        advanceUntilIdle()
        assertEquals(originalDraft, model.state.value.draft)
        assertEquals(originalTemplates, model.state.value.templates)
        assertEquals(0L, model.state.value.templateSuccessVersion)
        assertNull(model.state.value.templateNotice)
        assertTrue(model.state.value.templateError != null)
        assertFalse(model.state.value.templateBusy)

        assertTrue(model.createTemplate("重试模板"))
        advanceUntilIdle()
        assertEquals(1L, model.state.value.templateSuccessVersion)
        assertEquals(originalDraft.revision + 1, model.state.value.draft.revision)
        assertNull(model.state.value.templateError)
    }

    @Test
    fun duplicateAndStaleVersionFailuresPreserveStateAndRefreshAllowsExplicitRetry() = runTest(dispatcher) {
        val repository = FakeRepository()
        val model = createViewModel(repository)
        advanceUntilIdle()
        val originalDraft = model.state.value.draft
        assertTrue(model.createTemplate("  已存模板  "))
        advanceUntilIdle()
        assertEquals(0L, model.state.value.templateSuccessVersion)
        assertEquals(originalDraft, model.state.value.draft)
        assertTrue(model.state.value.templateError != null)

        val original = repository.templates.value.single()
        val external = original.copy(revision = 2, name = "外部新版本")
        repository.templates.value = listOf(external)
        assertTrue(model.updateTemplate(original.id, 1, "旧表单", original.items))
        advanceUntilIdle()
        assertEquals(listOf(external), model.state.value.templates)
        assertEquals(0L, model.state.value.templateSuccessVersion)
        assertTrue(model.state.value.templateError != null)

        model.refreshTemplates()
        advanceUntilIdle()
        assertFalse(model.state.value.templatesLoading)
        assertNull(model.state.value.templateError)
        assertTrue(model.updateTemplate(external.id, external.revision, "确认更新", external.items))
        advanceUntilIdle()
        assertEquals(3L, model.state.value.templates.single().revision)
        assertEquals("确认更新", model.state.value.templates.single().name)
        assertEquals(originalDraft, model.state.value.draft)
        assertEquals(1L, model.state.value.templateSuccessVersion)
    }

    @Test
    fun drawFreezesAppliedSourceAndLaterTemplateEditOrDeleteCannotRewriteIt() = runTest(dispatcher) {
        val repository = FakeRepository()
        val model = createViewModel(repository)
        advanceUntilIdle()
        val original = repository.templates.value.single()
        model.navigate(Destination.TEMPLATES)
        model.applyTemplate(original.id, original.revision)
        advanceUntilIdle()
        model.spin()
        advanceUntilIdle()
        val stored = repository.history.value.single()
        val originalSource = TemplateRef(original.id, 1, original.name)
        assertEquals(originalSource, stored.result.request.sourceTemplate)

        assertTrue(model.updateTemplate(original.id, 1, "重命名模板", listOf(ChoiceItem("new", "新候选"))))
        advanceUntilIdle()
        model.deleteTemplate(original.id, 2)
        advanceUntilIdle()

        assertEquals(stored, repository.history.value.single())
        assertEquals(original.items, stored.result.request.items)
        assertEquals(originalSource, stored.result.request.sourceTemplate)
        assertEquals(originalSource, model.state.value.draft.sourceTemplate)
        assertTrue(model.state.value.templates.isEmpty())
        val successfulOperations = model.state.value.templateSuccessVersion
        model.updateSourceTemplate()
        advanceUntilIdle()
        assertEquals(successfulOperations, model.state.value.templateSuccessVersion)
        assertTrue(model.state.value.templateError != null)
        assertEquals(stored, repository.history.value.single())
    }

    @Test
    fun failedTemplateSubscriptionCanBeRefreshedWithoutLosingFutureUpdates() = runTest(dispatcher) {
        val repository = FakeRepository().apply { failTemplatesReadOnce = true }
        val model = createViewModel(repository)
        advanceUntilIdle()
        assertFalse(model.state.value.templatesLoading)
        assertTrue(model.state.value.templateError != null)

        model.refreshTemplates()
        advanceUntilIdle()
        assertEquals(2, repository.templateSubscriptions)
        assertEquals(repository.templates.value, model.state.value.templates)
        assertNull(model.state.value.templateError)
        repository.templates.value = emptyList()
        advanceUntilIdle()
        assertTrue(model.state.value.templates.isEmpty())
    }

    @Test
    fun settingsWriterFalseKeepsOriginalSettingsAndRetriesIdenticalTarget() = runTest(dispatcher) {
        val original = AppSettings(reduceMotion = true)
        val attempts = mutableListOf<AppSettings>()
        var allowSave = false
        val model = createViewModel(FakeRepository(), initialSettings = original, writer = {
            attempts += it
            allowSave
        })
        advanceUntilIdle()

        model.setThemeMode(ThemeMode.DARK)
        assertEquals(original, model.state.value.settings)
        assertTrue(model.state.value.settingsError != null)
        assertEquals(listOf(original.copy(themeMode = ThemeMode.DARK)), attempts)
        allowSave = true
        model.retryReadSettings()

        assertEquals(listOf(attempts.first(), attempts.first()), attempts)
        assertEquals(original.copy(themeMode = ThemeMode.DARK), model.state.value.settings)
        assertNull(model.state.value.settingsError)
    }

    @Test
    fun settingsWriterThrowSurvivesNavigationAndRetryRetainsFailedPreferenceTarget() = runTest(dispatcher) {
        val original = AppSettings(themeMode = ThemeMode.LIGHT, reduceMotion = false)
        val attempts = mutableListOf<AppSettings>()
        var fail = true
        val model = createViewModel(FakeRepository(), initialSettings = original, writer = {
            attempts += it
            if (fail) throw IOException("Injected settings write failure")
            true
        })
        advanceUntilIdle()

        model.setReduceMotion(true)
        assertEquals(original, model.state.value.settings)
        assertTrue(model.state.value.settingsError != null)
        model.navigate(Destination.COIN)
        assertEquals(1, attempts.size)
        assertEquals(original, model.state.value.settings)
        assertTrue(model.state.value.settingsError != null)

        fail = false
        model.retryReadSettings()
        assertEquals(2, attempts.size)
        assertTrue(attempts.last().reduceMotion)
        assertEquals(ThemeMode.LIGHT, attempts.last().themeMode)
        assertEquals("COIN", attempts.last().lastTool)
        assertEquals(attempts.last(), model.state.value.settings)
        assertNull(model.state.value.settingsError)
    }

    @Test
    fun initialSettingsReadFailureBlocksDefaultOverwriteUntilExplicitReadRetrySucceeds() = runTest(dispatcher) {
        val loaded = AppSettings(ThemeMode.DARK, reduceMotion = true, restoreLastTool = false, lastTool = "DICE")
        val attempts = mutableListOf<AppSettings>()
        var reads = 0
        val model = createViewModel(FakeRepository(), initialSettings = AppSettings(),
            initialSettingsError = "Injected initial settings read failure",
            writer = { attempts += it; true }, reader = { reads += 1; loaded })
        advanceUntilIdle()

        model.setThemeMode(ThemeMode.LIGHT)
        model.navigate(Destination.COIN)
        assertTrue(attempts.isEmpty())
        assertEquals(ThemeMode.SYSTEM, model.state.value.settings.themeMode)
        assertTrue(model.state.value.settingsError != null)

        model.retryReadSettings()
        assertEquals(1, reads)
        assertEquals(loaded, model.state.value.settings)
        assertNull(model.state.value.settingsError)
        model.setThemeMode(ThemeMode.LIGHT)
        assertEquals(listOf(loaded.copy(themeMode = ThemeMode.LIGHT)), attempts)
        assertEquals(loaded.copy(themeMode = ThemeMode.LIGHT), model.state.value.settings)
    }

    @Test
    fun lateLowerRevisionFlowsCannotUndoAppliedSourceOrCommittedConfiguration() = runTest(dispatcher) {
        val repository = FakeRepository()
        val model = createViewModel(repository)
        advanceUntilIdle()
        val oldDraft = model.state.value.draft
        val oldConfiguration = model.state.value.toolConfig
        val template = repository.templates.value.single()
        model.navigate(Destination.TEMPLATES)
        model.applyTemplate(template.id, template.revision)
        advanceUntilIdle()
        val applied = model.state.value.draft
        assertEquals(TemplateRef(template.id, template.revision, template.name), applied.sourceTemplate)

        repository.draft.value = oldDraft
        advanceUntilIdle()
        assertEquals(applied, model.state.value.draft)
        model.changeDiceCount(3)
        advanceUntilIdle()
        val savedConfiguration = model.state.value.toolConfig
        assertEquals(3, savedConfiguration.diceCount)

        repository.config.value = oldConfiguration
        advanceUntilIdle()
        assertEquals(applied, model.state.value.draft)
        assertEquals(savedConfiguration, model.state.value.toolConfig)
    }

    private fun createViewModel(
        repository: DecisionRepository,
        random: RandomSource = CountingRandomSource(),
        initialSettings: AppSettings = AppSettings(reduceMotion = true),
        initialSettingsError: String? = null,
        writer: (AppSettings) -> Boolean = { true },
        reader: (() -> AppSettings)? = null,
    ): AppViewModel = AppViewModel(
        repository, DrawEngine(random), SavedStateHandle(),
        initialSettings = initialSettings,
        initialSettingsError = initialSettingsError,
        settingsWriter = writer,
        settingsReader = reader,
    ).also { store.put("template-settings-model", it) }

    private class CountingRandomSource : RandomSource {
        var calls = 0
            private set

        override fun nextInt(bound: Int): Int {
            require(bound > 0)
            calls += 1
            return 0
        }
    }

    /** Behavioral fake only; actual transaction/CAS/codec validation belongs to Room tests. */
    private class FakeRepository : DecisionRepository {
        val draft = MutableStateFlow(DraftState(1, listOf(ChoiceItem("draft-food", "食堂"), ChoiceItem("draft-noodles", "面馆"))))
        val config = MutableStateFlow(ToolConfiguration())
        val templates = MutableStateFlow(listOf(DecisionTemplate("template-one", "已存模板", 1,
            listOf(ChoiceItem("template-walk", "散步"), ChoiceItem("template-rest", "休息")), 100)))
        val history = MutableStateFlow<List<StoredDraw>>(emptyList())
        var createGate: CompletableDeferred<Unit>? = null
        var applyGate: CompletableDeferred<Unit>? = null
        var nextTemplateFailure: Throwable? = null
        var failTemplatesReadOnce = false
        var templateSubscriptions = 0
        var createCalls = 0
        var applyCalls = 0
        var clearCalls = 0
        private var nextTemplate = 0
        private var sequence = 0L

        override fun observeDraft(): Flow<DraftState> = draft
        override fun observeHistory(): Flow<List<StoredDraw>> = history
        override fun observeHistoryOverview(): Flow<HistoryOverview> = history.map(::fakeHistoryOverview)
        override suspend fun historyPage(tool: ToolType?, cursor: HistoryCursor?, pageSize: Int): HistoryPage =
            fakeHistoryPage(history.value, tool, cursor, pageSize)
        override suspend fun latestResults(): List<StoredDraw> = history.value.sortedByDescending { it.sequence }
            .distinctBy { it.result.request.tool }
        override fun observeToolConfiguration(): Flow<ToolConfiguration> = config
        override fun observeTemplates(): Flow<List<DecisionTemplate>> = flow {
            templateSubscriptions += 1
            if (failTemplatesReadOnce) {
                failTemplatesReadOnce = false
                throw IOException("Injected template read failure")
            }
            emitAll(templates)
        }

        override suspend fun saveDraft(expectedRevision: Long, items: List<ChoiceItem>): DraftState {
            checkDraft(expectedRevision)
            return draft.value.copy(revision = expectedRevision + 1, items = items.map { it.copy() })
                .also { draft.value = it }
        }

        override suspend fun saveToolConfiguration(expectedRevision: Long, diceCount: Int,
            useCustomAnswers: Boolean, customAnswers: List<ChoiceItem>): ToolConfiguration {
            if (config.value.revision != expectedRevision) throw ToolConfigurationConflictException()
            return ToolConfiguration(expectedRevision + 1, diceCount, useCustomAnswers, customAnswers.map { it.copy() })
                .also { config.value = it }
        }

        override suspend fun createTemplate(name: String, expectedDraftRevision: Long): TemplateDraftResult {
            createCalls += 1
            createGate?.await()
            failTemplateOperationIfNeeded()
            checkDraft(expectedDraftRevision)
            val normalized = InputValidator.templateName(name)
            ensureUnique(normalized)
            val template = DecisionTemplate("created-${++nextTemplate}", normalized, 1,
                InputValidator.wheelItems(draft.value.items), 100L + nextTemplate)
            templates.value = templates.value + template
            return TemplateDraftResult(template, associate(template))
        }

        override suspend fun updateTemplate(id: String, expectedRevision: Long, name: String,
            items: List<ChoiceItem>): DecisionTemplate {
            failTemplateOperationIfNeeded()
            val current = requireTemplate(id, expectedRevision)
            val normalized = InputValidator.templateName(name)
            ensureUnique(normalized, id)
            val updated = current.copy(name = normalized, revision = current.revision + 1,
                items = InputValidator.wheelItems(items), updatedAtMillis = current.updatedAtMillis + 1)
            templates.value = templates.value.map { if (it.id == id) updated else it }
            return updated
        }

        override suspend fun deleteTemplate(id: String, expectedRevision: Long) {
            failTemplateOperationIfNeeded()
            requireTemplate(id, expectedRevision)
            templates.value = templates.value.filterNot { it.id == id }
        }

        override suspend fun applyTemplate(id: String, expectedTemplateRevision: Long,
            expectedDraftRevision: Long): DraftState {
            applyCalls += 1
            applyGate?.await()
            failTemplateOperationIfNeeded()
            checkDraft(expectedDraftRevision)
            return associate(requireTemplate(id, expectedTemplateRevision))
        }

        override suspend fun updateTemplateFromDraft(expectedDraftRevision: Long): TemplateDraftResult {
            checkDraft(expectedDraftRevision)
            val source = draft.value.sourceTemplate ?: throw MissingTemplateSourceException()
            val updated = updateTemplate(source.id, source.revision, source.name, draft.value.items)
            return TemplateDraftResult(updated, associate(updated))
        }

        override suspend fun importExampleTemplates(): Int {
            failTemplateOperationIfNeeded()
            return 0
        }

        override suspend fun commit(result: DrawResult): StoredDraw {
            val existing = find(result.request.id)
            if (existing != null) {
                check(existing.result == result)
                return existing
            }
            return StoredDraw(++sequence, result).also { history.value = listOf(it) + history.value }
        }

        override suspend fun find(drawId: String): StoredDraw? = history.value.firstOrNull { it.result.request.id == drawId }

        override suspend fun clearHistory() {
            clearCalls += 1
            history.value = emptyList()
        }

        private fun checkDraft(expected: Long) {
            if (draft.value.revision != expected) throw DraftConflictException()
        }

        private fun requireTemplate(id: String, revision: Long): DecisionTemplate {
            val template = templates.value.firstOrNull { it.id == id } ?: throw TemplateNotFoundException()
            if (template.revision != revision) throw TemplateConflictException()
            return template
        }

        private fun ensureUnique(name: String, excludingId: String? = null) {
            if (templates.value.any { it.id != excludingId && InputValidator.duplicateKey(it.name) == InputValidator.duplicateKey(name) }) {
                throw TemplateNameConflictException()
            }
        }

        private fun associate(template: DecisionTemplate): DraftState = DraftState(
            draft.value.revision + 1, template.items.map { it.copy() },
            TemplateRef(template.id, template.revision, template.name),
        ).also { draft.value = it }

        private fun failTemplateOperationIfNeeded() {
            nextTemplateFailure?.let { nextTemplateFailure = null; throw it }
        }
    }
}
