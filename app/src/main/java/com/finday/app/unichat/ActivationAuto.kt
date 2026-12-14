package com.finday.app.unichat

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Telephony
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import com.finday.app.R
import com.finday.app.core.log.Journal
import com.finday.app.core.system.Perms
import com.finday.app.core.system.Roles
import com.finday.app.core.util.Otp
import com.finday.app.core.util.changes
import com.finday.app.core.util.long
import com.finday.app.core.util.safeQuery
import com.finday.app.core.util.str
import com.finday.app.data.contacts.ContactsRepository
import com.finday.app.unichat.donnees.normaliserTelephone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/** Délai laissé au SMS de vérification pour arriver ; au-delà, l'écran de saisie du code reste ouvert. */
private const val ATTENTE_CODE = 3 * 60_000L

/** Relecture de secours de la boîte de réception pendant l'attente du code. */
private const val RELECTURE_BOITE = 4_000L

/** Un signal toutes les [ms] millisecondes. */
private fun tic(ms: Long) = flow {
    while (true) {
        delay(ms)
        emit(Unit)
    }
}

/**
 * Activation de la messagerie Internet en un seul geste. Le consentement
 * reste explicite (CDC 17 : rien ne part vers le serveur sans accord), mais
 * tout le reste est fait par Finday :
 * - le numéro vient de la carte SIM ou de la fiche « Moi » du téléphone ;
 * - le code de vérification est lu dans le SMS qui arrive, Finday étant
 *   l'application SMS, ou transmis par Android avec l'accord de la personne
 *   dans le cas contraire ([ConsentementSms]) ;
 * - le nom vient de la fiche « Moi », et un nom d'utilisateur est attribué.
 *
 * La découverte des contacts qui utilisent Finday ou UniChat démarre seule
 * dès la connexion (FindayApp). Le travail tourne dans la portée de
 * l'application : quitter l'écran ne l'interrompt pas.
 */
class ActivationAuto(
    private val context: Context,
    private val internet: Internet,
    private val contacts: ContactsRepository,
    private val scope: CoroutineScope,
) {
    private val _enCours = MutableStateFlow(false)
    val enCours: StateFlow<Boolean> = _enCours.asStateFlow()

    /** Dernier échec, déjà en langue de l'interface ; null si tout va bien. */
    private val _erreur = MutableStateFlow<String?>(null)
    val erreur: StateFlow<String?> = _erreur.asStateFlow()

    /** Lance l'activation pour ce numéro ; sans effet si une activation est déjà en cours. */
    fun lancer(numero: String) {
        if (_enCours.value) return
        _enCours.value = true
        _erreur.value = null
        scope.launch {
            try {
                executer(numero)
            } finally {
                _enCours.value = false
            }
        }
    }

    private suspend fun executer(numero: String) {
        // Quelques secondes de marge : l'horloge du téléphone et celle de l'opérateur diffèrent.
        val depuis = System.currentTimeMillis() - 5_000L
        // Avant la demande : l'écoute du SMS par consentement ne voit que les messages arrivés après elle.
        ConsentementSms.demarrer(context)
        val demande = internet.demanderCode(numero)
        if (demande is Resultat.Echec) {
            _erreur.value = demande.message
            return
        }
        val code = attendreCode(depuis) ?: return
        val verification = internet.verifierCode(code)
        if (verification is Resultat.Echec) {
            _erreur.value = verification.message
            return
        }
        completerProfil(numero)
        Journal.event("internet_activation", "auto")
    }

    /**
     * Rattache le numéro de la SIM 2 au compte connecté. Même mécanisme que
     * l'activation : le code part par SMS vers ce numéro, arrive sur ce
     * téléphone (l'autre SIM) et Finday le lit dans la boîte de réception. Le
     * code n'est jamais tapé : c'est la preuve que le numéro est installé ici.
     */
    fun lancerSecondaire(numero: String) {
        if (_enCours.value) return
        _enCours.value = true
        _erreur.value = null
        scope.launch {
            try {
                executerSecondaire(numero)
            } finally {
                _enCours.value = false
            }
        }
    }

    private suspend fun executerSecondaire(numero: String) {
        val depuis = System.currentTimeMillis() - 5_000L
        ConsentementSms.demarrer(context)
        val demande = internet.ajouterNumeroSecondaire(numero)
        if (demande is Resultat.Echec) {
            _erreur.value = demande.message
            return
        }
        val code = attendreCode(depuis)
        if (code == null) {
            // Sans lecture possible ou sans SMS à temps, on ne propose pas de saisie : l'ajout est abandonné.
            internet.annulerNumeroSecondaire()
            _erreur.value = context.getString(R.string.internet_sim2_code_non_recu)
            return
        }
        val verification = internet.verifierNumeroSecondaire(code)
        if (verification is Resultat.Echec) {
            internet.annulerNumeroSecondaire()
            _erreur.value = verification.message
            return
        }
        Journal.event("internet_sim2", "ajoutee")
    }


    /**
     * Code du SMS de vérification, ou null s'il n'arrive pas à temps. Il vient
     * d'abord du récepteur de SMS, à l'instant de la réception
     * ([CodesVerification]), de la fenêtre d'accord d'Android quand Finday
     * n'est pas l'application SMS ([ConsentementSms]), ou de la saisie de la
     * personne dans les cases. Application SMS par défaut, Finday relit aussi
     * la boîte de réception en secours (changement signalé, ou toutes les
     * quelques secondes), car tous les téléphones ne signalent pas l'arrivée
     * d'un SMS aux observateurs de la boîte. Hors de ce rôle, la boîte n'est
     * jamais lue : Google Play le réserve à l'application SMS par défaut.
     */
    private suspend fun attendreCode(depuis: Long): String? = withTimeoutOrNull(ATTENTE_CODE) {
        val recus = CodesVerification.dernier.map { CodesVerification.aPrendre(it, depuis) }
        val boite = if (Roles.isDefaultSms(context) && Perms.granted(context, Perms.SMS_READ)) {
            merge(context.contentResolver.changes(Telephony.Sms.CONTENT_URI), tic(RELECTURE_BOITE))
                .map {
                    withContext(Dispatchers.IO) { codeRecu(context, depuis) }
                        ?.takeIf { CodesVerification.consommer(it) }
                }
        } else {
            emptyFlow()
        }
        merge(recus, boite).filterNotNull().first()
    }

    /**
     * Un compte tout neuf n'a ni nom ni nom d'utilisateur. Le nom vient de la
     * fiche « Moi », sinon le numéro ; le nom d'utilisateur est tiré au hasard,
     * avec quelques essais s'il est déjà pris.
     */
    private suspend fun completerProfil(numero: String) {
        if (internet.etat.value !is EtatCompte.NomRequis) return
        val nom = runCatching { contacts.profile()?.name }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            ?: com.finday.app.core.util.PhoneNumbers.pretty(numero)
        repeat(3) {
            // Neutre : « finday… » est réservé aux comptes officiels (usurpation de l'agent Finday).
            val pseudo = "u" + Random.nextInt(10_000_000, 100_000_000)
            if (internet.choisirNom(nom, pseudo) is Resultat.Reussi) return
        }
    }

    /**
     * Numéro de ce téléphone : carte SIM d'abord, puis fiche « Moi ». Les SIM
     * malgaches ne portent souvent pas leur numéro ; null dans ce cas, et la
     * personne le saisit une fois.
     */
    suspend fun numeroDetecte(): String? =
        numeroSim(context) ?: withContext(Dispatchers.IO) {
            runCatching { contacts.profile()?.phones }.getOrNull().orEmpty()
                .map { it.number }
                .firstOrNull { normaliserTelephone(it) != null }
        }
}

/** Numéro inscrit sur la carte SIM, si Android le connaît. */
@SuppressLint("MissingPermission", "HardwareIds")
internal fun numeroSim(context: Context): String? = numerosSim(context).firstOrNull()

/**
 * Tous les numéros que les cartes SIM actives déclarent (deux SIM : jusqu'à
 * deux numéros), sans doublon ; vide si Android n'en connaît aucun. Le compte
 * Internet ne s'attache qu'à l'un d'eux (le code arrive sur ce téléphone).
 */
@SuppressLint("MissingPermission", "HardwareIds")
internal fun numerosSim(context: Context): List<String> {
    // Android 13 et plus exige READ_PHONE_NUMBERS ; avant, READ_PHONE_STATE suffit.
    val autorisation = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_PHONE_NUMBERS else Manifest.permission.READ_PHONE_STATE
    if (!Perms.granted(context, autorisation)) return emptyList()
    return runCatching {
        val sm = context.getSystemService(SubscriptionManager::class.java)
        val subs = sm?.activeSubscriptionInfoList.orEmpty()
        val numeros = if (Build.VERSION.SDK_INT >= 33) {
            subs.map { sm!!.getPhoneNumber(it.subscriptionId) }
        } else {
            @Suppress("DEPRECATION")
            subs.map { it.number }
        }
        @Suppress("DEPRECATION")
        val ligne = runCatching { context.getSystemService(TelephonyManager::class.java)?.line1Number }.getOrNull()
        (numeros + ligne).filter { !it.isNullOrBlank() }.map { it!! }
            .distinctBy { normaliserTelephone(it) ?: it.filter(Char::isDigit) }
    }.getOrDefault(emptyList())
}

/** Code à usage unique du SMS le plus récent arrivé depuis [depuis] ; jamais journalisé (CDC 17). */
internal fun codeRecu(context: Context, depuis: Long): String? =
    context.contentResolver.safeQuery(
        Telephony.Sms.Inbox.CONTENT_URI,
        arrayOf(Telephony.Sms.BODY, Telephony.Sms.DATE),
        "${Telephony.Sms.DATE} > ?",
        arrayOf(depuis.toString()),
        "${Telephony.Sms.DATE} DESC",
    )?.use { cur ->
        var trouve: String? = null
        while (trouve == null && cur.moveToNext()) {
            if (cur.long(Telephony.Sms.DATE) <= depuis) break
            trouve = codeDuService(cur.str(Telephony.Sms.BODY).orEmpty())
        }
        trouve
    }

/**
 * Code d'un SMS, seulement s'il vient du service (le texte nomme le service) : un code de
 * banque ou de Mobile Money arrivé au même moment ne doit jamais partir vers le serveur.
 * Fonction pure, pour être testée sans téléphone.
 */
internal fun codeDuService(corps: String): String? {
    if (!corps.contains("UniChat", ignoreCase = true) && !corps.contains("Finday", ignoreCase = true)) return null
    return Otp.extract(corps)
}

/** Nombre de cartes SIM actives : deux signalent un téléphone à double SIM, même si Android ne donne pas leurs numéros. */
@SuppressLint("MissingPermission")
internal fun nombreSimActives(context: Context): Int {
    val autorisation = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_PHONE_NUMBERS else Manifest.permission.READ_PHONE_STATE
    // READ_PHONE_STATE couvre la liste des abonnements ; READ_PHONE_NUMBERS seul ne suffit pas sur toutes les versions.
    if (!Perms.granted(context, autorisation) && !Perms.granted(context, Manifest.permission.READ_PHONE_STATE)) return 0
    return runCatching {
        context.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList.orEmpty().size
    }.getOrDefault(0)
}
