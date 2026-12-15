package com.example.mts.ui.common

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit

/** The themes the app can be switched to from the profile menu. */
enum class AppTheme(val nightMode: Int) {
    SYSTEM(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM),
    LIGHT(AppCompatDelegate.MODE_NIGHT_NO),
    DARK(AppCompatDelegate.MODE_NIGHT_YES),
}

private const val PREFS = "appearance"
private const val KEY_THEME = "theme"

/** The theme picked in the app; SYSTEM when it follows the phone. */
fun chosenTheme(context: Context): AppTheme {
    val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_THEME, null)
    return AppTheme.entries.firstOrNull { it.name == saved } ?: AppTheme.SYSTEM
}

/** Applies the saved theme; call once when the app starts, before any screen is shown. */
fun applySavedTheme(context: Context) {
    AppCompatDelegate.setDefaultNightMode(chosenTheme(context).nightMode)
}

/**
 * Switches light/dark mode and remembers it. AppCompat recreates the screen, and
 * Compose's isSystemInDarkTheme() and the values-night resources follow the choice.
 */
fun chooseTheme(context: Context, theme: AppTheme) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(KEY_THEME, theme.name) }
    AppCompatDelegate.setDefaultNightMode(theme.nightMode)
}
