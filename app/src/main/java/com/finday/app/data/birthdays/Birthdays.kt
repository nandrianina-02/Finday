package com.finday.app.data.birthdays

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Date d'anniversaire telle que la stocke Android : « AAAA-MM-JJ », ou
 * « --MM-JJ » quand l'année n'est pas connue. Pure, sans dépendance Android,
 * pour être testée hors appareil.
 */
data class BirthDate(val month: Int, val day: Int, val year: Int? = null) {

    /** Valeur à écrire dans le fournisseur de contacts. */
    fun encode(): String =
        if (year != null) "%04d-%02d-%02d".format(year, month, day) else "--%02d-%02d".format(month, day)

    /**
     * Prochaine date d'anniversaire à partir d'aujourd'hui inclus. Un
     * 29 février est fêté le 28 les années non bissextiles.
     */
    fun next(today: LocalDate): LocalDate {
        fun cette(annee: Int): LocalDate {
            val jour = if (month == 2 && day == 29 && !java.time.Year.isLeap(annee.toLong())) 28 else day
            return LocalDate.of(annee, month, jour)
        }
        val cetteAnnee = cette(today.year)
        return if (cetteAnnee.isBefore(today)) cette(today.year + 1) else cetteAnnee
    }

    fun daysUntil(today: LocalDate): Int = ChronoUnit.DAYS.between(today, next(today)).toInt()

    /** Âge atteint à la prochaine date d'anniversaire, si l'année de naissance est connue. */
    fun ageAtNext(today: LocalDate): Int? = year?.let { next(today).year - it }?.takeIf { it in 1..130 }

    companion object {
        private val complet = Regex("""^(\d{4})-?(\d{2})-?(\d{2})""")
        private val sansAnnee = Regex("""^--(\d{2})-?(\d{2})""")

        /** Lecture tolérante : les comptes synchronisés n'écrivent pas tous la date de la même façon. */
        fun parse(raw: String?): BirthDate? {
            val v = raw?.trim().orEmpty()
            if (v.isEmpty()) return null
            sansAnnee.find(v)?.let { m ->
                return valide(m.groupValues[1].toInt(), m.groupValues[2].toInt(), null)
            }
            complet.find(v)?.let { m ->
                val annee = m.groupValues[1].toInt()
                // Certains comptes notent 1604 ou 0000 pour « année inconnue ».
                return valide(m.groupValues[2].toInt(), m.groupValues[3].toInt(), annee.takeIf { it in 1850..2200 })
            }
            return null
        }

        private fun valide(month: Int, day: Int, year: Int?): BirthDate? {
            if (month !in 1..12 || day !in 1..31) return null
            val max = when (month) { 2 -> 29; 4, 6, 9, 11 -> 30; else -> 31 }
            return if (day > max) null else BirthDate(month, day, year)
        }
    }
}

/** Anniversaire d'un contact du répertoire. */
data class Birthday(
    val contactId: Long,
    val name: String,
    val photoUri: String?,
    val number: String?,
    val date: BirthDate,
)
