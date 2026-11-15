package com.suixuan.app.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharedPreferencesSettingsRepositoryTest {
    private lateinit var preferences: SharedPreferences

    @Before fun resetIsolatedPreferences() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        preferences = context.getSharedPreferences("settings-repository-test", Context.MODE_PRIVATE)
        assertTrue(preferences.edit().clear().commit())
    }

    @Test fun completeSettingsRoundTripAcrossRepositoryInstances() {
        val expected = AppSettings(ThemeMode.DARK, reduceMotion = true,
            restoreLastTool = false, lastTool = "LETTER")
        assertTrue(SharedPreferencesSettingsRepository(preferences).write(expected))
        assertEquals(expected, SharedPreferencesSettingsRepository(preferences).read())
        assertEquals(setOf("theme_mode", "reduce_motion", "restore_last_tool", "last_tool"), preferences.all.keys)
    }

    @Test fun existingMotionAndLastToolValuesRemainCompatible() {
        assertTrue(preferences.edit().putBoolean("reduce_motion", true).putString("last_tool", "COIN").commit())
        assertEquals(AppSettings(reduceMotion = true, lastTool = "COIN"),
            SharedPreferencesSettingsRepository(preferences).read())
    }

    @Test fun invalidPreferenceTypesAndUnknownModesDoNotCrash() {
        assertTrue(preferences.edit().putInt("theme_mode", 42).putString("reduce_motion", "true")
            .putString("restore_last_tool", "false").putString("last_tool", "HISTORY").commit())
        assertEquals(AppSettings(), SharedPreferencesSettingsRepository(preferences).read())
    }

    @Test fun falseCommitIsReturnedAndApplyIsNeverUsed() {
        var commits = 0
        val failing = object : SharedPreferences by preferences {
            override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor by preferences.edit() {
                override fun commit(): Boolean { commits++; return false }
                override fun apply() { throw AssertionError("Settings writes must use commit") }
            }
        }
        assertFalse(SharedPreferencesSettingsRepository(failing).write(AppSettings(ThemeMode.DARK)))
        assertEquals(1, commits)
    }

    @Test fun readAccessFailurePropagatesForTheCoordinatorToReport() {
        val failing = object : SharedPreferences by preferences {
            override fun getAll(): MutableMap<String, *> = throw IOException("Injected settings read failure")
        }
        assertThrows(IOException::class.java) { SharedPreferencesSettingsRepository(failing).read() }
    }

    @Test fun writeAccessFailureIsNotReportedAsSuccess() {
        val failing = object : SharedPreferences by preferences {
            override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor by preferences.edit() {
                override fun commit(): Boolean = throw IOException("Injected settings commit failure")
            }
        }
        assertThrows(IOException::class.java) {
            SharedPreferencesSettingsRepository(failing).write(AppSettings(ThemeMode.LIGHT))
        }
    }
}
