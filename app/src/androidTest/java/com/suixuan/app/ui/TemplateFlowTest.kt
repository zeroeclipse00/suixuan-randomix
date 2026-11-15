package com.suixuan.app.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.KeyEvent
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suixuan.app.MainActivity
import com.suixuan.app.SuixuanApplication
import com.suixuan.app.domain.ChoiceItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TemplateFlowTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private val app: SuixuanApplication get() = ApplicationProvider.getApplicationContext()
    private val fixture = object : ExternalResource() {
        override fun before() {
            check(app.container.preferences.edit().clear().putBoolean("reduce_motion", true)
                .putString("last_tool", "WHEEL").commit())
            runBlocking {
                val repository = app.container.repository
                repository.observeTemplates().first().forEach { repository.deleteTemplate(it.id, it.revision) }
                repository.clearHistory()
                val draft = repository.observeDraft().first()
                repository.saveDraft(draft.revision,
                    listOf(ChoiceItem("template-ui-food", "食堂"), ChoiceItem("template-ui-noodles", "面馆")))
            }
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(fixture).around(compose)

    @Test fun createApplyDrawAndDeleteKeepAnIndependentHistoricalSourceSnapshot() {
        click("templatesButton")
        enabled("templateCreate")
        click("templateCreate")
        compose.onNodeWithTag("templateNameInput").performTextInput("午餐模板")
        click("templateSave")
        waitClosedForm()
        val template = runBlocking { app.container.repository.observeTemplates().first().single() }
        assertEquals(listOf("食堂", "面馆"), template.items.map { it.label })

        click("navWHEEL")
        compose.onNodeWithTag("wheelList").performScrollToNode(hasTestTag("candidateInput"))
        compose.onNodeWithTag("candidateInput").performTextInput("水饺")
        click("addCandidate")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("candidateInput").fetchSemanticsNodes().firstOrNull()
                ?.config?.get(SemanticsProperties.EditableText)?.text == ""
        }
        hideKeyboard()
        compose.waitForIdle()
        click("templatesButton")
        listClick("templateApply_${template.id}")
        click("templateConfirmApply")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription("转盘，共 2 个选项").fetchSemanticsNodes().isNotEmpty()
        }
        enabled("spinButton")
        click("spinButton")
        compose.waitUntil(10_000) {
            val text = compose.onAllNodesWithTag("drawResult").fetchSemanticsNodes().firstOrNull()
                ?.config?.get(SemanticsProperties.Text)?.firstOrNull()?.text
            text in listOf("食堂", "面馆")
        }
        val saved = runBlocking { app.container.repository.observeHistory().first().single() }
        assertNotNull(saved.result.request.sourceTemplate)
        assertEquals(template.id, saved.result.request.sourceTemplate?.id)
        assertEquals(1L, saved.result.request.sourceTemplate?.revision)

        click("templatesButton")
        listClick("templateDelete_${template.id}")
        click("templateConfirmDelete")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("templateConfirmDelete").fetchSemanticsNodes().isEmpty()
        }
        runBlocking {
            assertEquals(saved, app.container.repository.observeHistory().first().single())
            assertEquals(listOf("食堂", "面馆"), app.container.repository.observeDraft().first().items.map { it.label })
        }
    }

    @Test fun staleTemplateEditRetainsLocalTextUntilAnExplicitReloadAndCanThenSave() {
        val repository = app.container.repository
        val template = runBlocking {
            val draft = repository.observeDraft().first()
            repository.createTemplate("原模板", draft.revision).template
        }
        click("templatesButton")
        listClick("templateEdit_${template.id}")
        compose.onNodeWithTag("templateNameInput").performTextReplacement("我的未存修改")
        runBlocking { repository.updateTemplate(template.id, template.revision, "其他人保存的名称", template.items) }
        click("templateSave")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("templateFormError").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("templateNameInput").assertTextContains("我的未存修改")
        compose.onNodeWithTag("templateEditorList").performScrollToNode(hasTestTag("templateReload"))
        click("templateReload")
        click("templateConfirmReload")
        compose.onNodeWithTag("templateEditorList").performScrollToNode(hasTestTag("templateNameInput"))
        compose.onNodeWithTag("templateNameInput").assertTextContains("其他人保存的名称")
        compose.onNodeWithTag("templateNameInput").performTextReplacement("最终名称")
        click("templateSave")
        waitClosedForm()
        val finalTemplate = runBlocking { repository.observeTemplates().first().single() }
        assertEquals("最终名称", finalTemplate.name)
        assertEquals(3L, finalTemplate.revision)
    }

    @Test fun optionEditingOrderingAndRecreationPersistOnlyAfterSaveAndCancelDoesNotWrite() {
        val repository = app.container.repository
        val original = runBlocking {
            repository.createTemplate("选项编辑", repository.observeDraft().first().revision).template
        }
        click("templatesButton")
        listClick("templateEdit_${original.id}")
        compose.onNodeWithTag("templateEditorList").performScrollToNode(hasTestTag("templateItemInput0"))
        compose.onNodeWithTag("templateItemInput0").performTextReplacement("食堂新")
        compose.onNodeWithTag("templateItemInput0").assertTextContains("食堂新")
        hideKeyboard()
        editorClick("templateMoveDown0")
        compose.onNodeWithTag("templateEditorList").performScrollToNode(hasTestTag("templateItemInput0"))
        compose.onNodeWithTag("templateItemInput0").assertTextContains("面馆")
        compose.onNodeWithTag("templateEditorList").performScrollToNode(hasTestTag("templateItemInput1"))
        compose.onNodeWithTag("templateItemInput1").assertTextContains("食堂新")
        compose.onNodeWithTag("templateEditorList").performScrollToNode(hasTestTag("templateNewItemInput"))
        compose.onNodeWithTag("templateNewItemInput").performTextInput("水饺")
        hideKeyboard()
        editorClick("templateAddItem")
        hideKeyboard()
        editorClick("templateRemoveItem0")
        compose.onNodeWithTag("templateEditorList").performScrollToNode(hasTestTag("templateItemInput0"))
        compose.onNodeWithTag("templateItemInput0").assertTextContains("食堂新")
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("templateEditorList").performScrollToNode(hasTestTag("templateItemInput0"))
        compose.onNodeWithTag("templateItemInput0").assertTextContains("食堂新")
        compose.onNodeWithTag("templateEditorList").performScrollToNode(hasTestTag("templateItemInput1"))
        compose.onNodeWithTag("templateItemInput1").assertTextContains("水饺")
        click("templateSave")
        waitClosedForm()
        val saved = runBlocking { repository.observeTemplates().first().single() }
        assertEquals(listOf("食堂新", "水饺"), saved.items.map { it.label })
        assertEquals(original.items.first().id, saved.items.first().id)

        listClick("templateEdit_${original.id}")
        compose.onNodeWithTag("templateEditorList").performScrollToNode(hasTestTag("templateItemInput0"))
        compose.onNodeWithTag("templateItemInput0").performTextReplacement("不会保存")
        click("templateCancel")
        click("templateDiscardChanges")
        waitClosedForm()
        assertEquals(saved, runBlocking { repository.observeTemplates().first().single() })
    }

    private fun editorClick(tag: String) {
        compose.onNodeWithTag("templateEditorList").performScrollToNode(hasTestTag(tag))
        compose.onNodeWithTag(tag).assertIsDisplayed().performClick()
    }

    private fun click(tag: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(tag).performClick()
    }
    private fun listClick(tag: String) {
        compose.onNodeWithTag("templatesList").performScrollToNode(hasTestTag(tag))
        compose.onNodeWithTag(tag).performClick()
    }
    private fun enabled(tag: String) {
        compose.waitUntil(10_000) {
            val node = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull()
            node != null && !node.config.contains(SemanticsProperties.Disabled)
        }
    }
    private fun waitClosedForm() {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("templateNameInput").fetchSemanticsNodes().isEmpty() }
    }
    private fun hideKeyboard() {
        // The editor lives in a Dialog window; the Activity token cannot hide its IME.
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val info = automation.serviceInfo
        val oldFlags = info.flags
        info.flags = oldFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            if (automation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }) {
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                compose.waitUntil(5_000) {
                    automation.windows.none { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
                }
            }
        } finally {
            info.flags = oldFlags
            automation.serviceInfo = info
        }
        compose.waitForIdle()
    }
}
