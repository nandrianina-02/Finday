package com.finday.app.core.log

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Journal technique local (CDC 17) : événements et erreurs, jamais de
 * contenu de message, de numéro, de code OTP ni de réponse USSD. L'utilisateur
 * l'exporte lui-même pour contacter le support ; rien n'est envoyé.
 *
 * Les écritures partent sur un fil unique : [event] est appelé depuis le fil
 * principal (arrivée d'un appel, écran de recharge), où une entrée-sortie
 * disque bloquait l'interface sur les téléphones d'entrée de gamme (CDC 20).
 * Une file à un seul fil garde l'ordre des événements.
 */
object Journal {

    /** Taille d'un fichier avant rotation : courant et précédent tiennent ensemble dans 256 Ko. */
    private const val MAX = 128 * 1024

    /** Délai accordé à la file pour se vider avant un export ou l'arrêt sur plantage. */
    private const val ATTENTE_MS = 1_000L

    private lateinit var file: File
    private lateinit var precedent: File

    /** Taille connue du fichier courant (lue et écrite sur le seul fil d'écriture) : pas de requête disque par ligne. */
    private var taille = -1L

    @Volatile
    private var filEcriture: Thread? = null

    private val ecrivain: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "finday-journal").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
            filEcriture = this
        }
    }

    fun init(context: Context) {
        file = File(context.filesDir, "journal.txt")
        precedent = File(context.filesDir, "journal.1.txt")
        val avant = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            // Seule la pile est écrite : le message d'une exception peut
            // contenir une donnée de l'utilisateur.
            event("plantage", "${e.javaClass.name}\n" + e.stackTrace.take(25).joinToString("\n") { "  at $it" })
            // Le processus va s'arrêter : la ligne doit être sur le disque avant.
            vider()
            avant?.uncaughtException(t, e)
        }
    }

    /** Ne bloque pas : l'horodatage est pris à l'appel, l'écriture suit dans l'ordre des appels. */
    @Synchronized
    fun event(tag: String, detail: String = "") {
        if (!::file.isInitialized) return
        val h = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date())
        val ligne = "$h [$tag] $detail\n"
        runCatching { ecrivain.execute { ecrire(ligne) } }
    }

    fun error(tag: String, e: Throwable) = event(tag, e.javaClass.simpleName)

    /**
     * Rotation par renommage plutôt que par relecture : le fichier courant devient le
     * précédent et l'on repart à zéro. Même plage conservée qu'avant (128 à 256 Ko),
     * sans relire ni réécrire tout le journal.
     */
    private fun ecrire(ligne: String) {
        // Avant le premier déverrouillage, filesDir est inaccessible (CDC 19) : on perd la ligne, pas le processus.
        runCatching {
            if (taille < 0) taille = if (file.exists()) file.length() else 0L
            if (taille > MAX) {
                precedent.delete()
                if (!file.renameTo(precedent)) file.delete()
                taille = 0L
            }
            val octets = ligne.toByteArray(Charsets.UTF_8)
            file.appendBytes(octets)
            taille += octets.size
        }
    }

    /** Attend que les lignes en file soient écrites, sans dépasser [ATTENTE_MS]. */
    private fun vider() {
        // Depuis le fil d'écriture lui-même, attendre la file serait un interblocage.
        if (Thread.currentThread() === filEcriture) return
        runCatching { ecrivain.submit {}.get(ATTENTE_MS, TimeUnit.MILLISECONDS) }
    }

    /** Contenu exportable, précédé d'un en-tête sans donnée personnelle. */
    fun export(versionName: String): String {
        val entete = "Finday $versionName - Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) - ${Build.MANUFACTURER} ${Build.MODEL}\n\n"
        if (!::file.isInitialized) return entete
        vider()
        val contenu = runCatching {
            (if (precedent.exists()) precedent.readText() else "") + (if (file.exists()) file.readText() else "")
        }.getOrDefault("")
        return entete + contenu
    }

    fun clear() {
        if (!::file.isInitialized) return
        // Dans la file : une ligne demandée avant l'effacement ne réapparaît pas après.
        runCatching {
            ecrivain.execute {
                runCatching { file.delete() }
                runCatching { precedent.delete() }
                taille = 0L
            }
        }
    }
}
