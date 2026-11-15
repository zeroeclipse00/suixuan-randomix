package com.suixuan.app.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsParsingTest {
    @Test fun absentSettingsKeepSystemAppearanceAndLegacyLaunchBehavior() {
        assertEquals(AppSettings(), decodeSettings(emptyMap<String, Any>()))
    }

    @Test fun legacyMotionAndToolKeysAreReadWithoutNewFields() {
        assertEquals(AppSettings(reduceMotion = true, lastTool = "MAGIC"),
            decodeSettings(mapOf("reduce_motion" to true, "last_tool" to "MAGIC")))
    }

    @Test fun malformedStoredTypesAndValuesUseSafeDefaults() {
        assertEquals(AppSettings(), decodeSettings(mapOf(
            "theme_mode" to "UNKNOWN", "reduce_motion" to "true",
            "restore_last_tool" to 0, "last_tool" to "SETTINGS",
        )))
        assertEquals(AppSettings(), decodeSettings(mapOf("theme_mode" to true, "last_tool" to 2)))
    }

    @Test fun everyToolCanBeRestoredButNonToolRoutesCannot() {
        listOf("WHEEL", "COIN", "DICE", "MAGIC", "LETTER").forEach {
            assertEquals(it, decodeSettings(mapOf("last_tool" to it)).lastTool)
        }
        listOf("HISTORY", "TEMPLATES", "", "coin").forEach {
            assertEquals("WHEEL", decodeSettings(mapOf("last_tool" to it)).lastTool)
        }
    }

    @Test fun explicitAppearanceOverridesSystemAndSystemModeTracksIt() {
        assertTrue(ThemeMode.SYSTEM.usesDarkColors(true))
        assertFalse(ThemeMode.SYSTEM.usesDarkColors(false))
        assertTrue(ThemeMode.DARK.usesDarkColors(false))
        assertFalse(ThemeMode.LIGHT.usesDarkColors(true))
        assertEquals(ThemeMode.DARK, ThemeMode.fromStoredValue("DARK"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStoredValue(null))
    }
}
