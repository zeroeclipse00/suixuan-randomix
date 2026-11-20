package com.suixuan.app.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.suixuan.app.data.DecisionRepository
import com.suixuan.app.data.DraftConflictException
import com.suixuan.app.data.DraftState
import com.suixuan.app.data.StoredDraw
import com.suixuan.app.data.ToolConfiguration
import com.suixuan.app.data.ToolConfigurationConflictException
import com.suixuan.app.data.DecisionTemplate
import com.suixuan.app.data.TemplateDraftResult
import com.suixuan.app.data.HistoryCursor
import com.suixuan.app.data.HistoryOverview
import com.suixuan.app.data.HistoryPage
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.DefaultAnswers
import com.suixuan.app.domain.DrawEngine
import com.suixuan.app.domain.DrawRequest
import com.suixuan.app.domain.DrawResult
import com.suixuan.app.domain.RandomSource
import com.suixuan.app.domain.ToolType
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModelTest {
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
    fun rapidClicksAcquireBusyGateBeforeCommitCoroutineRuns() = runTest(dispatcher) {
        val random = CountingRandomSource()
        val repository = FakeRepository().apply { commitGate = CompletableDeferred() }
        val viewModel = createViewModel(repository, random)
        advanceUntilIdle()
        assertFalse(viewModel.state.value.loading)

        viewModel.spin()
        viewModel.spin()
        viewModel.spin()

        // Generation is synchronous, while the commit coroutine has not started yet.
        assertEquals(1, random.calls)
        assertTrue(viewModel.state.value.busy)
        assertTrue(repository.attemptedResults.isEmpty())
        runCurrent()
        assertEquals(1, repository.attemptedResults.size)
        assertTrue(repository.history.value.isEmpty())

        requireNotNull(repository.commitGate).complete(Unit)
        advanceUntilIdle()
        assertEquals(1, random.calls)
        assertEquals(1, repository.history.value.size)
        assertEquals(repository.history.value.single().result, viewModel.state.value.result)
        assertFalse(viewModel.state.value.busy)
    }

    @Test
    fun lostCommitResponseRetriesLookupAndRestoresSameResultWithoutResampling() = runTest(dispatcher) {
        val random = CountingRandomSource()
        val repository = FakeRepository().apply { failAfterCommitOnce = true }
        val viewModel = createViewModel(repository, random)
        advanceUntilIdle()

        viewModel.spin()
        advanceUntilIdle()
        val committed = repository.history.value.single()
        assertTrue(viewModel.state.value.pendingSave)
        assertFalse(viewModel.state.value.busy)
        assertNull(viewModel.state.value.result)
        assertEquals(1, repository.attemptedResults.size)

        viewModel.retrySave()
        advanceUntilIdle()

        assertEquals(1, random.calls)
        assertEquals(1, repository.attemptedResults.size)
        assertEquals(listOf(committed), repository.history.value)
        assertEquals(committed.result, viewModel.state.value.result)
        assertFalse(viewModel.state.value.pendingSave)
        assertFalse(viewModel.state.value.busy)
        assertNull(viewModel.state.value.error)
    }

    @Test
    fun rolledBackCommitRetriesExactlySameEnvelopeInsteadOfGeneratingAgain() = runTest(dispatcher) {
        val random = CountingRandomSource()
        val repository = FakeRepository().apply { failBeforeCommitOnce = true }
        val viewModel = createViewModel(repository, random)
        advanceUntilIdle()

        viewModel.spin()
        advanceUntilIdle()
        val original = repository.attemptedResults.single()
        assertTrue(viewModel.state.value.pendingSave)
        assertTrue(repository.history.value.isEmpty())
        assertNull(viewModel.state.value.result)

        // A new spin cannot bypass the unresolved save and silently reroll.
        viewModel.spin()
        assertEquals(1, random.calls)
        viewModel.retrySave()
        advanceUntilIdle()

        assertEquals(1, random.calls)
        assertEquals(listOf(original, original), repository.attemptedResults)
        assertEquals(original, repository.history.value.single().result)
        assertEquals(original, viewModel.state.value.result)
        assertFalse(viewModel.state.value.pendingSave)
    }

    @Test
    fun clearingHistoryAndLateAnimationCallbacksCannotResurrectOrFinishAnotherDraw() = runTest(dispatcher) {
        val random = CountingRandomSource()
        val repository = FakeRepository()
        val viewModel = createViewModel(repository, random, reduceMotion = false)
        advanceUntilIdle()

        viewModel.spin()
        advanceUntilIdle()
        val oldId = requireNotNull(viewModel.state.value.result).request.id
        assertTrue(viewModel.state.value.animating)
        viewModel.finishAnimation(oldId)
        viewModel.clearHistory()
        advanceUntilIdle()
        assertEquals(1, repository.clearCalls)
        assertTrue(repository.history.value.isEmpty())

        viewModel.finishAnimation(oldId)
        advanceUntilIdle()
        assertTrue(repository.history.value.isEmpty())
        assertTrue(viewModel.state.value.history.isEmpty())
        assertEquals(1, repository.attemptedResults.size)

        viewModel.spin()
        advanceUntilIdle()
        val newId = requireNotNull(viewModel.state.value.result).request.id
        assertNotEquals(oldId, newId)
        viewModel.finishAnimation(oldId)
        assertTrue(viewModel.state.value.animating)
        assertTrue(viewModel.state.value.busy)
        assertEquals(listOf(newId), repository.history.value.map { it.result.request.id })
        assertEquals(2, random.calls)

        viewModel.finishAnimation(newId)
        assertFalse(viewModel.state.value.animating)
        assertFalse(viewModel.state.value.busy)
    }

    @Test
    fun delayedInitialRestoreCannotOverwriteDrawCompletedAfterLookupStarted() = runTest(dispatcher) {
        val random = CountingRandomSource()
        val repository = FakeRepository().apply {
            seed(wheel("previous-draw", selectedIndex = 1))
            gatedFindId = "previous-draw"
            findGate = CompletableDeferred()
        }
        val viewModel = createViewModel(
            repository, random,
            savedState = SavedStateHandle(mapOf("activeDrawId" to "previous-draw")),
        )
        runCurrent()
        assertFalse(viewModel.state.value.loading)
        assertEquals(1, repository.findCalls.count { it == "previous-draw" })

        viewModel.spin()
        advanceUntilIdle()
        val newResult = requireNotNull(viewModel.state.value.result)
        assertNotEquals("previous-draw", newResult.request.id)
        assertEquals("食堂", newResult.displayText)

        requireNotNull(repository.findGate).complete(Unit)
        advanceUntilIdle()

        assertEquals(newResult, viewModel.state.value.result)
        assertEquals(1, random.calls)
        assertEquals(2, viewModel.state.value.history.size)
        assertEquals(newResult.request.id, viewModel.state.value.history.first().result.request.id)
    }

    @Test
    fun failedInitialRestoreDoesNotTerminateSubsequentHistoryCollection() = runTest(dispatcher) {
        val repository = FakeRepository().apply {
            seed(wheel("previous-draw"))
            failFindIdOnce = "previous-draw"
        }
        val viewModel = createViewModel(
            repository, CountingRandomSource(),
            savedState = SavedStateHandle(mapOf("activeDrawId" to "previous-draw")),
        )
        advanceUntilIdle()
        assertEquals(1, repository.findCalls.count { it == "previous-draw" })

        // Simulate another repository writer after the one-off restoration lookup failed.
        val added = repository.commit(wheel("later-draw", selectedIndex = 1))
        advanceUntilIdle()

        assertEquals(listOf("later-draw", "previous-draw"),
            viewModel.state.value.history.map { it.result.request.id })
        assertEquals(added, viewModel.state.value.history.first())
    }

    @Test
    fun eachToolCommitsItsOwnRequestAndStructuredResultToSharedHistory() = runTest(dispatcher) {
        val random = CountingRandomSource()
        val repository = FakeRepository()
        val viewModel = createViewModel(repository, random)
        advanceUntilIdle()

        viewModel.spin()
        advanceUntilIdle()
        viewModel.navigate(Destination.COIN)
        viewModel.flipCoin()
        advanceUntilIdle()
        viewModel.navigate(Destination.DICE)
        viewModel.rollDice()
        advanceUntilIdle()
        viewModel.navigate(Destination.MAGIC)
        viewModel.askMagicBall()
        advanceUntilIdle()
        viewModel.navigate(Destination.LETTER)
        viewModel.drawLetter()
        advanceUntilIdle()

        assertEquals(listOf(ToolType.WHEEL, ToolType.COIN, ToolType.DICE, ToolType.MAGIC_BALL, ToolType.LETTER),
            repository.attemptedResults.map { it.request.tool })
        assertEquals(listOf(0), repository.attemptedResults.single { it.request.tool == ToolType.COIN }.values)
        assertEquals(listOf(1), repository.attemptedResults.single { it.request.tool == ToolType.DICE }.values)
        val magic = repository.attemptedResults.single { it.request.tool == ToolType.MAGIC_BALL }
        assertEquals(DefaultAnswers.items, magic.request.items)
        assertEquals(DefaultAnswers.items.first().label, magic.displayText)
        assertEquals("A", repository.attemptedResults.single { it.request.tool == ToolType.LETTER }.displayText)
        assertEquals(repository.attemptedResults.asReversed(), repository.history.value.map { it.result })
        assertEquals(ToolType.LETTER, viewModel.state.value.result?.request?.tool)
        assertEquals(5, random.calls)
    }

    @Test
    fun persistedDiceCountIsUsedAfterCoordinatorRecreation() = runTest(dispatcher) {
        val repository = FakeRepository()
        val first = createViewModel(repository, CountingRandomSource())
        advanceUntilIdle()
        first.navigate(Destination.DICE)
        first.changeDiceCount(3)
        assertTrue(first.state.value.savingConfig)
        advanceUntilIdle()
        assertEquals(3, first.state.value.toolConfig.diceCount)
        assertEquals(1L, first.state.value.toolConfig.revision)

        val random = CountingRandomSource()
        val recreated = createViewModel(repository, random, initialDestination = Destination.DICE)
        advanceUntilIdle()
        recreated.rollDice()
        advanceUntilIdle()

        val result = requireNotNull(recreated.state.value.result)
        assertEquals(3, result.request.diceCount)
        assertEquals(listOf(1, 1, 1), result.values)
        assertEquals(3, random.calls)
        assertEquals(1, repository.configurationSaveCalls)
    }

    @Test
    fun emptyCustomAnswerModeNeverFallsBackAndSingleAnswerNeedsNoRandomCall() = runTest(dispatcher) {
        val random = CountingRandomSource()
        val repository = FakeRepository()
        val viewModel = createViewModel(repository, random)
        advanceUntilIdle()
        viewModel.navigate(Destination.MAGIC)
        viewModel.changeAnswerMode(true)
        advanceUntilIdle()

        viewModel.askMagicBall()
        advanceUntilIdle()
        assertTrue(viewModel.state.value.toolConfig.useCustomAnswers)
        assertTrue(viewModel.state.value.toolConfig.customAnswers.isEmpty())
        assertTrue(repository.history.value.isEmpty())
        assertTrue(repository.attemptedResults.isEmpty())
        assertEquals(0, random.calls)
        assertFalse(viewModel.state.value.busy)
        assertFalse(viewModel.state.value.pendingSave)
        assertTrue(viewModel.state.value.error != null)

        assertTrue(viewModel.addAnswer("  散步  "))
        advanceUntilIdle()
        viewModel.askMagicBall()
        advanceUntilIdle()

        val result = requireNotNull(viewModel.state.value.result)
        assertEquals("散步", result.displayText)
        assertEquals(listOf("散步"), result.request.items.map { it.label })
        assertEquals(0, random.calls)
        assertEquals(1, repository.history.value.size)
    }

    @Test
    fun editingAndRemovingAnswersDoNotChangePreviouslyCommittedAnswerSnapshot() = runTest(dispatcher) {
        val repository = FakeRepository()
        val viewModel = createViewModel(repository, CountingRandomSource())
        advanceUntilIdle()
        viewModel.navigate(Destination.MAGIC)
        assertTrue(viewModel.addAnswer("散步"))
        advanceUntilIdle()
        assertTrue(viewModel.addAnswer("听音乐"))
        advanceUntilIdle()
        viewModel.changeAnswerMode(true)
        advanceUntilIdle()
        viewModel.askMagicBall()
        advanceUntilIdle()
        val original = repository.history.value.single()
        val firstId = original.result.request.items.first().id
        val secondId = original.result.request.items.last().id

        assertTrue(viewModel.editAnswer(firstId, "阅读"))
        advanceUntilIdle()
        viewModel.removeAnswer(secondId)
        advanceUntilIdle()

        assertEquals(listOf("阅读"), viewModel.state.value.toolConfig.customAnswers.map { it.label })
        assertEquals(original, repository.history.value.single())
        assertEquals(listOf("散步", "听音乐"), original.result.request.items.map { it.label })
        assertEquals("散步", original.result.displayText)
        assertNull(viewModel.state.value.result)
    }

    @Test
    fun pendingCoinSaveLocksOtherToolsAndRetryRestoresOnlyCoinResult() = runTest(dispatcher) {
        val random = CountingRandomSource()
        val repository = FakeRepository().apply { failBeforeCommitOnce = true }
        val viewModel = createViewModel(repository, random)
        advanceUntilIdle()
        viewModel.navigate(Destination.COIN)
        viewModel.flipCoin()
        advanceUntilIdle()
        val original = repository.attemptedResults.single()
        assertEquals(ToolType.COIN, viewModel.state.value.pendingTool)

        viewModel.navigate(Destination.DICE)
        viewModel.rollDice()
        viewModel.changeDiceCount(3)
        assertEquals(1, random.calls)
        assertEquals(1, viewModel.state.value.toolConfig.diceCount)
        assertTrue(viewModel.state.value.pendingSave)
        assertNull(viewModel.state.value.result)

        viewModel.retrySave()
        advanceUntilIdle()
        assertFalse(viewModel.state.value.pendingSave)
        assertNull(viewModel.state.value.pendingTool)
        assertNull(viewModel.state.value.result)
        assertEquals(listOf(original, original), repository.attemptedResults)
        assertEquals(1, random.calls)
        viewModel.navigate(Destination.COIN)
        assertEquals(original, viewModel.state.value.result)
    }

    @Test
    fun navigationWhileCoinIsSavingCannotRevealCoinOnDiceOrLetterPage() = runTest(dispatcher) {
        val random = CountingRandomSource()
        val repository = FakeRepository().apply { commitGate = CompletableDeferred() }
        val viewModel = createViewModel(repository, random)
        advanceUntilIdle()
        viewModel.navigate(Destination.COIN)
        viewModel.flipCoin()
        runCurrent()
        assertTrue(viewModel.state.value.busy)

        viewModel.navigate(Destination.DICE)
        viewModel.rollDice()
        assertNull(viewModel.state.value.result)
        viewModel.navigate(Destination.LETTER)
        viewModel.drawLetter()
        assertNull(viewModel.state.value.result)
        assertEquals(1, random.calls)

        requireNotNull(repository.commitGate).complete(Unit)
        advanceUntilIdle()
        assertEquals(Destination.LETTER, viewModel.state.value.destination)
        assertNull(viewModel.state.value.result)
        assertFalse(viewModel.state.value.busy)
        assertEquals(ToolType.COIN, repository.history.value.single().result.request.tool)
        viewModel.navigate(Destination.COIN)
        assertEquals(repository.history.value.single().result, viewModel.state.value.result)
    }

    @Test
    fun letterModePreservesWheelDraftAndReturnsToItsOwnPreviousResult() = runTest(dispatcher) {
        val repository = FakeRepository()
        val routes = mutableListOf<Destination>()
        val viewModel = createViewModel(repository, CountingRandomSource(), saveDestination = { routes += it })
        advanceUntilIdle()
        viewModel.spin()
        advanceUntilIdle()
        val wheelResult = requireNotNull(viewModel.state.value.result)
        val draftBefore = viewModel.state.value.draft

        viewModel.navigate(Destination.LETTER)
        assertNull(viewModel.state.value.result)
        viewModel.drawLetter()
        advanceUntilIdle()
        assertEquals(ToolType.LETTER, viewModel.state.value.result?.request?.tool)
        assertEquals(draftBefore, viewModel.state.value.draft)
        viewModel.navigate(Destination.WHEEL)

        assertEquals(wheelResult, viewModel.state.value.result)
        assertEquals(draftBefore, viewModel.state.value.draft)
        assertEquals(listOf(Destination.LETTER, Destination.WHEEL), routes)
    }

    @Test
    fun restorationSelectsResultForCurrentToolInsteadOfNewestGlobalActiveResult() = runTest(dispatcher) {
        val random = CountingRandomSource()
        val repository = FakeRepository()
        val generator = DrawEngine(RandomSource { 0 })
        val wheelResult = wheel("saved-wheel")
        val coinResult = generator.generate(DrawRequest("saved-coin", ToolType.COIN, createdAtMillis = 101))
        val letterResult = generator.generate(DrawRequest("saved-letter", ToolType.LETTER, createdAtMillis = 102))
        repository.seed(wheelResult)
        repository.seed(coinResult)
        repository.seed(letterResult)

        val viewModel = createViewModel(repository, random,
            savedState = SavedStateHandle(mapOf("activeDrawId" to "saved-letter")),
            initialDestination = Destination.COIN)
        advanceUntilIdle()

        assertEquals(coinResult, viewModel.state.value.result)
        viewModel.navigate(Destination.WHEEL)
        assertEquals(wheelResult, viewModel.state.value.result)
        viewModel.navigate(Destination.LETTER)
        assertEquals(letterResult, viewModel.state.value.result)
        assertEquals(0, random.calls)
        assertTrue(repository.attemptedResults.isEmpty())
    }

    @Test
    fun failedConfigurationSaveKeepsCommittedDiceCountUntilSuccessfulRetry() = runTest(dispatcher) {
        val random = CountingRandomSource()
        val repository = FakeRepository().apply { failConfigurationSaveOnce = true }
        val viewModel = createViewModel(repository, random, initialDestination = Destination.DICE)
        advanceUntilIdle()

        viewModel.changeDiceCount(3)
        assertTrue(viewModel.state.value.savingConfig)
        advanceUntilIdle()
        assertFalse(viewModel.state.value.savingConfig)
        assertEquals(1, viewModel.state.value.toolConfig.diceCount)
        assertEquals(0L, viewModel.state.value.toolConfig.revision)
        assertTrue(viewModel.state.value.error != null)

        viewModel.rollDice()
        advanceUntilIdle()
        assertEquals(1, viewModel.state.value.result?.request?.diceCount)
        assertEquals(listOf(1), viewModel.state.value.result?.values)
        viewModel.changeDiceCount(3)
        advanceUntilIdle()
        assertEquals(3, viewModel.state.value.toolConfig.diceCount)
        assertEquals(1L, viewModel.state.value.toolConfig.revision)
        assertEquals(2, repository.configurationSaveCalls)
    }

    @Test
    fun lateFirstHistoryEmissionCannotRestoreResultsHiddenBySuccessfulInputEdits() = runTest(dispatcher) {
        val generator = DrawEngine(RandomSource { 0 })
        val repository = FakeRepository().apply {
            seed(wheel("old-wheel"))
            seed(generator.generate(DrawRequest("old-dice", ToolType.DICE, createdAtMillis = 101)))
            seed(generator.generate(DrawRequest("old-coin", ToolType.COIN, createdAtMillis = 102)))
            initialHistoryGate = CompletableDeferred()
        }
        val viewModel = createViewModel(repository, CountingRandomSource())
        advanceUntilIdle()
        assertFalse(viewModel.state.value.loading)
        assertTrue(viewModel.addCandidate("盖饭"))
        advanceUntilIdle()
        viewModel.changeDiceCount(3)
        advanceUntilIdle()

        requireNotNull(repository.initialHistoryGate).complete(Unit)
        advanceUntilIdle()

        assertEquals(3, viewModel.state.value.history.size)
        assertNull(viewModel.state.value.result)
        viewModel.navigate(Destination.DICE)
        assertNull(viewModel.state.value.result)
        viewModel.navigate(Destination.COIN)
        assertEquals("old-coin", viewModel.state.value.result?.request?.id)
        viewModel.navigate(Destination.WHEEL)
        assertNull(viewModel.state.value.result)
    }

    @Test
    fun staleDraftSaveResponseCannotOverwriteNewerObservedDraftRevision() = runTest(dispatcher) {
        val newest = DraftState(3, listOf(ChoiceItem("external", "稍后保存的新候选")))
        val repository = FakeRepository().apply {
            nextDraftEmissionBeforeReturn = newest
            draftSaveReturnGate = CompletableDeferred()
        }
        val viewModel = createViewModel(repository, CountingRandomSource())
        advanceUntilIdle()

        assertTrue(viewModel.addCandidate("盖饭"))
        advanceUntilIdle()
        assertTrue(viewModel.state.value.savingDraft)
        assertEquals(newest, viewModel.state.value.draft)

        requireNotNull(repository.draftSaveReturnGate).complete(Unit)
        advanceUntilIdle()

        assertFalse(viewModel.state.value.savingDraft)
        assertEquals(newest, viewModel.state.value.draft)
    }

    @Test
    fun staleConfigurationSaveResponseCannotOverwriteNewerObservedConfigurationRevision() = runTest(dispatcher) {
        val newest = ToolConfiguration(revision = 2, diceCount = 3)
        val repository = FakeRepository().apply {
            nextConfigurationEmissionBeforeReturn = newest
            configurationSaveReturnGate = CompletableDeferred()
        }
        val viewModel = createViewModel(repository, CountingRandomSource(), initialDestination = Destination.DICE)
        advanceUntilIdle()

        viewModel.changeDiceCount(2)
        advanceUntilIdle()
        assertTrue(viewModel.state.value.savingConfig)
        assertEquals(newest, viewModel.state.value.toolConfig)

        requireNotNull(repository.configurationSaveReturnGate).complete(Unit)
        advanceUntilIdle()

        assertFalse(viewModel.state.value.savingConfig)
        assertEquals(newest, viewModel.state.value.toolConfig)
    }

    @Test
    fun clearWhileInitialRestoreIsSuspendedImmediatelyRemovesFallbackHistoryAcrossTools() = runTest(dispatcher) {
        val repository = FakeRepository().apply {
            seed(wheel("previous-draw"))
            seed(DrawEngine(RandomSource { 0 }).generate(DrawRequest("previous-coin", ToolType.COIN, createdAtMillis = 101)))
            gatedFindId = "previous-draw"
            findGate = CompletableDeferred()
        }
        val viewModel = createViewModel(repository, CountingRandomSource(),
            savedState = SavedStateHandle(mapOf("activeDrawId" to "previous-draw")))
        runCurrent()
        assertEquals(2, viewModel.state.value.history.size)
        assertFalse(viewModel.state.value.loading)

        viewModel.clearHistory()
        advanceUntilIdle()
        // The initial history collector is still waiting for find; it has not consumed
        // the repository's empty emission. Clear must update the UI immediately.
        assertTrue(viewModel.state.value.history.isEmpty())
        viewModel.navigate(Destination.COIN)
        assertNull(viewModel.state.value.result)
        assertTrue(repository.history.value.isEmpty())

        requireNotNull(repository.findGate).complete(Unit)
        advanceUntilIdle()
        assertTrue(viewModel.state.value.history.isEmpty())
        assertNull(viewModel.state.value.result)
        assertEquals(1, repository.clearCalls)
    }

    @Test
    fun restoresEachToolWithoutReadingAllHistoryOrDependingOnTheVisibleFilter() = runTest(dispatcher) {
        val repository = FakeRepository()
        val oldWheel = repository.seed(wheel("outside-visible-page"))
        repeat(100) { index -> repository.seed(DrawResult(DrawRequest("coin-$index", ToolType.COIN),
            values = listOf(0), displayText = "正面")) }
        val letter = repository.seed(DrawResult(DrawRequest("last-letter", ToolType.LETTER),
            values = listOf(25), displayText = "Z"))
        val model = createViewModel(repository, CountingRandomSource(),
            savedState = SavedStateHandle(mapOf("historyFilter" to ToolType.DICE.name)))
        advanceUntilIdle()
        assertTrue(model.state.value.history.isEmpty())
        assertEquals(102, model.state.value.historyState.totalCount)
        assertEquals(oldWheel.result, model.state.value.result)
        model.navigate(Destination.LETTER)
        assertEquals(letter.result, model.state.value.result)
        assertEquals(0, repository.legacyHistorySubscriptions)
        assertEquals(1, repository.latestResultsCalls)
    }

    @Test
    fun delayedBoundedRestorationCanFollowNavigationAndRevealOnlyTheCurrentTool() = runTest(dispatcher) {
        val repository = FakeRepository().apply { latestResultsGate = CompletableDeferred() }
        val oldWheel = repository.seed(wheel("restore-wheel"))
        val coin = repository.seed(DrawResult(DrawRequest("restore-coin", ToolType.COIN),
            values = listOf(1), displayText = "反面"))
        val model = createViewModel(repository, CountingRandomSource())
        runCurrent()
        model.navigate(Destination.COIN)
        requireNotNull(repository.latestResultsGate).complete(Unit)
        advanceUntilIdle()
        assertEquals(Destination.COIN, model.state.value.destination)
        assertEquals(coin.result, model.state.value.result)
        model.navigate(Destination.WHEEL)
        assertEquals(oldWheel.result, model.state.value.result)
        assertEquals(0, repository.legacyHistorySubscriptions)
    }

    @Test
    fun newDrawDoesNotDiscardOtherToolsFromADelayedStartupRestoration() = runTest(dispatcher) {
        val repository = FakeRepository().apply { latestResultsGate = CompletableDeferred() }
        repository.seed(wheel("old-wheel"))
        val coin = repository.seed(DrawResult(DrawRequest("old-coin", ToolType.COIN), values = listOf(0), displayText = "正面"))
        val model = createViewModel(repository, CountingRandomSource())
        runCurrent()
        model.spin()
        runCurrent()
        val fresh = requireNotNull(model.state.value.result)
        assertNotEquals("old-wheel", fresh.request.id)
        requireNotNull(repository.latestResultsGate).complete(Unit)
        advanceUntilIdle()
        assertEquals(fresh, model.state.value.result)
        model.navigate(Destination.COIN)
        assertEquals(coin.result, model.state.value.result)
    }

    @Test
    fun failedLatestResultRecoveryRetainsAnActionableErrorUntilExplicitRetry() = runTest(dispatcher) {
        val repository = FakeRepository().apply { failLatestResultsOnce = true }
        val coin = repository.seed(DrawResult(DrawRequest("recover-coin", ToolType.COIN), values = listOf(1), displayText = "反面"))
        val model = createViewModel(repository, CountingRandomSource())
        advanceUntilIdle()
        assertEquals(1, model.state.value.history.size)
        assertNotNull(model.state.value.resultRestoreError)
        model.navigate(Destination.COIN)
        assertNull(model.state.value.error)
        assertNotNull(model.state.value.resultRestoreError)
        model.retryResultRestoration()
        advanceUntilIdle()
        assertEquals(coin.result, model.state.value.result)
        assertNull(model.state.value.resultRestoreError)
        assertEquals(2, repository.latestResultsCalls)
        assertEquals(1, repository.history.value.size)
    }

    private fun createViewModel(
        repository: DecisionRepository,
        random: RandomSource,
        reduceMotion: Boolean = true,
        savedState: SavedStateHandle = SavedStateHandle(),
        initialDestination: Destination = Destination.WHEEL,
        saveDestination: (Destination) -> Unit = {},
    ): AppViewModel = AppViewModel(
        repository = repository,
        engine = DrawEngine(random),
        savedState = savedState,
        initialReduceMotion = reduceMotion,
        initialDestination = initialDestination,
        saveDestinationPreference = saveDestination,
    ).also { store.put("test-view-model", it) }

    private fun wheel(id: String, selectedIndex: Int = 0): DrawResult {
        val items = listOf(ChoiceItem("food", "食堂"), ChoiceItem("noodles", "面馆"))
        return DrawResult(
            request = DrawRequest(id, ToolType.WHEEL, items, createdAtMillis = 100),
            selectedItemId = items[selectedIndex].id,
            selectedIndex = selectedIndex,
            displayText = items[selectedIndex].label,
        )
    }

    private class CountingRandomSource : RandomSource {
        var calls: Int = 0
            private set

        override fun nextInt(bound: Int): Int {
            require(bound > 0)
            calls += 1
            return 0
        }
    }

    private class FakeRepository : DecisionRepository {
        private val draft = MutableStateFlow(DraftState(
            revision = 1,
            items = listOf(ChoiceItem("food", "食堂"), ChoiceItem("noodles", "面馆")),
        ))
        val history = MutableStateFlow<List<StoredDraw>>(emptyList())
        val configuration = MutableStateFlow(ToolConfiguration())
        val attemptedResults = mutableListOf<DrawResult>()
        var legacyHistorySubscriptions = 0
        var latestResultsCalls = 0
        var failLatestResultsOnce = false
        var latestResultsGate: CompletableDeferred<Unit>? = null
        var commitGate: CompletableDeferred<Unit>? = null
        var initialHistoryGate: CompletableDeferred<Unit>? = null
        var nextDraftEmissionBeforeReturn: DraftState? = null
        var draftSaveReturnGate: CompletableDeferred<Unit>? = null
        var nextConfigurationEmissionBeforeReturn: ToolConfiguration? = null
        var configurationSaveReturnGate: CompletableDeferred<Unit>? = null
        var failBeforeCommitOnce = false
        var failAfterCommitOnce = false
        var failConfigurationSaveOnce = false
        var configurationSaveCalls = 0
        var gatedFindId: String? = null
        var findGate: CompletableDeferred<Unit>? = null
        var failFindIdOnce: String? = null
        val findCalls = mutableListOf<String>()
        var clearCalls = 0
        private var sequence = 0L

        override fun observeDraft(): Flow<DraftState> = draft
        override fun observeHistory(): Flow<List<StoredDraw>> = flow {
            legacyHistorySubscriptions++
            initialHistoryGate?.await()
            emitAll(history)
        }
        override fun observeToolConfiguration(): Flow<ToolConfiguration> = configuration
        override fun observeHistoryOverview(): Flow<HistoryOverview> = flow {
            initialHistoryGate?.await()
            emitAll(history.map(::fakeHistoryOverview))
        }
        override suspend fun historyPage(tool: ToolType?, cursor: HistoryCursor?, pageSize: Int): HistoryPage =
            fakeHistoryPage(history.value, tool, cursor, pageSize)
        override suspend fun latestResults(): List<StoredDraw> {
            latestResultsCalls++
            if (failLatestResultsOnce) { failLatestResultsOnce = false; throw IOException("Injected latest-result read failure") }
            val latest = history.value.sortedByDescending { it.sequence }.distinctBy { it.result.request.tool }
            latestResultsGate?.await()
            return latest
        }
        override fun observeTemplates(): Flow<List<DecisionTemplate>> = MutableStateFlow(emptyList())
        override suspend fun createTemplate(name: String, expectedDraftRevision: Long): TemplateDraftResult = error("Unused in these draw tests")
        override suspend fun updateTemplate(id: String, expectedRevision: Long, name: String, items: List<ChoiceItem>): DecisionTemplate = error("Unused in these draw tests")
        override suspend fun deleteTemplate(id: String, expectedRevision: Long) { error("Unused in these draw tests") }
        override suspend fun applyTemplate(id: String, expectedTemplateRevision: Long, expectedDraftRevision: Long): DraftState = error("Unused in these draw tests")
        override suspend fun updateTemplateFromDraft(expectedDraftRevision: Long): TemplateDraftResult = error("Unused in these draw tests")
        override suspend fun importExampleTemplates(): Int = error("Unused in these draw tests")

        override suspend fun saveDraft(expectedRevision: Long, items: List<ChoiceItem>): DraftState {
            if (draft.value.revision != expectedRevision) throw DraftConflictException()
            val saved = DraftState(expectedRevision + 1, items.toList())
            draft.value = saved
            nextDraftEmissionBeforeReturn?.let {
                draft.value = it
                nextDraftEmissionBeforeReturn = null
            }
            draftSaveReturnGate?.await()
            return saved
        }

        override suspend fun saveToolConfiguration(
            expectedRevision: Long,
            diceCount: Int,
            useCustomAnswers: Boolean,
            customAnswers: List<ChoiceItem>,
        ): ToolConfiguration {
            configurationSaveCalls += 1
            if (failConfigurationSaveOnce) {
                failConfigurationSaveOnce = false
                throw IOException("Injected configuration transaction rollback")
            }
            if (configuration.value.revision != expectedRevision) throw ToolConfigurationConflictException()
            val saved = ToolConfiguration(expectedRevision + 1, diceCount, useCustomAnswers, customAnswers.map { it.copy() })
            configuration.value = saved
            nextConfigurationEmissionBeforeReturn?.let {
                configuration.value = it
                nextConfigurationEmissionBeforeReturn = null
            }
            configurationSaveReturnGate?.await()
            return saved
        }

        override suspend fun commit(result: DrawResult): StoredDraw {
            attemptedResults += result
            commitGate?.await()
            if (failBeforeCommitOnce) {
                failBeforeCommitOnce = false
                throw IOException("Injected transaction rollback")
            }
            val stored = find(result.request.id) ?: seed(result)
            check(stored.result == result)
            if (failAfterCommitOnce) {
                failAfterCommitOnce = false
                throw IOException("Injected lost response after successful commit")
            }
            return stored
        }

        override suspend fun find(drawId: String): StoredDraw? {
            findCalls += drawId
            val found = history.value.firstOrNull { it.result.request.id == drawId }
            if (drawId == gatedFindId) findGate?.await()
            if (drawId == failFindIdOnce) {
                failFindIdOnce = null
                throw IOException("Injected initial restoration lookup failure")
            }
            return found
        }

        fun seed(result: DrawResult): StoredDraw = StoredDraw(++sequence, result).also {
            history.value = listOf(it) + history.value
        }

        override suspend fun clearHistory() {
            clearCalls += 1
            history.value = emptyList()
        }
    }
}
