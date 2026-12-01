package com.finday.app.core.log

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Journal technique local (CDC 17) : événements et erreurs, jamais de
 * contenu de message, de numéro, de code OTP ni de réponse USSD. L'utilisateur
 * l'exporte lui-même pour contacter le support ; rien n'est envoyé.
 */
object Journal {

    private const val MAX = 256 * 1024
    private lateinit var file: File

    fun init(context: Context) {
        file = File(context.filesDir, "journal.txt")
        val avant = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            // Seule la pile est écrite : le message d'une exception peut
            // contenir une donnée de l'utilisateur.
            event("plantage", "${e.javaClass.name}\n" + e.stackTrace.take(25).joinToString("\n") { "  at $it" })
            avant?.uncaughtException(t, e)
        }
    }

    @Synchronized
    fun event(tag: String, detail: String = "") {
        if (!::file.isInitialized) return
        runCatching {
            if (file.length() > MAX) {
                val garde = file.readText().takeLast(MAX / 2)
                file.writeText(garde)
            }
            val h = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date())
            file.appendText("$h [$tag] $detail\n")
        }
    }

    fun error(tag: String, e: Throwable) = event(tag, e.javaClass.simpleName)

    /** Contenu exportable, précédé d'un en-tête sans donnée personnelle. */
    fun export(versionName: String): String {
        val entete = "Finday $versionName - Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) - ${Build.MANUFACTURER} ${Build.MODEL}\n\n"
        return entete + (if (::file.isInitialized && file.exists()) file.readText() else "")
    }

    fun clear() {
        if (::file.isInitialized) runCatching { file.delete() }
    }
}
