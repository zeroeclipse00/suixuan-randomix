package com.suixuan.app.settings

enum class ThemeMode {
    SYSTEM, LIGHT, DARK;

    fun usesDarkColors(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        fun fromStoredValue(value: String?): ThemeMode = entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val reduceMotion: Boolean = false,
    val restoreLastTool: Boolean = true,
    val lastTool: String = "WHEEL",
)

internal fun validLastTool(value: String?): String =
    value?.takeIf { it in setOf("WHEEL", "COIN", "DICE", "MAGIC", "LETTER") } ?: "WHEEL"

/** Decode one preference snapshot, including values stored by the earlier app. */
internal fun decodeSettings(values: Map<String, *>): AppSettings = AppSettings(
    themeMode = ThemeMode.fromStoredValue(values["theme_mode"] as? String),
    reduceMotion = values["reduce_motion"] as? Boolean ?: false,
    restoreLastTool = values["restore_last_tool"] as? Boolean ?: true,
    lastTool = validLastTool(values["last_tool"] as? String),
)
