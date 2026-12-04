package com.finday.app.core.update

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Mise en forme pure de l'historique des versions, testée hors appareil. */
object ChangelogText {

    /** Les changements d'un texte, un par ligne, sans lignes vides. */
    fun lines(text: String): List<String> =
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }

    /**
     * Date lue au format AAAA-MM-JJ et écrite dans la langue de l'interface
     * (« 4 décembre 2026 »). Une date illisible est rendue telle quelle.
     */
    fun date(iso: String, locale: Locale = Locale.getDefault()): String =
        runCatching { LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("d MMMM yyyy", locale)) }
            .getOrDefault(iso)
}
