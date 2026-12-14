package com.finday.app.unichat

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Codes de vérification du compte Internet, transmis dès la réception du SMS.
 *
 * Finday étant l'application SMS par défaut, c'est elle qui reçoit le message
 * (SmsDeliverReceiver) : le code lui est passé à cet instant, sans attendre
 * que la base des SMS signale un changement ni que la personne ouvre le
 * message. La lecture de la boîte de réception reste un filet de secours.
 *
 * Seuls les SMS du service sont retenus ([codeDuService]) : un code de banque
 * ou de Mobile Money arrivé au même moment ne part jamais vers le serveur. Le
 * code n'est gardé qu'en mémoire, et n'est jamais journalisé (CDC 17).
 */
object CodesVerification {

    /** Un code, sa date de réception, et s'il vient de la saisie de la personne. */
    data class CodeRecu(val code: String, val recuLe: Long, val manuel: Boolean = false)

    private val _dernier = MutableStateFlow<CodeRecu?>(null)

    /** Dernier code reçu ou saisi ; l'écran de vérification s'en sert pour remplir les cases. */
    val dernier: StateFlow<CodeRecu?> = _dernier.asStateFlow()

    /** Codes déjà envoyés à la vérification automatique : un même SMS ne se vérifie qu'une fois. */
    private val consommes = LinkedHashSet<String>()
    private const val CONSOMMES_MAX = 8

    /** Appelé à la réception d'un SMS ; rend le code s'il s'agit d'un message du service. */
    fun signaler(corps: String, maintenant: Long = System.currentTimeMillis()): String? {
        val code = codeDuService(corps) ?: return null
        _dernier.value = CodeRecu(code, maintenant)
        return code
    }

    /** Code tapé par la personne : l'activation en cours le prend comme un code reçu. */
    fun saisir(code: String, maintenant: Long = System.currentTimeMillis()) {
        _dernier.value = CodeRecu(code, maintenant, manuel = true)
    }

    /**
     * Vrai la première fois qu'un code reçu est pris pour la vérification
     * automatique : l'écran ouvert et la vérification en arrière-plan ne
     * l'envoient pas deux fois au serveur.
     */
    @Synchronized
    fun consommer(code: String): Boolean {
        if (!consommes.add(code)) return false
        if (consommes.size > CONSOMMES_MAX) consommes.remove(consommes.first())
        return true
    }

    /** Code à prendre pour une vérification commencée à [depuis] : récent, et pas déjà vérifié (sauf saisie). */
    fun aPrendre(r: CodeRecu?, depuis: Long): String? =
        r?.takeIf { it.recuLe >= depuis && (it.manuel || consommer(it.code)) }?.code

    private val ecrans = AtomicInteger(0)

    /**
     * Vrai tant qu'un écran de saisie du code est visible : il vérifie lui-même
     * le code et peut en afficher le refus. Sinon, le récepteur vérifie en
     * arrière-plan.
     */
    val ecranVisible: Boolean get() = ecrans.get() > 0

    fun ecranAffiche() {
        ecrans.incrementAndGet()
    }

    fun ecranMasque() {
        if (ecrans.decrementAndGet() < 0) ecrans.set(0)
    }

    /** Pour les tests. */
    @Synchronized
    internal fun oublier() {
        consommes.clear()
        _dernier.value = null
        ecrans.set(0)
    }
}
