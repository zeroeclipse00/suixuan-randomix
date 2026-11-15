package com.suixuan.app.settings

import android.content.SharedPreferences

class SharedPreferencesSettingsRepository(
    private val preferences: SharedPreferences,
) : SettingsRepository {
    override fun read(): AppSettings = decodeSettings(preferences.all)

    override fun write(settings: AppSettings): Boolean {
        val editor = preferences.edit()
        editor.putString("theme_mode", settings.themeMode.name)
        editor.putBoolean("reduce_motion", settings.reduceMotion)
        editor.putBoolean("restore_last_tool", settings.restoreLastTool)
        editor.putString("last_tool", validLastTool(settings.lastTool))
        return editor.commit()
    }
}
