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
 * Choix de la langue de l'application : « langue du système » (défaut), français ou anglais.
 *
 * - Android 13+ (API 33) : la source de vérité est le [LocaleManager] du système (réglable aussi dans
 *   Paramètres › Langues de l'app) ; le système recrée lui-même les écrans. Rien n'est enregistré ici.
 * - Android 9–12 (API 28–32) : le choix est enregistré dans des préférences et appliqué en enveloppant
 *   le contexte ([wrap]) dans [LocalizedActivity], [JusteSonApp] et EqService.
 */
object AppLanguage {
    private const val PREFS = "language"
    private const val KEY = "tag"

    /** Les trois choix. [tag] vide = langue du système. */
    enum class Choice(val tag: String) {
        SYSTEM(""), FRENCH("fr"), ENGLISH("en");

        companion object {
            /** Choix correspondant à une étiquette de langue (« fr », « en-GB », « »…) ; inconnue → système. */
            fun fromTag(tag: String?): Choice {
                val lang = tag?.trim()?.substringBefore('-')?.substringBefore('_')?.lowercase(Locale.ROOT).orEmpty()
                return entries.firstOrNull { it.tag.isNotEmpty() && it.tag == lang } ?: SYSTEM
            }
        }
    }

    /** Choix actuellement appliqué. */
    fun current(context: Context): Choice = Choice.fromTag(currentTag(context))

    /** Étiquette appliquée à l'app, ou chaîne vide si l'app suit la langue du système. */
    fun currentTag(context: Context): String =
        if (Build.VERSION.SDK_INT >= 33) {
            val list = context.getSystemService(LocaleManager::class.java).applicationLocales
            if (list.isEmpty) "" else list.get(0).toLanguageTag()
        } else {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
        }

    /** Applique le choix. API 33+ : le système recrée les activités ; API 28–32 : à l'appelant de les relancer. */
    fun set(context: Context, choice: Choice) {
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                if (choice == Choice.SYSTEM) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(choice.tag)
        } else {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, choice.tag).apply()
        }
    }

    /** Enveloppe le contexte avec la langue choisie (API 28–32 seulement ; inchangé sur 33+ ou en « système »). */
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
     * Après un changement sur API 28–32 : relance proprement l'accueil (pile vidée) puis rouvre les Réglages,
     * pour que tous les écrans soient dans la nouvelle langue. Sur API 33+ le système s'en charge.
     */
    fun restartStack(activity: Activity) {
        if (Build.VERSION.SDK_INT >= 33) return
        val home = Intent(activity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
        val settings = Intent(activity, SettingsActivity::class.java)
        activity.startActivities(arrayOf(home, settings))
        activity.finish()
    }
}

/** Classe de base de tous les écrans : applique la langue choisie (API 28–32). */
open class LocalizedActivity : Activity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }
}

/** Application : enveloppe aussi le contexte global (chaînes lues hors écran, service, notifications). */
class JusteSonApp : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }
}
