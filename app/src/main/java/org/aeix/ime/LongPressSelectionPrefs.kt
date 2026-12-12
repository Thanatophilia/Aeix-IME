package org.aeix.ime

import android.content.Context

internal object LongPressSelectionPrefs {
    const val MIN_SENSITIVITY_TENTHS = 10
    const val MAX_SENSITIVITY_TENTHS = 25
    const val DEFAULT_SENSITIVITY_TENTHS = 17

    private const val FILE = "input-settings"
    private const val SENSITIVITY_KEY = "long_press_selection_sensitivity_tenths"

    fun getSensitivityTenths(context: Context): Int = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        .getInt(SENSITIVITY_KEY, DEFAULT_SENSITIVITY_TENTHS)
        .coerceIn(MIN_SENSITIVITY_TENTHS, MAX_SENSITIVITY_TENTHS)

    fun switchThresholdFraction(context: Context): Float =
        .5f / (getSensitivityTenths(context) / 10f)

    fun setSensitivityTenths(context: Context, value: Int) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putInt(SENSITIVITY_KEY, value.coerceIn(MIN_SENSITIVITY_TENTHS, MAX_SENSITIVITY_TENTHS))
            .apply()
    }
}
