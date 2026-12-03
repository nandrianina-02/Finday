package com.finday.app.data.money

import android.content.Context
import android.provider.Telephony
import com.finday.app.core.system.Perms
import com.finday.app.core.util.int
import com.finday.app.core.util.long
import com.finday.app.core.util.safeQuery
import com.finday.app.core.util.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/** Résumé d'un service : dernier solde connu et totaux du mois en cours. */
data class MoneySummary(
    val service: MoneyService,
    val lastBalance: Double?,
    val lastBalanceAt: Long,
    val monthIn: Double,
    val monthOut: Double,
    val monthFees: Double,
    val count: Int,
)

/**
 * Carnet mobile money : opérations tirées des SMS reçus des services
 * MVola, Orange Money et Airtel Money, lus dans la base SMS d'Android.
 * Rien n'est conservé à part ni envoyé : le carnet est recalculé à chaque
 * ouverture (CDC 16, 17).
 */
class MoneyRepository(private val context: Context) {

    fun canRead(): Boolean = Perms.granted(context, Perms.SMS_READ)

    suspend fun load(limit: Int = 3000): List<MoneyTx> = withContext(Dispatchers.IO) {
        if (!canRead()) return@withContext emptyList()
        val out = ArrayList<MoneyTx>()
        context.contentResolver.safeQuery(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms._ID, Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE),
            // Préfiltre large par la base (LIKE ignore la casse en ASCII), puis tri exact par serviceOf.
            "(${Telephony.Sms.ADDRESS} LIKE ? OR ${Telephony.Sms.ADDRESS} LIKE ?) AND ${Telephony.Sms.TYPE} = ?",
            arrayOf("%vola%", "%money%", Telephony.Sms.MESSAGE_TYPE_INBOX.toString()),
            "${Telephony.Sms.DATE} DESC",
        )?.use { c ->
            var n = 0
            while (n < limit && c.moveToNext()) {
                n++
                val service = MoneyParser.serviceOf(c.str(Telephony.Sms.ADDRESS)) ?: continue
                val corps = c.str(Telephony.Sms.BODY) ?: continue
                val tx = MoneyParser.parse(service, corps, c.long(Telephony.Sms.DATE)) ?: continue
                out += tx.copy(smsId = c.long(Telephony.Sms._ID), threadId = c.long(Telephony.Sms.THREAD_ID))
            }
        }
        out
    }

    companion object {
        /** Résumé par service, à partir des opérations triées de la plus récente à la plus ancienne. */
        fun summarize(list: List<MoneyTx>, zone: ZoneId = ZoneId.systemDefault()): List<MoneySummary> {
            val debutMois = LocalDate.now(zone).withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
            return MoneyService.entries.mapNotNull { s ->
                val l = list.filter { it.service == s }
                if (l.isEmpty()) return@mapNotNull null
                val solde = l.firstOrNull { it.balance != null }
                val mois = l.filter { it.date >= debutMois }
                MoneySummary(
                    service = s,
                    lastBalance = solde?.balance,
                    lastBalanceAt = solde?.date ?: 0L,
                    monthIn = mois.filter { it.direction == MoneyDirection.IN }.sumOf { it.amount ?: 0.0 },
                    monthOut = mois.filter { it.direction == MoneyDirection.OUT }.sumOf { it.amount ?: 0.0 },
                    monthFees = mois.sumOf { it.fee ?: 0.0 },
                    count = l.size,
                )
            }
        }
    }
}
