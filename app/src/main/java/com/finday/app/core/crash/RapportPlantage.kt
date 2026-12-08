package com.finday.app.core.crash

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Fabrication d'un rapport de plantage (FINDAY.md 11) : la partie pure, sans Android,
 * pour tester la règle essentielle. Le rapport ne contient que des noms de classes et
 * des lignes de pile. Le message d'une exception n'y entre jamais : il peut porter un
 * texte, un numéro ou un code saisi par l'utilisateur (CDC 17).
 */
object RapportPlantage {
    /** Taille maximale de la trace acceptée par le serveur, en caractères (ASCII seulement). */
    const val TRACE_MAX = 16 * 1024
    private const val PROFONDEUR_MAX = 8
    private const val LIGNES_PAR_EXCEPTION = 60
    private const val APPAREIL_MAX = 100

    /**
     * Noms de classes et lignes de pile de l'exception et de ses causes, jamais leur message.
     * Tronquée à [TRACE_MAX] ; tout caractère hors ASCII imprimable devient « ? ».
     */
    fun trace(e: Throwable): String {
        val vus = HashSet<Throwable>()
        val sortie = StringBuilder()
        var courante: Throwable? = e
        var rang = 0
        while (courante != null && vus.add(courante) && rang < PROFONDEUR_MAX) {
            if (rang > 0) sortie.append("Caused by: ")
            sortie.append(courante.javaClass.name).append('\n')
            for (ligne in courante.stackTrace.take(LIGNES_PAR_EXCEPTION)) sortie.append("  at ").append(ligne.toString()).append('\n')
            courante = courante.cause
            rang++
        }
        return nettoyer(sortie.toString()).take(TRACE_MAX).trimEnd('\n').ifEmpty { "?" }
    }

    private fun nettoyer(texte: String): String =
        buildString(texte.length) { for (c in texte) append(if (c == '\n' || c.code in 32..126) c else '?') }

    /** Corps JSON du dépôt (champs du schéma du serveur, ni compte, ni numéro, ni texte). */
    fun json(id: String, date: Long, versionCode: Int, versionNom: String, appareil: String, android: Int, trace: String): String =
        buildJsonObject {
            put("id", id)
            put("date", date)
            put("versionCode", versionCode)
            put("versionNom", versionNom.take(40).ifEmpty { "?" })
            put("appareil", appareil.take(APPAREIL_MAX).ifBlank { "?" })
            put("android", android)
            put("trace", trace.take(TRACE_MAX).ifEmpty { "?" })
        }.toString()

    /**
     * Que faire du fichier après la réponse du serveur : l'effacer une fois accepté (2xx), ou
     * refusé pour de bon (400 : le serveur n'en voudra jamais). Sur 404 (route pas encore en
     * ligne), 429 (limite horaire) ou 5xx, le rapport est gardé pour le lancement suivant.
     */
    fun effacerApres(codeHttp: Int): Boolean = codeHttp in 200..299 || codeHttp == 400
}
