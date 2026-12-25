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
 * Choice of the application's language: "system language" (default), French or English.
 *
 * - Android 13+ (API 33): the source of truth is the system's [LocaleManager] (also settable in
 *   Settings › App languages); the system recreates the screens itself. Nothing is saved here.
 * - Android 9–12 (API 28–32): the choice is saved in preferences and applied by wrapping
 *   the context ([wrap]) in [LocalizedActivity], [JusteSonApp] and EqService.
 */
object AppLanguage {
    private const val PREFS = "language"
    private const val KEY = "tag"

    /** The three choices. Empty [tag] = system language. */
    enum class Choice(val tag: String) {
        SYSTEM(""), FRENCH("fr"), ENGLISH("en");

        companion object {
            /** Choice matching a language tag ("fr", "en-GB", ""…); unknown → system. */
            fun fromTag(tag: String?): Choice {
                val lang = tag?.trim()?.substringBefore('-')?.substringBefore('_')?.lowercase(Locale.ROOT).orEmpty()
                return entries.firstOrNull { it.tag.isNotEmpty() && it.tag == lang } ?: SYSTEM
            }
        }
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
            // The application context was wrapped once, at process start: it is brought to the new language
            // too (default names such as « Profile 1 », number formats), otherwise it kept the old one until the
            // process restarted. The running service keeps its language until its next start.
            val locale = if (choice == Choice.SYSTEM) systemLocale() else Locale.forLanguageTag(choice.tag)
            Locale.setDefault(locale)
            val res = context.applicationContext.resources
            val config = android.content.res.Configuration(res.configuration)
            config.setLocale(locale)
            @Suppress("DEPRECATION")
            res.updateConfiguration(config, res.displayMetrics)
        }
    }

    /** Language of the phone, whatever the app applied to its own contexts. */
    private fun systemLocale(): Locale = android.content.res.Resources.getSystem().configuration.locales.get(0)

    /** Wraps the context with the chosen language (API 28–32 only; unchanged on 33+ or with "system"). */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
        // System language: the default locale (number formats) goes back to the phone's, after an earlier choice.
        if (tag.isEmpty()) { Locale.setDefault(systemLocale()); return base }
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
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        // Expert mode (D57): blue accent for the system controls, before any view is built.
        if (AppMode.expert(this)) theme.applyStyle(R.style.ThemeOverlay_Justeson_Expert, true)
        super.onCreate(savedInstanceState)
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }
}

/** Application: also wraps the global context (strings read outside screens, service, notifications). */
class JusteSonApp : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                // The screens (live preview, measurement) rely on the engine: running while one of them is shown (D74).
                if (visibleScreens++ == 0 && !io.github.mpastilles.justeson.eq.EqService.running) io.github.mpastilles.justeson.eq.EqService.start(activity)
            }
            override fun onActivityStopped(activity: Activity) {
                if (--visibleScreens == 0) io.github.mpastilles.justeson.eq.EqService.sleepSoon()
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: android.os.Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: android.os.Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    companion object {
        /** Number of the app's screens currently started (main thread). */
        var visibleScreens = 0
            private set
    }
}
