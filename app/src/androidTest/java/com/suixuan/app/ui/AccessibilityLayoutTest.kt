package com.suixuan.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suixuan.app.data.DraftState
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.DrawRequest
import com.suixuan.app.domain.DrawResult
import com.suixuan.app.domain.ToolType
import com.suixuan.app.settings.AppSettings
import com.suixuan.app.ui.theme.SuixuanTheme
import com.suixuan.app.ui.tools.DiceScreen
import com.suixuan.app.ui.wheel.WheelScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Semantics/layout regressions; these do not claim actual TalkBack audio verification. */
@RunWith(AndroidJUnit4::class)
class AccessibilityLayoutTest {
    @get:Rule val compose = createComposeRule()

    private val item = ChoiceItem("accessible-wheel", "已保存的选择")
    private val result = DrawResult(
        DrawRequest("accessible-result", ToolType.WHEEL, listOf(item)),
        selectedItemId = item.id, selectedIndex = 0, displayText = item.label,
    )

    @Test fun wheelLiveRegionRevealsOnlyAfterSavingAndAnimationFinish() {
        var state by mutableStateOf(AppState(loading = false,
            draft = DraftState(items = listOf(item)), result = result, animating = true))
        compose.setContent {
            SuixuanTheme {
                WheelScreen(state, { false }, { _, _ -> false }, {}, {}, {}, {}, {})
            }
        }
        compose.onNodeWithTag("drawResult").performScrollTo().assertTextEquals("稍等片刻…")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.runOnIdle { state = state.copy(animating = false, busy = true) }
        compose.onNodeWithTag("drawResult").assertTextEquals("确认保存后再揭示")
        compose.runOnIdle { state = state.copy(busy = false, pendingSave = true) }
        compose.onNodeWithTag("drawResult").assertTextEquals("确认保存后再揭示")
        compose.runOnIdle { state = state.copy(pendingSave = false) }
        compose.onNodeWithTag("drawResult").assertTextEquals(item.label)
    }

    @Test fun shortLargeTextWheelBringsAnInitiallyUncomposedResultIntoView() {
        var state by mutableStateOf(AppState(loading = false,
            draft = DraftState(items = listOf(item)),
            settings = AppSettings(reduceMotion = true)))
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                SuixuanTheme {
                    Box(Modifier.requiredSize(320.dp, 400.dp)) {
                        WheelScreen(state, { false }, { _, _ -> false }, {}, {}, {}, {}, {})
                    }
                }
            }
        }
        compose.runOnIdle { state = state.copy(result = result) }
        // No test-side scrolling: successful revelation itself must expose the result.
        compose.onNodeWithTag("drawResult").assertIsDisplayed().assertTextEquals(item.label)
    }

    @Test fun narrowLargeTextDiceChoicesStayWholeReachableAndSelectable() {
        var state by mutableStateOf(AppState(loading = false, destination = Destination.DICE))
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                SuixuanTheme {
                    Box(Modifier.requiredSize(300.dp, 480.dp).testTag("accessibilityViewport")) {
                        DiceScreen(state, { count -> state = state.copy(toolConfig = state.toolConfig.copy(diceCount = count)) },
                            {}, {}, {})
                    }
                }
            }
        }
        (1..3).forEach { count ->
            compose.onNodeWithTag("diceCount$count").performScrollTo().assertIsDisplayed()
                .performClick().assertIsSelected()
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText("$count 个", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals("The quantity label must not be split across lines", 1, layouts.single().lineCount)
        }
        compose.runOnIdle { assertEquals(3, state.toolConfig.diceCount) }
    }
}
