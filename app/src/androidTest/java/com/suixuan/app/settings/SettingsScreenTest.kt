package com.suixuan.app.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suixuan.app.ui.settings.SettingsScreen
import com.suixuan.app.ui.theme.SuixuanTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun appearanceAndAccessibleSwitchesReflectTheirCallbacks() {
        compose.setContent {
            var settings by remember { mutableStateOf(AppSettings()) }
            SuixuanTheme(settings.themeMode) {
                SettingsScreen(settings, null,
                    onTheme = { settings = settings.copy(themeMode = it) },
                    onReduceMotion = { settings = settings.copy(reduceMotion = it) },
                    onRestoreLastTool = { settings = settings.copy(restoreLastTool = it) },
                    onRetryRead = {})
            }
        }
        compose.onNodeWithTag("themeSYSTEM").assertIsSelected()
        compose.onNodeWithTag("themeDARK").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("themeLIGHT").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("reduceMotion").performScrollTo().assertIsOff().performClick().assertIsOn()
        compose.onNodeWithTag("restoreLastTool").performScrollTo().assertIsOn().performClick().assertIsOff()
        compose.onNodeWithTag("appVersion").performScrollTo().assertIsDisplayed().assertTextContains("版本", substring = true)
    }

    @Test fun settingsReadErrorOffersAnExplicitRetry() {
        var retries = 0
        compose.setContent {
            SuixuanTheme {
                SettingsScreen(AppSettings(), "设置读取失败，请重试。", {}, {}, {}, { retries++ })
            }
        }
        compose.onNodeWithTag("retrySettings").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }
}
