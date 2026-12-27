package org.aeix.ime

internal enum class ThemeMode(val value: Int, val label: String) {
    SYSTEM(0, "跟随系统"), LIGHT(1, "浅色"), DARK(2, "深色");

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        fun fromValue(value: Int) = entries.firstOrNull { it.value == value } ?: SYSTEM
    }
}
