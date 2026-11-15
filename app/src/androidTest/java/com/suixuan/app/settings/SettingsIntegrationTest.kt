package com.suixuan.app.settings

import android.content.Context
import android.view.KeyEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.suixuan.app.MainActivity
import com.suixuan.app.SuixuanApplication
import com.suixuan.app.data.DraftState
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
class SettingsIntegrationTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private val app: SuixuanApplication
        get() = ApplicationProvider.getApplicationContext()
    private lateinit var originalHistory: List<StoredDraw>
    private lateinit var originalDraft: DraftState

    private val fixture = object : ExternalResource() {
        override fun before() {
            assertTrue(app.container.settings.write(AppSettings(
                themeMode = ThemeMode.SYSTEM, reduceMotion = false,
                restoreLastTool = true, lastTool = "WHEEL",
            )))
            runBlocking {
                val repository = app.container.repository
                repository.clearHistory()
                val draft = repository.observeDraft().first()
                originalDraft = repository.saveDraft(draft.revision,
                    listOf(ChoiceItem("settings-fixture-a", "食堂"), ChoiceItem("settings-fixture-b", "面馆")))
                repository.commit(DrawResult(DrawRequest("settings-existing-coin", ToolType.COIN),
                    values = listOf(0), displayText = "正面"))
                originalHistory = repository.observeHistory().first()
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(fixture).around(compose)

    @Test
    fun realSettingsPersistAcrossRecreationAndSystemBackReturnsToTheOriginalTool() {
        click("navCOIN")
        waitEnabled("coinDraw")
        waitToolResult("正面")
        compose.onNodeWithTag("toolResult").assertTextContains("正面")
        click("settingsButton")
        waitTag("themeSYSTEM")
        compose.onNodeWithTag("themeSYSTEM").assertIsSelected()
        click("themeDARK", scroll = true)
        click("reduceMotion", scroll = true)
        click("restoreLastTool", scroll = true)
        val expected = AppSettings(ThemeMode.DARK, reduceMotion = true,
            restoreLastTool = false, lastTool = "COIN")
        compose.runOnIdle { assertEquals(expected, app.container.settings.read()) }

        compose.activityRule.scenario.recreate()
        waitTag("themeDARK")
        compose.onNodeWithTag("themeDARK").assertIsSelected()
        compose.onNodeWithTag("reduceMotion").performScrollTo().assertIsOn()
        compose.onNodeWithTag("restoreLastTool").performScrollTo().assertIsOff()
        compose.runOnIdle { assertEquals(expected, app.container.settings.read()) }

        pressSystemBack()
        waitEnabled("coinDraw")
        compose.onNodeWithTag("navCOIN").assertIsSelected()
        compose.onNodeWithTag("toolResult").assertTextContains("正面")
        assertStorageUnchanged()
    }

    @Test
    fun unsavedWheelInputCanStayOrBeDiscardedBeforeSettingsAndTemplateNavigation() {
        click("navWHEEL")
        showWheelInput()
        assertInputText("")
        val firstInput = "尚未添加的选项"
        compose.onNodeWithTag("candidateInput").performScrollTo().performTextInput(firstInput)
        hideKeyboard()

        click("templatesButton")
        waitTag("keepEditing")
        click("keepEditing")
        compose.onNodeWithTag("candidateInput").performScrollTo()
        assertInputText(firstInput)

        click("settingsButton")
        waitTag("discardNavigation")
        click("discardNavigation")
        waitTag("themeSYSTEM")
        compose.onNodeWithTag("themeSYSTEM").assertIsSelected()
        compose.onNodeWithTag("candidateInput").assertDoesNotExist()
        assertStorageUnchanged()

        pressSystemBack()
        showWheelInput()
        assertInputText("")
        val secondInput = "第二次未添加的选项"
        compose.onNodeWithTag("candidateInput").performScrollTo().performTextInput(secondInput)
        hideKeyboard()
        click("settingsButton")
        waitTag("keepEditing")
        click("keepEditing")
        compose.onNodeWithTag("candidateInput").performScrollTo()
        assertInputText(secondInput)

        click("templatesButton")
        waitTag("discardNavigation")
        click("discardNavigation")
        waitTag("templatesList")
        compose.onNodeWithTag("templatesList").assertExists()
        compose.onNodeWithTag("themeSYSTEM").assertDoesNotExist()
        compose.onNodeWithTag("candidateInput").assertDoesNotExist()
        assertStorageUnchanged()
    }

    private fun click(tag: String, scroll: Boolean = false) {
        waitTag(tag)
        val node = compose.onNodeWithTag(tag)
        if (scroll) node.performScrollTo()
        node.performClick()
    }

    private fun waitTag(tag: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitEnabled(tag: String) {
        compose.waitUntil(10_000) {
            val node = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull()
            node != null && !node.config.contains(SemanticsProperties.Disabled)
        }
    }

    private fun pressSystemBack() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
    }

    private fun showWheelInput() {
        waitTag("wheelList")
        compose.onNodeWithTag("wheelList")
            .performScrollToNode(hasTestTag("candidateInput"))
        waitEnabled("candidateInput")
    }

    private fun assertInputText(expected: String) {
        val editable = compose.onNodeWithTag("candidateInput").fetchSemanticsNode()
            .config[SemanticsProperties.EditableText].text
        assertEquals(expected, editable)
    }

    private fun waitToolResult(text: String) {
        compose.waitUntil(10_000) {
            val node = compose.onAllNodesWithTag("toolResult").fetchSemanticsNodes().firstOrNull()
            node?.config?.get(SemanticsProperties.Text)?.any { it.text == text } == true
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

    private fun assertStorageUnchanged() = runBlocking {
        assertEquals(originalHistory, app.container.repository.observeHistory().first())
        assertEquals(originalDraft, app.container.repository.observeDraft().first())
    }
}
