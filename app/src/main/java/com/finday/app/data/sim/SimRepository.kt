package com.finday.app.data.sim

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import com.finday.app.R
import com.finday.app.core.system.Perms
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Carte SIM active, avec son libellé système (CDC 9). */
data class Sim(
    val subscriptionId: Int,
    val slotIndex: Int,
    val label: String,
    val carrier: String,
    val color: Int,
    /** Compte téléphonique Android correspondant, pour choisir la SIM d'un appel. */
    val account: PhoneAccountHandle?,
    /** Numéro de la ligne quand Android le donne (souvent vide : la carte ne le porte pas toujours). */
    val number: String = "",
) {
    val accountId: String? get() = account?.id
}

class SimRepository(private val context: Context) {

    private val _sims = MutableStateFlow<List<Sim>>(emptyList())
    val sims: StateFlow<List<Sim>> = _sims

    val isDualSim: Boolean get() = _sims.value.size > 1

    init {
        refresh()
    }

    /** Relu à chaque retour au premier plan : une SIM peut avoir été retirée. */
    @SuppressLint("MissingPermission")
    fun refresh() {
        if (!Perms.granted(context, Perms.PHONE_STATE)) {
            _sims.value = emptyList()
            return
        }
        val sm = context.getSystemService(SubscriptionManager::class.java)
        val telecom = context.getSystemService(TelecomManager::class.java)
        val tm = context.getSystemService(TelephonyManager::class.java)
        val infos = runCatching { sm?.activeSubscriptionInfoList }.getOrNull().orEmpty()
        val accounts = runCatching { telecom?.callCapablePhoneAccounts }.getOrNull().orEmpty()
        _sims.value = infos.sortedBy { it.simSlotIndex }.map { info ->
            val account = accounts.firstOrNull { h ->
                if (Build.VERSION.SDK_INT >= 30) {
                    runCatching { tm?.getSubscriptionId(h) == info.subscriptionId }.getOrDefault(false)
                } else {
                    // Avant Android 11, l'identifiant du compte est souvent l'ICCID ou le numéro d'abonnement.
                    // Android 10 rend un ICCID vide aux applications ordinaires : « commence par "" » était
                    // vrai pour tout compte, et chaque SIM recevait le compte de la première (appel passé
                    // par la mauvaise carte). Un ICCID vide ne sert donc plus à rapprocher.
                    val iccid = info.iccId.orEmpty()
                    h.id == info.subscriptionId.toString() || (iccid.isNotEmpty() && h.id.startsWith(iccid))
                }
            }
            Sim(
                subscriptionId = info.subscriptionId,
                slotIndex = info.simSlotIndex,
                label = info.displayName?.toString()?.takeIf { it.isNotBlank() } ?: context.getString(R.string.sim_slot, info.simSlotIndex + 1),
                carrier = info.carrierName?.toString().orEmpty(),
                color = info.iconTint,
                account = account,
                // Refusé sans l'autorisation des numéros de téléphone sur Android 13 et plus : le numéro reste alors vide.
                number = runCatching { info.number }.getOrNull().orEmpty(),
            )
        }
    }

    fun bySubscription(id: Int?): Sim? = if (id == null || id < 0) null else _sims.value.firstOrNull { it.subscriptionId == id }

    fun byAccountId(id: String?): Sim? = if (id.isNullOrEmpty()) null else _sims.value.firstOrNull { it.accountId == id }

    /** Libellé court à afficher dans les détails (« SIM 1 · Telma »), seulement en double SIM. */
    fun shortLabel(sim: Sim?): String? =
        if (sim == null || !isDualSim) null else "${context.getString(R.string.sim_slot, sim.slotIndex + 1)} · ${sim.label}"

    fun defaultSmsSubscriptionId(): Int = SubscriptionManager.getDefaultSmsSubscriptionId()
}
