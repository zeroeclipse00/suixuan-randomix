package com.suixuan.app.settings

interface SettingsRepository {
    /** Access failures propagate so the coordinator can show an actionable error. */
    fun read(): AppSettings

    /** True only when the complete settings snapshot was committed successfully. */
    fun write(settings: AppSettings): Boolean
}
