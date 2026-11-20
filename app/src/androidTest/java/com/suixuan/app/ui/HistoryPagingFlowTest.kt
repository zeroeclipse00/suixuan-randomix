package com.suixuan.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suixuan.app.MainActivity
import com.suixuan.app.SuixuanApplication
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.DrawEngine
import com.suixuan.app.domain.DrawRequest
import com.suixuan.app.domain.RandomSource
import com.suixuan.app.domain.TemplateRef
import com.suixuan.app.domain.ToolType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryPagingFlowTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private val app: SuixuanApplication get() = ApplicationProvider.getApplicationContext()
    private val total = 125
    private val pageSize = 30

    // Populate more than four pages before the Activity restores any result cache
    // or starts observing the overview. Identical timestamps exercise sequence ordering.
    private val fixture = object : ExternalResource() {
        override fun before() {
            check(app.container.preferences.edit().clear()
                .putBoolean("reduce_motion", true).putString("last_tool", "WHEEL").commit())
            runBlocking {
                val repository = app.container.repository
                repository.clearHistory()
                val draft = repository.observeDraft().first()
                repository.saveDraft(draft.revision, listOf(ChoiceItem("paging-draft", "保留的草稿")))
                repeat(total) { index ->
                    val tool = when (index % 3) {
                        0 -> ToolType.WHEEL
                        1 -> ToolType.COIN
                        else -> ToolType.LETTER
                    }
                    val request = DrawRequest(
                        id = drawId(index), tool = tool,
                        items = if (tool == ToolType.WHEEL) listOf(ChoiceItem("paging-option-$index", "历史选项$index")) else emptyList(),
                        createdAtMillis = 1_700_000_000_000L,
                        sourceTemplate = if (tool == ToolType.WHEEL) TemplateRef("paging-source", 7L, "历史来源模板") else null,
                    )
                    repository.commit(DrawEngine(RandomSource { bound -> index % bound }).generate(request))
                }
            }
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(fixture).around(compose)

    @Test
    fun morePagesRetainTheNewestRowsAndReachEachOlderBoundaryWithoutDuplicates() {
        openHistory()
        waitLoaded(pageSize, total)
        record(124).assertExists()
        record(95).assertExists()

        listOf(60, 90, 120, 125).forEach { expected ->
            loadMore(expected, total)
            // Each new batch must extend the original snapshot, not replace it or append it again.
            record(total - expected).assertExists()
            record(124).assertExists()
            compose.onAllNodesWithTag("historyItem_${drawId(124)}").assertCountEquals(1)
        }
        scrollTo("historyEnd")
        compose.onNodeWithTag("historyEnd").assertTextEquals("已经到底了")
        compose.onNodeWithTag("historyLoadMore").assertDoesNotExist()
        assertEquals(total, runBlocking { app.container.repository.observeHistory().first().size })
    }

    @Test
    fun switchingTheDatabaseFilterResetsThePageAndPreservesTheOriginalSnapshotDetails() {
        openHistory()
        waitLoaded(pageSize, total)
        loadMore(60, total)
        filter(ToolType.WHEEL)
        waitLoaded(pageSize, 42)
        compose.onNodeWithTag("historyFilterWHEEL").assertIsSelected()
        record(123).performClick()
        compose.onNodeWithText("当时的选项", substring = true).assertTextContains("历史选项123", substring = true)
        compose.onNodeWithText("来源模板：历史来源模板", substring = true)
            .assertTextContains("当时版本：7", substring = true)
        click("historyCloseDetails")
        loadMore(42, 42)
        record(0).assertExists()

        filter(ToolType.COIN)
        waitLoaded(pageSize, 42)
        compose.onNodeWithTag("historyFilterCOIN").assertIsSelected()
        record(124).assertExists()
        // There are no magic-ball records anywhere in the database, not merely in the first page.
        filter(ToolType.MAGIC_BALL)
        waitLoaded(0, 0)
        compose.onNodeWithText("$total 条已保存记录").assertExists()
        scrollTo("historyEmpty")
        compose.onNodeWithTag("historyEmpty").assertTextEquals("这类工具还没有记录。")
        assertEquals(total, runBlocking { app.container.repository.observeHistory().first().size })
    }

    @Test
    fun clearingAnEmptyFilterStillClearsAllToolsAndOldRowsDoNotReturnAfterRecreation() {
        openHistory()
        waitLoaded(pageSize, total)
        loadMore(60, total)
        filter(ToolType.MAGIC_BALL)
        waitLoaded(0, 0)
        scrollTo("historyClear")
        click("historyClear")
        compose.onNodeWithText("包含当前筛选以外的记录。", substring = true).assertExists()
        click("historyConfirmClear")
        waitTotal(0)
        waitLoaded(0, 0)
        compose.onNodeWithText("0 条已保存记录").assertExists()
        assertTrue(runBlocking { app.container.repository.observeHistory().first().isEmpty() })
        assertEquals(listOf("保留的草稿"), runBlocking { app.container.repository.observeDraft().first().items.map { it.label } })

        click("navCOIN")
        click("historyButton")
        waitLoaded(0, 0)
        compose.activityRule.scenario.recreate()
        waitLoaded(0, 0)
        compose.onNodeWithText("0 条已保存记录").assertExists()
        scrollTo("historyEmpty")
        compose.onNodeWithTag("historyEmpty").assertTextEquals("还没有记录。完成一次选择后，它会出现在这里。")
        compose.onNodeWithTag("historyLoadMore").assertDoesNotExist()
        assertTrue(runBlocking { app.container.repository.observeHistory().first().isEmpty() })
    }

    @Test
    fun recreationKeepsSixtyLoadedRowsAndTheCursorContinuesWithTheNextOlderPage() {
        openHistory()
        waitLoaded(pageSize, total)
        loadMore(60, total)
        val before = runBlocking { app.container.repository.observeHistory().first() }
        assertEquals(total, before.size)

        compose.activityRule.scenario.recreate()
        waitLoaded(60, total)
        scrollTo("historyFilterAll")
        compose.onNodeWithTag("historyFilterAll").assertIsSelected()
        record(124).assertExists()
        record(65).assertExists()
        // A visible continuation and the 90-row boundary distinguish preserving
        // the old cursor from restarting page one or appending page two again.
        scrollTo("historyLoadMore")
        compose.onNodeWithTag("historyLoadMore").assertExists()
        loadMore(90, total)
        record(35).assertExists()
        record(124).assertExists()
        compose.onAllNodesWithTag("historyItem_${drawId(124)}").assertCountEquals(1)
        assertEquals(before, runBlocking { app.container.repository.observeHistory().first() })
    }

    @Test
    fun backgroundAndResumeKeepTheLoadedWheelFilterAndItsHistoricalSourceSnapshot() {
        openHistory()
        waitLoaded(pageSize, total)
        filter(ToolType.WHEEL)
        waitLoaded(pageSize, 42)
        loadMore(42, 42)
        val before = runBlocking { app.container.repository.observeHistory().first() }
        assertEquals(total, before.size)

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitLoaded(42, 42)
        waitTotal(total)
        scrollTo("historyFilterWHEEL")
        compose.onNodeWithTag("historyFilterWHEEL").assertIsSelected()
        record(0).assertExists()
        record(123).performClick()
        compose.onNodeWithText("当时的选项", substring = true).assertTextContains("历史选项123", substring = true)
        compose.onNodeWithText("来源模板：历史来源模板", substring = true)
            .assertTextContains("当时版本：7", substring = true)
        click("historyCloseDetails")
        assertEquals(before, runBlocking { app.container.repository.observeHistory().first() })
    }

    private fun drawId(index: Int) = "history-paging-$index"

    private fun openHistory() {
        click("historyButton")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("historyList").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun filter(tool: ToolType?) {
        val tag = if (tool == null) "historyFilterAll" else "historyFilter${tool.name}"
        scrollTo(tag)
        // Filter chips live in a horizontally scrollable row inside the history list.
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun loadMore(expectedLoaded: Int, filteredCount: Int) {
        scrollTo("historyLoadMore")
        waitEnabled("historyLoadMore")
        click("historyLoadMore")
        waitLoaded(expectedLoaded, filteredCount)
    }

    private fun waitLoaded(loaded: Int, filtered: Int) {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("historyList").fetchSemanticsNodes().isNotEmpty() }
        scrollTo("historyLoadedCount")
        val expected = "已加载 $loaded / $filtered 条"
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("historyLoadedCount").fetchSemanticsNodes().firstOrNull()
                ?.config?.get(SemanticsProperties.Text)?.firstOrNull()?.text == expected &&
                compose.onAllNodesWithTag("historyLoading").fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodesWithTag("historyLoadingMore").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithTag("historyLoadedCount").assertTextEquals(expected)
    }

    private fun waitTotal(total: Int) {
        scrollTo("historyTotalCount")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("historyTotalCount").fetchSemanticsNodes().firstOrNull()
                ?.config?.get(SemanticsProperties.Text)?.firstOrNull()?.text == "$total 条已保存记录"
        }
    }

    private fun record(index: Int): androidx.compose.ui.test.SemanticsNodeInteraction {
        val tag = "historyItem_${drawId(index)}"
        scrollTo(tag)
        return compose.onNodeWithTag(tag)
    }

    private fun scrollTo(tag: String) {
        compose.onNodeWithTag("historyList").performScrollToNode(hasTestTag(tag))
    }

    private fun click(tag: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(tag).performClick()
    }

    private fun waitEnabled(tag: String) {
        compose.waitUntil(10_000) {
            val node = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull()
            node != null && !node.config.contains(SemanticsProperties.Disabled)
        }
    }
}
