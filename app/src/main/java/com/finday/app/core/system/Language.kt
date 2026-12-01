package com.finday.app.core.system

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * Langue de l'interface (CDC 15) : français, malgache, anglais ou langue du
 * système.
 *
 * Le choix est gardé dans des SharedPreferences ordinaires et non dans
 * DataStore : attachBaseContext doit le lire de façon synchrone, avant que
 * l'activité n'existe. À partir d'Android 13, la langue par application est
 * gérée par le système (LocaleManager) et peut aussi être changée dans les
 * paramètres d'Android : c'est alors elle qui fait foi.
 */
object Language {

    const val SYSTEM = ""
    val supported = listOf("fr", "mg", "en")

    private const val FICHIER = "langue"
    private const val CLE = "tag"

    private fun prefs(context: Context) = context.getSharedPreferences(FICHIER, Context.MODE_PRIVATE)

    /** Langue choisie : "" pour celle du système, sinon "fr", "mg" ou "en". */
    fun current(context: Context): String {
        if (Build.VERSION.SDK_INT >= 33) {
            val locales = runCatching { context.getSystemService(LocaleManager::class.java)?.applicationLocales }.getOrNull()
            if (locales != null) {
                return if (locales.isEmpty) SYSTEM else locales[0].language.takeIf { it in supported } ?: SYSTEM
            }
        }
        return prefs(context).getString(CLE, SYSTEM)?.takeIf { it.isEmpty() || it in supported } ?: SYSTEM
    }

    /**
     * Contexte de base de l'activité, à la langue choisie. La langue par
     * défaut de la JVM suit aussi : les jours et les mois formatés par
     * java.time (Dates) s'affichent dans la même langue que l'interface.
     */
    fun wrap(base: Context): Context {
        val tag = current(base)
        if (tag.isEmpty()) {
            // Retour à la langue du système : on rétablit aussi celle de la JVM,
            // qu'un choix précédent a pu modifier dans ce processus.
            val systeme = base.resources.configuration.locales[0]
            if (systeme != null) Locale.setDefault(systeme)
            return base
        }
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        // Depuis Android 13, le système applique déjà la langue de l'application.
        if (Build.VERSION.SDK_INT >= 33) return base
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(locale))
        return base.createConfigurationContext(config)
    }

    /**
     * Enregistre le choix et l'applique. Android 13 et suivants recréent
     * eux-mêmes les activités ; avant, on recrée l'activité courante.
     */
    fun apply(context: Context, tag: String) {
        val valeur = if (tag in supported) tag else SYSTEM
        prefs(context).edit().putString(CLE, valeur).commit()
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java)?.applicationLocales =
                if (valeur.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(valeur)
        } else {
            context.findActivity()?.recreate()
        }
    }

    private fun Context.findActivity(): Activity? {
        var c: Context? = this
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }
}
