package com.suixuan.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suixuan.app.MainActivity
import com.suixuan.app.SuixuanApplication
import com.suixuan.app.data.DecisionTemplate
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.DrawEngine
import com.suixuan.app.domain.DrawRequest
import com.suixuan.app.domain.RoundDrawRef
import com.suixuan.app.domain.ToolType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawRoundFlowTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private val app: SuixuanApplication get() = ApplicationProvider.getApplicationContext()
    private val repository get() = app.container.repository
    private val choices = (1..3).map { ChoiceItem("round-ui-$it", "小组 $it") }
    private lateinit var template: DecisionTemplate
    private val fixture = object : ExternalResource() {
        override fun before() {
            check(app.container.preferences.edit().clear().putBoolean("reduce_motion", true).commit())
            runBlocking {
                repository.clearHistory()
                repository.observeTemplates().first().forEach { repository.deleteTemplate(it.id, it.revision) }
                val draft = repository.observeDraft().first()
                val updated = repository.saveDraft(draft.revision, choices)
                template = repository.createTemplate("课堂发言顺序", updated.revision).template
            }
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(fixture).around(compose)

    @Test fun templateRoundExhaustsWithoutDuplicatesAndRequiresConfirmedRestart() {
        openRound()
        repeat(3) { index ->
            click("roundDraw")
            progress(index + 1)
            if (index == 0) {
                compose.activityRule.scenario.recreate()
                progress(1)
            }
        }
        compose.onNodeWithTag("roundDraw").assertIsNotEnabled()
        val exhausted = runBlocking { requireNotNull(repository.observeRound().first()) }
        assertEquals(choices.map { it.id }.toSet(), exhausted.pickedIds.toSet())
        assertEquals(3, exhausted.pickedIds.size)
        val records = runBlocking { repository.historyPage().records }
        assertEquals(listOf(3, 2, 1), records.map { it.result.request.round?.drawNumber })
        assertEquals(template.items, runBlocking { repository.observeTemplates().first().single().items })

        compose.onNodeWithTag("roundList").performScrollToNode(hasTestTag("roundRestart"))
        click("roundRestart")
        click("roundCancelRestart")
        assertEquals(exhausted.id, runBlocking { repository.observeRound().first()?.id })
        click("roundRestart")
        click("roundConfirmRestart")
        compose.onNodeWithTag("roundList").performScrollToNode(hasTestTag("roundProgress"))
        progress(0)
        val restarted = runBlocking { requireNotNull(repository.observeRound().first()) }
        assertNotEquals(exhausted.id, restarted.id)
        assertEquals(choices, restarted.remaining)
        assertEquals(3, runBlocking { repository.historyPage().filteredCount })
    }

    @Test fun staleRestartConfirmationCannotDiscardNewRoundProgress() {
        openRound()
        compose.onNodeWithTag("roundList").performScrollToNode(hasTestTag("roundRestart"))
        click("roundRestart")
        val committed = runBlocking {
            val current = requireNotNull(repository.observeRound().first())
            val result = DrawEngine { 0 }.generate(DrawRequest("round-during-confirm", ToolType.WHEEL,
                current.remaining, sourceTemplate = current.source, round = RoundDrawRef(current.id, 1)))
            repository.commitRoundDraw(current.id, current.revision, result)
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("roundConfirmRestart").fetchSemanticsNodes().firstOrNull()
                ?.config?.contains(SemanticsProperties.Disabled) == true
        }
        compose.onNodeWithTag("roundConfirmRestart").assertIsNotEnabled()
        click("roundCancelRestart")
        assertEquals(committed, runBlocking { repository.observeRound().first() })
    }

    private fun openRound() {
        click("templatesButton")
        compose.onNodeWithTag("templatesList").performScrollToNode(hasTestTag("templateDetails_${template.id}"))
        click("templateDetails_${template.id}")
        click("templateStartRound_${template.id}")
        compose.waitUntil(10_000) { exists("roundList") || exists("roundConfirmReplace") }
        if (exists("roundConfirmReplace")) click("roundConfirmReplace")
        progress(0)
    }

    private fun exists(tag: String): Boolean =
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun click(tag: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull()
                ?.config?.contains(SemanticsProperties.Disabled) == false
        }
        compose.onNodeWithTag(tag).performClick()
    }

    private fun progress(picked: Int) {
        val text = "已抽 $picked / 3"
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("roundProgress").fetchSemanticsNodes().firstOrNull()
                ?.config?.get(SemanticsProperties.Text)
                ?.any { text in it.text } == true
        }
        compose.onNodeWithTag("roundProgress").assertTextContains("剩余 ${3 - picked} 项", substring = true)
    }
}
