// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.app.Application
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * Choice of the application's language: "system language" (default) or one of the translated languages ([TAGS]).
 *
 * - Android 13+ (API 33): the source of truth is the system's [LocaleManager] (also settable in
 *   Settings › App languages); the system recreates the screens itself. Nothing is saved here.
 * - Android 9–12 (API 28–32): the choice is saved in preferences and applied by wrapping
 *   the context ([wrap]) in [LocalizedActivity], [JusteSonApp] and EqService.
 */
object AppLanguage {
    private const val PREFS = "language"
    private const val KEY = "tag"

    /**
     * Translated languages, as BCP 47 tags (one per res/values-* folder, see D46). Order does not matter: the
     * picker sorts them by name. When a language has two variants, the most spoken one comes first: it is the
     * one a tag without a region gets ("pt" → "pt-BR").
     */
    val TAGS: List<String> = listOf(
        "fr", "en",
        // European Union (official languages)
        "bg", "cs", "da", "de", "el", "es", "et", "fi", "ga", "hr", "hu", "it", "lt", "lv", "mt", "nl", "pl",
        "pt-BR", "pt-PT", "ro", "sk", "sl", "sv",
        // Most spoken languages in the world
        "zh-CN", "hi", "ar", "bn", "ru", "id", "ur", "ja", "mr", "vi", "te", "tr", "ta",
    )

    /** A choice: empty [tag] = system language, otherwise a tag from [TAGS]. */
    data class Choice(val tag: String) {
        companion object {
            val SYSTEM = Choice("")

            /** "System language", then each translated language. */
            val entries: List<Choice> = listOf(SYSTEM) + TAGS.map(::Choice)

            /**
             * Choice matching a language tag ("fr", "en-GB", "pt_PT", ""…): exact tag first, otherwise the same
             * language (most spoken variant); unknown → system.
             */
            fun fromTag(tag: String?): Choice {
                val norm = tag?.trim()?.replace('_', '-')?.lowercase(Locale.ROOT).orEmpty()
                if (norm.isEmpty()) return SYSTEM
                TAGS.firstOrNull { it.lowercase(Locale.ROOT) == norm }?.let { return Choice(it) }
                // Old Indonesian code ("in") and tags with a script ("zh-Hans-CN").
                val lang = norm.substringBefore('-').let { if (it == "in") "id" else it }
                if (lang == "zh" && ("hant" in norm || norm.endsWith("-tw") || norm.endsWith("-hk") || norm.endsWith("-mo"))) return SYSTEM
                return TAGS.firstOrNull { it.substringBefore('-') == lang }?.let(::Choice) ?: SYSTEM
            }
        }
    }

    /** Name of a language written in that language ("Deutsch", "日本語"…), with an initial capital. */
    fun nativeName(tag: String): String {
        // The translated Chinese is Simplified Chinese: same name as in Android's language picker
        // (Java would give "中文 (简体中文)").
        if (tag == "zh-CN") return "中文（简体）"
        val locale = Locale.forLanguageTag(tag)
        val name = locale.getDisplayName(locale)
        return name.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
    }

    /** Currently applied choice. */
    fun current(context: Context): Choice = Choice.fromTag(currentTag(context))

    /** Tag applied to the app, or an empty string if the app follows the system language. */
    fun currentTag(context: Context): String =
        if (Build.VERSION.SDK_INT >= 33) {
            val list = context.getSystemService(LocaleManager::class.java).applicationLocales
            if (list.isEmpty) "" else list.get(0).toLanguageTag()
        } else {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
        }

    /** Applies the choice. API 33+: the system recreates the activities; API 28–32: up to the caller to restart them. */
    fun set(context: Context, choice: Choice) {
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                if (choice == Choice.SYSTEM) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(choice.tag)
        } else {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, choice.tag).apply()
        }
    }

    /** Wraps the context with the chosen language (API 28–32 only; unchanged on 33+ or with "system"). */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
        if (tag.isEmpty()) return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = android.content.res.Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }

    /**
     * After a change on API 28–32: cleanly restarts the home screen (cleared stack) then reopens Settings,
     * so that every screen is in the new language. On API 33+ the system takes care of it.
     */
    fun restartStack(activity: Activity) {
        if (Build.VERSION.SDK_INT >= 33) return
        val home = Intent(activity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
        val settings = Intent(activity, SettingsActivity::class.java)
        activity.startActivities(arrayOf(home, settings))
        activity.finish()
    }
}

/** Base class of every screen: applies the chosen language (API 28–32). */
open class LocalizedActivity : Activity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }
}

/** Application: also wraps the global context (strings read outside screens, service, notifications). */
class JusteSonApp : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }
}
