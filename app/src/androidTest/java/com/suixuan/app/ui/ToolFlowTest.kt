package com.suixuan.app.ui

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suixuan.app.MainActivity
import com.suixuan.app.SuixuanApplication
import com.suixuan.app.data.StoredDraw
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.DrawRequest
import com.suixuan.app.domain.DrawResult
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
class ToolFlowTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private val app: SuixuanApplication
        get() = ApplicationProvider.getApplicationContext()

    // The outer rule prepares Room and preferences before the Activity constructs
    // its ViewModel. Resetting storage in @Before would leave an already-restored
    // result cache and last-tool preference in the running Activity.
    private val fixture = object : ExternalResource() {
        override fun before() {
            assertTrue(app.container.preferences.edit()
                .putBoolean("reduce_motion", true)
                .putString("last_tool", Destination.WHEEL.name)
                .commit())
            runBlocking {
                val repository = app.container.repository
                repository.clearHistory()
                val draft = repository.observeDraft().first()
                repository.saveDraft(draft.revision,
                    listOf(ChoiceItem("flow-a", "食堂"), ChoiceItem("flow-b", "面馆")))
                val config = repository.observeToolConfiguration().first()
                repository.saveToolConfiguration(config.revision, 1, false, emptyList())
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(fixture).around(compose)

    @Test
    fun coinThreeDiceAndLetterKeepTheirOwnPersistedResultsWhenSwitchingTools() {
        click("navCOIN")
        waitEnabled("coinDraw")
        compose.onNodeWithTag("toolResult").assertTextEquals("等你抛一次")
        click("coinDraw")
        val coinText = waitForResult { it == "正面" || it == "反面" }
        val coin = history().single()
        assertEquals(ToolType.COIN, coin.result.request.tool)
        assertEquals(coinText, coin.result.displayText)
        assertTrue(coin.result.values.single() in 0..1)

        click("navDICE")
        waitEnabled("diceDraw")
        compose.onNodeWithTag("toolResult").assertTextEquals("选好数量，掷出第一组点数")
        click("diceCount3", scroll = true)
        waitEnabled("diceDraw")
        compose.onNodeWithTag("diceCount3").assertIsSelected()
        click("diceDraw")
        val diceText = waitForResult { it.endsWith("（总和）") }
        val dice = history().single { it.result.request.tool == ToolType.DICE }
        assertEquals(3, dice.result.request.diceCount)
        assertEquals(3, dice.result.values.size)
        assertTrue(dice.result.values.all { it in 1..6 })
        assertEquals("${dice.result.values.joinToString(" + ")} = ${dice.result.values.sum()}（总和）", diceText)

        click("navCOIN")
        waitEnabled("coinDraw")
        compose.onNodeWithTag("toolResult").assertTextEquals(coinText)

        click("navWHEEL")
        click("modeLetter")
        waitEnabled("letterDraw")
        compose.onNodeWithTag("toolResult").assertTextEquals("等你抽取第一个字母")
        click("letterDraw")
        val letterText = waitForResult { it.length == 1 && it.single() in 'A'..'Z' }
        val letter = history().single { it.result.request.tool == ToolType.LETTER }
        assertEquals(letterText, letter.result.displayText)
        assertEquals(letterText.single() - 'A', letter.result.values.single())

        click("navDICE")
        waitEnabled("diceDraw")
        compose.onNodeWithTag("toolResult").assertTextEquals(diceText)
        assertEquals(setOf(ToolType.COIN, ToolType.DICE, ToolType.LETTER),
            history().map { it.result.request.tool }.toSet())
        assertEquals(3, history().size)
    }

    @Test
    fun emptyCustomAnswersCannotDrawAndOneAnswerIsPreservedInHistoryAfterEditing() {
        val answer = "只选这一句"
        val edited = "后来修改的答案"
        click("navMAGIC")
        waitEnabled("customAnswerMode")
        click("customAnswerMode", scroll = true)
        waitEnabled("customAnswerMode")
        compose.onNodeWithTag("customAnswerMode").assertIsOn()
        compose.onNodeWithTag("magicDraw").assertIsNotEnabled()
        assertTrue(history().isEmpty())

        compose.onNodeWithTag("answerInput").performScrollTo().performTextInput(answer)
        click("addAnswer", scroll = true)
        waitEnabled("magicDraw")
        hideKeyboard()
        click("magicDraw")
        assertEquals(answer, waitForResult { it == answer })
        val saved = history().single()
        assertEquals(ToolType.MAGIC_BALL, saved.result.request.tool)
        assertEquals(listOf(answer), saved.result.request.items.map { it.label })

        val answerId = runBlocking {
            app.container.repository.observeToolConfiguration().first().customAnswers.single().id
        }
        click("editAnswer_$answerId", scroll = true)
        compose.onNodeWithTag("editAnswerInput").performScrollTo().performTextReplacement(edited)
        click("saveAnswer")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("editAnswerInput").fetchSemanticsNodes().isEmpty()
        }
        hideKeyboard()
        click("historyButton")
        waitForHistoryCount(1)
        compose.onNodeWithText("1 条已保存记录").assertExists()
        click("historyFilterMAGIC_BALL", scroll = true)
        compose.onNodeWithTag("historyFilterMAGIC_BALL").assertIsSelected()
        compose.onNodeWithText(answer).performClick()
        compose.onNodeWithText("当时的答案池", substring = true)
            .assertTextContains(answer, substring = true)
        compose.onNodeWithText(edited).assertDoesNotExist()
        assertEquals(saved.result, history().single().result)
    }

    @Test
    fun historyFiltersTypesWithoutDeletingRecordsAndShowsTheOriginalDiceSnapshot() {
        val wheelItem = ChoiceItem("history-wheel-item", "历史专用候选")
        val diceText = "1 + 2 + 3 = 6"
        runBlocking {
            val repository = app.container.repository
            repository.commit(DrawResult(DrawRequest("flow-history-wheel", ToolType.WHEEL,
                items = listOf(wheelItem)), selectedItemId = wheelItem.id,
                selectedIndex = 0, displayText = wheelItem.label))
            repository.commit(DrawResult(DrawRequest("flow-history-coin", ToolType.COIN),
                values = listOf(0), displayText = "正面"))
            repository.commit(DrawResult(DrawRequest("flow-history-dice", ToolType.DICE, diceCount = 3),
                values = listOf(1, 2, 3), displayText = diceText))
            repository.commit(DrawResult(DrawRequest("flow-history-letter", ToolType.LETTER),
                values = listOf(25), displayText = "Z"))
        }
        click("historyButton")
        waitForHistoryCount(4)
        compose.onNodeWithText("4 条已保存记录").assertExists()

        click("historyFilterCOIN", scroll = true)
        compose.onNodeWithTag("historyFilterCOIN").assertIsSelected()
        compose.onNodeWithText("正面").assertExists()
        compose.onNodeWithText(diceText).assertDoesNotExist()
        compose.onNodeWithText("Z").assertDoesNotExist()

        click("historyFilterDICE", scroll = true)
        compose.onNodeWithText(diceText).performClick()
        compose.onNodeWithText("当时的骰子数量：3", substring = true)
            .assertTextContains("各骰点数：1、2、3", substring = true)
        compose.onNodeWithText("关闭").performClick()

        click("historyFilterLETTER", scroll = true)
        compose.onNodeWithText("Z").assertExists()
        compose.onNodeWithText(diceText).assertDoesNotExist()
        click("historyFilterMAGIC_BALL", scroll = true)
        compose.onNodeWithText("这类工具还没有记录。").assertExists()
        compose.onNodeWithText("4 条已保存记录").assertExists()
        assertEquals(4, history().size)
    }

    private fun click(tag: String, scroll: Boolean = false) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
        val node = compose.onNodeWithTag(tag)
        if (scroll) node.performScrollTo()
        node.performClick()
    }

    private fun waitEnabled(tag: String) {
        compose.waitUntil(10_000) {
            val node = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull()
            node != null && !node.config.contains(SemanticsProperties.Disabled)
        }
    }

    private fun waitForResult(matches: (String) -> Boolean): String {
        var text = ""
        compose.waitUntil(10_000) {
            val node = compose.onAllNodesWithTag("toolResult").fetchSemanticsNodes().firstOrNull()
            text = node?.config?.get(SemanticsProperties.Text)?.firstOrNull()?.text.orEmpty()
            matches(text)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("toolResult").assertIsDisplayed()
        return text
    }

    private fun history(): List<StoredDraw> = runBlocking {
        app.container.repository.observeHistory().first()
    }

    private fun waitForHistoryCount(count: Int) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("$count 条已保存记录").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun hideKeyboard() {
        compose.runOnIdle {
            val activity = compose.activity
            val input = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            input.hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
        }
        compose.waitForIdle()
    }
}
