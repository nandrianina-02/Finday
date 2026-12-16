package com.finday.app.sync

import com.finday.app.core.util.PhoneNumbers
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull

/** Une commande du web comprise par le téléphone (FINDAY.md sections 4 et 15). */
sealed class CommandeWeb {
    class Sms(val adresses: List<String>, val texte: String, val sim: Int?) : CommandeWeb()

    /** lu, epingler, archiver, sourdine, indesirable, bloquer : un état à poser ou à lever sur une conversation. */
    class Etat(val type: String, val conversation: String, val valeur: Boolean) : CommandeWeb()

    class Supprimer(val conversation: String) : CommandeWeb()

    /** [ids] : identifiants du bloc de messages, « s » ou « m » suivi de l'identifiant Android. */
    class SupprimerMessages(val conversation: String, val ids: List<String>) : CommandeWeb()

    class Appeler(val numero: String, val sim: Int?) : CommandeWeb()

    /** [ids] : identifiants du journal d'appels d'Android, sans le préfixe « a » du bloc. */
    class SupprimerAppels(val ids: List<Long>) : CommandeWeb()

    /** Envoi programmé à [quand] (ms) ; FINDAY.md section 16. */
    class Programmer(val adresses: List<String>, val texte: String, val quand: Long, val sim: Int?) : CommandeWeb()

    /** [id] : identifiant du message programmé, sans le préfixe « p » du bloc `sms/programmes`. */
    class ModifierProgramme(val id: Long, val texte: String, val quand: Long) : CommandeWeb()

    class AnnulerProgramme(val id: Long) : CommandeWeb()

    class EnvoyerProgramme(val id: Long) : CommandeWeb()
}

/**
 * Lecture stricte des commandes, sans Android pour pouvoir être éprouvée seule.
 * Toute forme inattendue rend null : le téléphone n'exécute que ce qu'il
 * comprend exactement, un champ en trop ou d'un mauvais type ne se devine pas.
 */
object FormatCommandes {
    const val SMS = "sms"
    const val LU = "lu"
    const val EPINGLER = "epingler"
    const val ARCHIVER = "archiver"
    const val SOURDINE = "sourdine"
    const val INDESIRABLE = "indesirable"
    const val BLOQUER = "bloquer"
    const val SUPPRIMER = "supprimer"
    const val SUPPRIMER_MESSAGES = "supprimer_messages"
    const val APPELER = "appeler"
    const val SUPPRIMER_APPELS = "supprimer_appels"
    const val PROGRAMMER = "programmer"
    const val MODIFIER_PROGRAMME = "modifier_programme"
    const val ANNULER_PROGRAMME = "annuler_programme"
    const val ENVOYER_PROGRAMME = "envoyer_programme"

    /** Publié dans `appareil/capacites` : l'ordre est celui du contrat. */
    val ACTIONS = listOf(
        SMS, LU, EPINGLER, ARCHIVER, SOURDINE, INDESIRABLE, BLOQUER, SUPPRIMER, SUPPRIMER_MESSAGES, APPELER, SUPPRIMER_APPELS,
        PROGRAMMER, MODIFIER_PROGRAMME, ANNULER_PROGRAMME, ENVOYER_PROGRAMME,
    )

    private val ETATS = setOf(LU, EPINGLER, ARCHIVER, SOURDINE, INDESIRABLE, BLOQUER)

    const val SIM_MAX = 4L
    const val ADRESSES_MAX = 10
    const val TEXTE_MAX = 1600
    const val IDS_MAX = 100

    private val CONVERSATION = Regex("^[0-9a-f]{16}$")
    private val MESSAGE = Regex("^[sm][0-9]{1,18}$")
    private val APPEL = Regex("^a[0-9]{1,18}$")
    private val PROGRAMME = Regex("^p[0-9]{1,18}$")

    /** Une programmation à plus d'un an est plus probablement une erreur de saisie qu'une intention. */
    const val PROGRAMMATION_MAX = 366L * 24 * 60 * 60 * 1000

    /**
     * Numéro qu'un navigateur peut faire composer : chiffres seulement, « + »
     * en tête permis. Jamais de « * » ni de « # » : un code USSD lancé à
     * distance pourrait vider un compte de mobile money.
     */
    private val NUMERO = Regex("^\\+?[0-9]{3,20}$")

    private const val SEPARATEURS = " -.()"

    /** [maintenant] : horloge du téléphone, en paramètre pour que les tests fixent l'instant. */
    fun lire(o: JsonObject, maintenant: Long = System.currentTimeMillis()): CommandeWeb? {
        if (entier(o, "v") != 1L) return null
        val type = texte(o, "type") ?: return null
        return when (type) {
            SMS -> lireSms(o)
            in ETATS -> {
                val c = conversation(o) ?: return null
                val valeur = booleen(o, "val") ?: return null
                CommandeWeb.Etat(type, c, valeur)
            }
            SUPPRIMER -> CommandeWeb.Supprimer(conversation(o) ?: return null)
            SUPPRIMER_MESSAGES -> {
                val c = conversation(o) ?: return null
                val ids = liste(o, "ids") ?: return null
                if (ids.isEmpty() || ids.size > IDS_MAX || ids.any { !MESSAGE.matches(it) }) return null
                CommandeWeb.SupprimerMessages(c, ids.distinct())
            }
            APPELER -> {
                // Les séparateurs d'écriture (« 034 12 345 67 », « 01-23 ») sont ôtés : le journal d'appels publie
                // parfois un numéro étranger tel qu'Android l'a noté.
                val n = texte(o, "n")?.filterNot { it in SEPARATEURS } ?: return null
                if (!NUMERO.matches(n)) return null
                val s = sim(o) ?: return null
                CommandeWeb.Appeler(n, if (s == AUCUNE) null else s)
            }
            SUPPRIMER_APPELS -> {
                val ids = liste(o, "ids") ?: return null
                if (ids.isEmpty() || ids.size > IDS_MAX || ids.any { !APPEL.matches(it) }) return null
                CommandeWeb.SupprimerAppels(ids.map { it.drop(1).toLong() }.distinct())
            }
            PROGRAMMER -> {
                val sms = lireSms(o) ?: return null
                val quand = quand(o, maintenant) ?: return null
                CommandeWeb.Programmer(sms.adresses, sms.texte, quand, sms.sim)
            }
            MODIFIER_PROGRAMME -> {
                val id = programme(o) ?: return null
                val t = texte(o, "t") ?: return null
                if (t.isBlank() || t.length > TEXTE_MAX) return null
                CommandeWeb.ModifierProgramme(id, t, quand(o, maintenant) ?: return null)
            }
            ANNULER_PROGRAMME -> CommandeWeb.AnnulerProgramme(programme(o) ?: return null)
            ENVOYER_PROGRAMME -> CommandeWeb.EnvoyerProgramme(programme(o) ?: return null)
            else -> null
        }
    }

    /** Date d'envoi `q` : dans le futur, à un an au plus. */
    private fun quand(o: JsonObject, maintenant: Long): Long? =
        entier(o, "q")?.takeIf { it > maintenant && it - maintenant <= PROGRAMMATION_MAX }

    private fun programme(o: JsonObject): Long? = texte(o, "id")?.takeIf { PROGRAMME.matches(it) }?.drop(1)?.toLongOrNull()

    /** { v: 1, type: "sms", a: [...], t, sim? } (FINDAY.md section 4). */
    private fun lireSms(o: JsonObject): CommandeWeb.Sms? {
        val adresses = liste(o, "a")?.map { it.trim() } ?: return null
        val texte = texte(o, "t") ?: return null
        if (adresses.isEmpty() || adresses.size > ADRESSES_MAX || texte.isBlank() || texte.length > TEXTE_MAX) return null
        // Un SMS ne part que vers un numéro : pas vers un expéditeur alphanumérique.
        if (adresses.any { it.length > 32 || !PhoneNumbers.isDialable(it) }) return null
        val sim = sim(o) ?: return null
        return CommandeWeb.Sms(adresses.distinct(), texte, if (sim == AUCUNE) null else sim)
    }

    /** Valeur sentinelle de [sim] : champ absent, la SIM par défaut décide. */
    private const val AUCUNE = 0

    /** Emplacement de 1 à 4 ; [AUCUNE] si absent ; null si présent mais invalide (refusé, pas ignoré). */
    private fun sim(o: JsonObject): Int? {
        if (!o.containsKey("sim")) return AUCUNE
        return entier(o, "sim")?.takeIf { it in 1..SIM_MAX }?.toInt()
    }

    private fun conversation(o: JsonObject): String? = texte(o, "c")?.takeIf { CONVERSATION.matches(it) }

    private fun primitive(o: JsonObject, cle: String): JsonPrimitive? = o[cle] as? JsonPrimitive

    private fun texte(o: JsonObject, cle: String): String? = primitive(o, cle)?.takeIf { it.isString }?.content

    /** Un nombre écrit en texte (« "1" ») n'est pas un nombre : refusé. */
    private fun entier(o: JsonObject, cle: String): Long? = primitive(o, cle)?.takeIf { !it.isString }?.longOrNull

    private fun booleen(o: JsonObject, cle: String): Boolean? = primitive(o, cle)?.takeIf { !it.isString }?.booleanOrNull

    /** Liste de textes ; null si un élément n'en est pas un. */
    private fun liste(o: JsonObject, cle: String): List<String>? {
        val tableau = o[cle] as? JsonArray ?: return null
        return tableau.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: return null }
    }
}
