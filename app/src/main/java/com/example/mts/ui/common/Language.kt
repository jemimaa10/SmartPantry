package com.example.mts.ui.common

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

/** The languages the app can be switched to from the profile menu. */
enum class AppLanguage(val tag: String) {
    SYSTEM(""),
    INDONESIAN("id"),
    ENGLISH("en"),
}

/** The language picked in the app; SYSTEM when it follows the phone. */
fun chosenLanguage(): AppLanguage {
    val picked = runCatching { AppCompatDelegate.getApplicationLocales()[0]?.language }.getOrNull()
    return AppLanguage.entries.firstOrNull { it.tag.isNotEmpty() && it.tag == picked } ?: AppLanguage.SYSTEM
}

/**
 * Switches the app language. AppCompat stores the choice, recreates the screen
 * and, on Android 13+, keeps it in step with the system's per-app language page.
 */
fun chooseLanguage(language: AppLanguage) {
    AppCompatDelegate.setApplicationLocales(
        if (language == AppLanguage.SYSTEM) LocaleListCompat.getEmptyLocaleList()
        else LocaleListCompat.forLanguageTags(language.tag),
    )
}

/** The locale screens are shown in: the language picked in the app, else the phone's. */
fun uiLocale(): Locale =
    runCatching { AppCompatDelegate.getApplicationLocales()[0] }.getOrNull() ?: Locale.getDefault()

/** Strings fall back to Indonesian, so data is shown in English only when the screens are. */
fun isEnglishUi(): Boolean = uiLocale().language == "en"

/** An ingredient or category name in the app's language. Catalog English names are lower case. */
fun localName(nameId: String, nameEn: String): String =
    if (isEnglishUi()) nameEn.replaceFirstChar { it.titlecase(Locale.ENGLISH) } else nameId
