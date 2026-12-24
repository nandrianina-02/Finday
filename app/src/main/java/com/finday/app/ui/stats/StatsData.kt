package com.finday.app.ui.stats

import android.content.Context
import android.provider.Telephony
import com.finday.app.app
import com.finday.app.core.system.Perms
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.core.util.int
import com.finday.app.core.util.long
import com.finday.app.core.util.safeQuery
import com.finday.app.core.util.str
import com.finday.app.data.calls.CallType
import com.finday.app.data.contacts.ContactIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Période des statistiques : 7 et 30 jours par jour, 12 mois par mois. */
enum class StatsPeriod(val label: Int) {
    WEEK(com.finday.app.R.string.stats_period_week),
    MONTH(com.finday.app.R.string.stats_period_month),
    YEAR(com.finday.app.R.string.stats_period_year),
}

/** Une barre du graphique : appels et SMS d'un jour ou d'un mois. */
data class StatsBar(val label: String, val calls: Int, val sms: Int)

/** Interlocuteur fréquent : nom du répertoire ou numéro, et nombre d'échanges. */
data class StatsPerson(val key: String, val number: String, val name: String?, val photoUri: String?, val count: Int)

data class Stats(
    val incomingSeconds: Long,
    val outgoingSeconds: Long,
    val callsCount: Int,
    val missed: Int,
    val smsSent: Int,
    val smsReceived: Int,
    val bars: List<StatsBar>,
    val topCalled: List<StatsPerson>,
    val topWritten: List<StatsPerson>,
    /**
     * Sources lisibles. Sans accès au journal d'appels ou aux SMS, les compteurs
     * correspondants valent zéro sans que ce soit vrai : l'écran le dit au lieu
     * d'afficher un faux zéro (CDC 22).
     */
    val appelsLus: Boolean = true,
    val smsLus: Boolean = true,
)

/**
 * Statistiques calculées sur le téléphone à partir du journal d'appels et
 * des SMS d'Android (CDC 21, V2 : statistiques locales). Rien n'est stocké ni
 * envoyé : elles sont recalculées à chaque ouverture.
 */
object StatsData {

    suspend fun compute(context: Context, period: StatsPeriod, zone: ZoneId = ZoneId.systemDefault()): Stats = withContext(Dispatchers.IO) {
        val c = context.app
        val aujourdhui = LocalDate.now(zone)
        val debut: LocalDate = when (period) {
            StatsPeriod.WEEK -> aujourdhui.minusDays(6)
            StatsPeriod.MONTH -> aujourdhui.minusDays(29)
            StatsPeriod.YEAR -> aujourdhui.withDayOfMonth(1).minusMonths(11)
        }
        val depuis = debut.atStartOfDay(zone).toInstant().toEpochMilli()

        // Seaux du graphique : un par jour, ou un par mois sur l'année.
        val cles: List<String> = if (period == StatsPeriod.YEAR) {
            (0 until 12).map { YearMonth.from(debut).plusMonths(it.toLong()).toString() }
        } else {
            val n = if (period == StatsPeriod.WEEK) 7 else 30
            (0 until n).map { debut.plusDays(it.toLong()).toString() }
        }
        fun cleDe(ms: Long): String {
            val d = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
            return if (period == StatsPeriod.YEAR) YearMonth.from(d).toString() else d.toString()
        }
        val appelsParSeau = HashMap<String, Int>()
        val smsParSeau = HashMap<String, Int>()

        // Appels
        var entrant = 0L
        var sortant = 0L
        var manques = 0
        var nbAppels = 0
        val parNumero = HashMap<String, Pair<String, Int>>()
        val appelsLus = c.calls.canRead()
        if (appelsLus) {
            c.calls.query(limit = 5000).orEmpty().filter { it.date >= depuis }.forEach { e ->
                nbAppels++
                when (e.type) {
                    CallType.INCOMING -> entrant += e.durationSeconds
                    CallType.OUTGOING -> sortant += e.durationSeconds
                    CallType.MISSED -> manques++
                    else -> Unit
                }
                appelsParSeau.merge(cleDe(e.date), 1) { a, b -> a + b }
                if (!e.isHidden && e.number.isNotBlank()) {
                    val k = PhoneNumbers.key(e.number)
                    val avant = parNumero[k]
                    parNumero[k] = (avant?.first ?: e.number) to ((avant?.second ?: 0) + 1)
                }
            }
        }

        // SMS : envoyés et reçus, et destinataires les plus écrits.
        var envoyes = 0
        var recus = 0
        val parDestinataire = HashMap<String, Pair<String, Int>>()
        val smsLus = Perms.granted(context, Perms.SMS_READ)
        if (smsLus) {
            context.contentResolver.safeQuery(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.DATE, Telephony.Sms.TYPE),
                "${Telephony.Sms.DATE} >= ?", arrayOf(depuis.toString()), null,
            )?.use { cur ->
                while (cur.moveToNext()) {
                    val type = cur.int(Telephony.Sms.TYPE)
                    val adresse = cur.str(Telephony.Sms.ADDRESS).orEmpty()
                    when (type) {
                        Telephony.Sms.MESSAGE_TYPE_INBOX -> recus++
                        Telephony.Sms.MESSAGE_TYPE_SENT -> {
                            envoyes++
                            // Seuls les vrais interlocuteurs comptent, pas les services.
                            if (PhoneNumbers.isDialable(adresse) && !PhoneNumbers.isShortCode(adresse)) {
                                val k = PhoneNumbers.key(adresse)
                                val avant = parDestinataire[k]
                                parDestinataire[k] = (avant?.first ?: adresse) to ((avant?.second ?: 0) + 1)
                            }
                        }
                        else -> continue
                    }
                    smsParSeau.merge(cleDe(cur.long(Telephony.Sms.DATE)), 1) { a, b -> a + b }
                }
            }
        }

        val index = c.contacts.index.value
        val locale = java.util.Locale.getDefault()
        val barres = cles.map { k ->
            val libelle = if (period == StatsPeriod.YEAR) {
                YearMonth.parse(k).month.getDisplayName(java.time.format.TextStyle.SHORT, locale)
            } else {
                LocalDate.parse(k).dayOfMonth.toString()
            }
            StatsBar(libelle, appelsParSeau[k] ?: 0, smsParSeau[k] ?: 0)
        }
        Stats(
            incomingSeconds = entrant,
            outgoingSeconds = sortant,
            callsCount = nbAppels,
            missed = manques,
            smsSent = envoyes,
            smsReceived = recus,
            bars = barres,
            topCalled = top(parNumero, index),
            topWritten = top(parDestinataire, index),
            appelsLus = appelsLus,
            smsLus = smsLus,
        )
    }

    private fun top(m: Map<String, Pair<String, Int>>, index: ContactIndex): List<StatsPerson> =
        m.entries.sortedByDescending { it.value.second }.take(5).map { (k, v) ->
            val contact = index.find(v.first)
            StatsPerson(k, v.first, contact?.name, contact?.photoUri, v.second)
        }
}
