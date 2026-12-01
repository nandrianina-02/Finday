package com.finday.app.core.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Formats de date de l'interface. Le fuseau et la langue sont passés en
 * paramètre pour que les tests ne dépendent pas de l'appareil.
 */
object Dates {

    private fun local(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone)

    /** Heure seule, « 14:05 ». */
    fun time(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        local(ms, zone).format(DateTimeFormatter.ofPattern("HH:mm"))

    /**
     * Horodatage d'une ligne de liste : l'heure aujourd'hui, « Hier », le jour
     * de la semaine dans les sept derniers jours, puis la date.
     */
    fun short(
        ms: Long,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
        yesterday: String = "Hier",
    ): String {
        val d = local(ms, zone).toLocalDate()
        val today = local(now, zone).toLocalDate()
        return when {
            d == today -> time(ms, zone)
            d == today.minusDays(1) -> yesterday
            d.isAfter(today.minusDays(7)) -> d.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
            d.year == today.year -> d.format(DateTimeFormatter.ofPattern("d MMM", locale))
            else -> d.format(DateTimeFormatter.ofPattern("dd/MM/yyyy", locale))
        }
    }

    /** Séparateur de journée dans une discussion (CDC 7). */
    fun day(
        ms: Long,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
        today: String = "Aujourd'hui",
        yesterday: String = "Hier",
    ): String {
        val d = local(ms, zone).toLocalDate()
        val t = local(now, zone).toLocalDate()
        return when {
            d == t -> today
            d == t.minusDays(1) -> yesterday
            d.year == t.year -> d.format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale)).replaceFirstChar { it.titlecase(locale) }
            else -> d.format(DateTimeFormatter.ofPattern("d MMMM yyyy", locale))
        }
    }

    /** Date et heure complètes, pour les détails d'un appel ou d'un message. */
    fun full(ms: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        local(ms, zone).format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", locale))
            .replaceFirstChar { it.titlecase(locale) }

    fun sameDay(a: Long, b: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean =
        local(a, zone).toLocalDate() == local(b, zone).toLocalDate()

    fun dayOf(ms: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate = local(ms, zone).toLocalDate()

    /** Durée d'appel : « 45 s », « 3 min 12 s », « 1 h 04 min ». */
    fun duration(seconds: Long): String {
        if (seconds < 60) return "$seconds s"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) "$h h ${"%02d".format(m)} min" else if (s == 0L) "$m min" else "$m min $s s"
    }

    /** Chronomètre d'appel en cours : « 03:12 » ou « 1:04:09 ». */
    fun chrono(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }
}
