package com.finday.app.sync

import com.finday.app.unichat.chiffrement.deriver
import com.finday.app.unichat.chiffrement.authentifier
import com.finday.app.unichat.chiffrement.empreinteSha256
import com.finday.app.unichat.chiffrement.texteVersOctets
import com.finday.app.unichat.chiffrement.versHex
import com.finday.app.unichat.donnees.normaliserTelephone
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Calendar

/** Un bloc dans sa forme claire, avant chiffrement. [priorite] : les plus grandes valeurs partent d'abord. */
class BlocClair(val type: String, val bloc: String, val json: String, val priorite: Long) {
    val cle: String get() = "$type/$bloc"
}

/** Une conversation telle que Finday la voit, indépendante d'Android pour pouvoir être éprouvée seule. */
class ConversationSource(
    val adresses: List<String>,
    val date: Long,
    val apercu: String,
    val nonLus: Int,
    val messages: List<MessageSource>,
)

class MessageSource(
    /** « s » ou « m » suivi de l'identifiant du téléphone. */
    val id: String,
    val date: Long,
    /** r reçu, e envoyé, a en cours d'envoi, x échec. */
    val etat: Char,
    val texte: String,
    val mms: Boolean,
    val sim: Int?,
)

class AppelSource(val id: String, val numero: String, val date: Long, val duree: Long, val genre: Char)

class ContactSource(val nom: String, val numeros: List<String>)

/**
 * Contenu des blocs synchronisés vers UniChat web, exactement au format de
 * FINDAY.md section 3. Rien ici ne touche au réseau ni à Android : l'identifiant
 * de conversation, le découpage mensuel et la taille des blocs se vérifient
 * par de simples tests.
 */
object FormatBlocs {
    const val VERSION = 1
    const val MOIS_MAX = 12
    const val CONTACTS_PAR_BLOC = 500
    private const val APERCU_MAX = 120

    /**
     * 512 Kio de base64 portent 393 216 octets chiffrés, dont 28 d'en-tête ;
     * on garde une marge pour ne jamais buter sur la limite du serveur.
     */
    const val TAILLE_CLAIRE_MAX = 380_000

    /** Adresse comme le contrat l'entend : numéro malgache en +261, sinon l'adresse telle quelle (« Airtel »). */
    fun adresseNormalisee(adresse: String): String = normaliserTelephone(adresse) ?: adresse.trim()

    /** Clé des identifiants de conversation, tirée de la clé de synchronisation (FINDAY.md section 3). */
    fun cleConversation(cleSync: ByteArray): ByteArray = deriver(cleSync, ByteArray(32), "Finday-conversation-v1", 32)

    /**
     * Identifiant opaque d'une conversation : 16 premiers hexadécimaux du
     * HMAC-SHA256 des adresses normalisées, triées, jointes par une virgule.
     * Sous clé : une simple empreinte se retrouverait en essayant tous les
     * numéros malgaches, et le serveur saurait à qui l'on écrit.
     */
    fun identifiantConversation(adresses: Collection<String>, cleConversation: ByteArray): String {
        val liste = adresses.map(::adresseNormalisee).distinct().sorted().joinToString(",")
        return versHex(authentifier(cleConversation, texteVersOctets(liste))).take(16)
    }

    /** AAAAMM en heure locale du téléphone. */
    fun mois(ms: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        return "%04d%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
    }

    /** Premier instant du mois le plus ancien conservé : douze mois civils, le mois courant compris. */
    fun debutFenetre(maintenant: Long): Long {
        val c = Calendar.getInstance().apply {
            timeInMillis = maintenant
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.MONTH, -(MOIS_MAX - 1))
        }
        return c.timeInMillis
    }

    fun octets(o: JsonElement): Int = o.toString().toByteArray(Charsets.UTF_8).size

    // --- SMS ---------------------------------------------------------------------------------

    private class Groupe(val adresses: List<String>) {
        var date = 0L
        var apercu = ""
        var nonLus = 0
        val messages = ArrayList<MessageSource>()
    }

    /**
     * Index des conversations et blocs mensuels. Deux fils Android qui donnent
     * le même identifiant (« 034… » et « +261 34… ») sont fondus en une seule
     * conversation, comme le web les montrera.
     */
    fun blocsSms(conversations: List<ConversationSource>, depuis: Long, cleConversation: ByteArray): List<BlocClair> {
        val groupes = LinkedHashMap<String, Groupe>()
        for (cv in conversations) {
            val adresses = cv.adresses.map(::adresseNormalisee).filter { it.isNotEmpty() }.distinct().sorted()
            if (adresses.isEmpty()) continue
            val c = identifiantConversation(adresses, cleConversation)
            val g = groupes.getOrPut(c) { Groupe(adresses) }
            if (cv.date >= g.date) {
                g.date = cv.date
                g.apercu = cv.apercu
            }
            g.nonLus += cv.nonLus
            g.messages += cv.messages
        }

        val blocs = ArrayList<BlocClair>()
        val index = ArrayList<JsonObject>()
        for ((c, g) in groupes) {
            // Une conversation sans message dans la fenêtre n'a rien à montrer au web.
            val recents = g.messages.filter { it.date >= depuis }
            if (recents.isEmpty() && g.date < depuis) continue
            index += buildJsonObject {
                put("c", c)
                put("a", JsonArray(g.adresses.map { JsonPrimitive(it) }))
                put("d", g.date)
                put("p", g.apercu.take(APERCU_MAX))
                put("n", g.nonLus)
            }
            for ((mois, deMois) in recents.groupBy { mois(it.date) }) {
                blocs += blocsDuMois(c, mois, deMois)
            }
        }

        index.sortByDescending { it["d"].toString().toLong() }
        blocs += BlocClair("sms", "index", jsonIndex(index), Long.MAX_VALUE)
        return blocs
    }

    /** L'index est un seul bloc : trop long, il perd ses conversations les plus anciennes. */
    private fun jsonIndex(index: List<JsonObject>): String {
        fun json(n: Int) = buildJsonObject {
            put("v", VERSION)
            put("conversations", JsonArray(index.take(n)))
        }.toString()
        var n = index.size
        var texte = json(n)
        while (texte.toByteArray(Charsets.UTF_8).size > TAILLE_CLAIRE_MAX && n > 0) {
            n = n * 9 / 10
            texte = json(n)
        }
        return texte
    }

    private fun jsonMessage(m: MessageSource): JsonObject = buildJsonObject {
        put("id", m.id)
        put("d", m.date)
        put("b", m.etat.toString())
        put("t", m.texte)
        put("m", m.mms)
        if (m.sim != null) put("sim", m.sim)
    }

    /** Les messages d'un mois, du plus récent au plus ancien ; au-delà de la taille permise, `-2`, `-3`… */
    private fun blocsDuMois(c: String, mois: String, messages: List<MessageSource>): List<BlocClair> {
        val tries = messages.sortedWith(compareByDescending<MessageSource> { it.date }.thenBy { it.id })
        val parts = ArrayList<List<JsonObject>>()
        var courante = ArrayList<JsonObject>()
        var taille = 0
        for (m in tries) {
            val j = jsonMessage(m)
            val t = octets(j) + 1
            if (courante.isNotEmpty() && taille + t > TAILLE_CLAIRE_MAX - 200) {
                parts += courante
                courante = ArrayList()
                taille = 0
            }
            courante += j
            taille += t
        }
        if (courante.isNotEmpty()) parts += courante
        return parts.mapIndexed { i, liste ->
            val nom = if (i == 0) "$c-$mois" else "$c-$mois-${i + 1}"
            val json = buildJsonObject {
                put("v", VERSION)
                put("c", c)
                put("messages", JsonArray(liste))
            }.toString()
            BlocClair("sms", nom, json, dateMax(liste))
        }
    }

    private fun dateMax(liste: List<JsonObject>): Long = liste.maxOf { it["d"].toString().toLong() }

    // --- Appels ------------------------------------------------------------------------------

    /** Un bloc par mois ; au-delà de la taille permise, les plus anciens appels du mois sont laissés. */
    fun blocsAppels(appels: List<AppelSource>, depuis: Long): List<BlocClair> =
        appels.filter { it.date >= depuis }.groupBy { mois(it.date) }.map { (mois, liste) ->
            val tries = liste.sortedWith(compareByDescending<AppelSource> { it.date }.thenBy { it.id })
            val elements = ArrayList<JsonObject>()
            var taille = 0
            for (a in tries) {
                val j = buildJsonObject {
                    put("id", a.id)
                    put("n", adresseNormalisee(a.numero))
                    put("d", a.date)
                    put("du", a.duree)
                    put("k", a.genre.toString())
                }
                val t = octets(j) + 1
                if (taille + t > TAILLE_CLAIRE_MAX - 200) break
                elements += j
                taille += t
            }
            val json = buildJsonObject {
                put("v", VERSION)
                put("appels", JsonArray(elements))
            }.toString()
            BlocClair("appels", mois, json, tries.first().date)
        }

    // --- Contacts ----------------------------------------------------------------------------

    /**
     * Noms et numéros seulement, par blocs de 500 triés par nom : l'ajout d'un
     * contact ne réécrit que les blocs qu'il décale.
     */
    fun blocsContacts(contacts: List<ContactSource>): List<BlocClair> {
        val propres = contacts
            .map { c -> ContactSource(c.nom.trim(), c.numeros.map(::adresseNormalisee).filter { it.isNotEmpty() }.distinct()) }
            .filter { it.nom.isNotEmpty() && it.numeros.isNotEmpty() }
            .sortedWith(compareBy<ContactSource> { it.nom.lowercase() }.thenBy { it.numeros.first() })
        return propres.chunked(CONTACTS_PAR_BLOC).mapIndexed { i, lot ->
            val json = buildJsonObject {
                put("v", VERSION)
                put(
                    "contacts",
                    JsonArray(
                        lot.map { c ->
                            buildJsonObject {
                                put("n", c.nom)
                                put("t", JsonArray(c.numeros.map { JsonPrimitive(it) }))
                            }
                        },
                    ),
                )
            }.toString()
            // Les noms viennent juste après l'index : ils rendent les autres écrans lisibles.
            BlocClair("contacts", i.toString(), json, Long.MAX_VALUE - 1 - i)
        }
    }

    fun empreinte(json: String): String = versHex(empreinteSha256(texteVersOctets(json))).take(40)
}
