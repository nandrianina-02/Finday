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
import java.util.Base64
import java.util.Calendar

/** Un bloc dans sa forme claire, avant chiffrement. [priorite] : les plus grandes valeurs partent d'abord. */
open class BlocClair(val type: String, val bloc: String, json: String, val priorite: Long) {
    private val contenu = json
    open val json: String get() = contenu
    val cle: String get() = "$type/$bloc"

    /** Empreinte du contenu clair, comparée à celle du dernier dépôt pour ne réécrire que ce qui a changé. */
    open fun empreinte(): String = FormatBlocs.empreinte(json)
}

/**
 * Bloc lourd (image d'un MMS) dont le texte n'est construit qu'au dépôt : une passe
 * ne compare que des empreintes, et garder soixante images encodées en mémoire à
 * chaque passe coûterait des mégaoctets pour rien. [fournir] rend null si le
 * contenu n'est plus disponible (cache vidé par Android) : le dépôt est alors sauté.
 */
class BlocDiffere(
    type: String,
    bloc: String,
    priorite: Long,
    private val empreinteFixe: String,
    private val fournir: () -> String?,
) : BlocClair(type, bloc, "", priorite) {
    override val json: String get() = fournir().orEmpty()
    override fun empreinte(): String = empreinteFixe
}

/** Une conversation telle que Finday la voit, indépendante d'Android pour pouvoir être éprouvée seule. */
class ConversationSource(
    val adresses: List<String>,
    val date: Long,
    val apercu: String,
    val nonLus: Int,
    val messages: List<MessageSource>,
    /** Date d'épinglage (ms), 0 si la conversation n'est pas épinglée (FINDAY.md section 15, champ `ep`). */
    val epingleeLe: Long = 0L,
    val archivee: Boolean = false,
    val indesirable: Boolean = false,
    val sourdine: Boolean = false,
    /** Au moins un correspondant bloqué. */
    val bloquee: Boolean = false,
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
    /** Accusé de réception d'un message envoyé : r remis, x non remis ; null tant que l'opérateur n'a rien rapporté. */
    val statut: Char? = null,
    /** Identifiants des parties image d'un MMS, dans l'ordre du message (FINDAY.md section 16). */
    val images: List<Long> = emptyList(),
    /** Autres pièces d'un MMS (audio, vidéo, carte de visite, contenu pas encore téléchargé) : jamais publiées. */
    val autres: Int = 0,
)

/** Image réduite d'un MMS, prête à publier : [rang] à partir de 0 parmi les images publiées du message. */
class PieceSource(val message: String, val rang: Int, val largeur: Int, val hauteur: Int, val jpeg: ByteArray)

/** SMS programmé encore à envoyer ; [conversation] : identifiant `c` de l'index s'il existe. */
class ProgrammeSource(
    val id: Long,
    val adresses: List<String>,
    val texte: String,
    val quand: Long,
    val sim: Int?,
    val conversation: String?,
)

class AppelSource(val id: String, val numero: String, val date: Long, val duree: Long, val genre: Char)

class ContactSource(val nom: String, val numeros: List<String>)

/** Vignette JPEG déjà réduite d'un contact, avec les numéros qui permettront au web de la retrouver. */
class PhotoSource(val numeros: List<String>, val jpeg: ByteArray)

/** Une SIM du téléphone : [emplacement] à partir de 1, comme le champ `sim` des messages et des commandes. */
class SimSource(val emplacement: Int, val nom: String, val numero: String?, val parDefaut: Boolean)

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

    /** Adresses d'une conversation telles que l'index les publie : normalisées, sans vide, sans doublon, triées. */
    fun adressesPubliees(adresses: Collection<String>): List<String> =
        adresses.map(::adresseNormalisee).filter { it.isNotEmpty() }.distinct().sorted()

    /**
     * Identifiant `c` d'une conversation du téléphone, calculé exactement comme
     * dans l'index : les commandes du web désignent une conversation par lui, et
     * le téléphone doit retrouver les mêmes fils. Null sans adresse.
     */
    fun identifiantDe(adresses: Collection<String>, cleConversation: ByteArray): String? {
        val propres = adressesPubliees(adresses)
        return if (propres.isEmpty()) null else identifiantConversation(propres, cleConversation)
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
        var epingleeLe = 0L
        // Deux fils fondus : archivée seulement si les deux le sont, sinon l'un resterait introuvable sur le web.
        var archivee = true
        var indesirable = false
        var sourdine = false
        var bloquee = false
    }

    /**
     * Index des conversations et blocs mensuels. Deux fils Android qui donnent
     * le même identifiant (« 034… » et « +261 34… ») sont fondus en une seule
     * conversation, comme le web les montrera.
     */
    fun blocsSms(
        conversations: List<ConversationSource>,
        depuis: Long,
        cleConversation: ByteArray,
        /** Nombre d'images publiées dans `pieces` par identifiant de message (« m123 »). */
        pieces: Map<String, Int> = emptyMap(),
    ): List<BlocClair> {
        val groupes = LinkedHashMap<String, Groupe>()
        for (cv in conversations) {
            val adresses = adressesPubliees(cv.adresses)
            if (adresses.isEmpty()) continue
            val c = identifiantConversation(adresses, cleConversation)
            val g = groupes.getOrPut(c) { Groupe(adresses) }
            if (cv.date >= g.date) {
                g.date = cv.date
                g.apercu = cv.apercu
            }
            g.nonLus += cv.nonLus
            g.messages += cv.messages
            g.epingleeLe = maxOf(g.epingleeLe, cv.epingleeLe)
            g.archivee = g.archivee && cv.archivee
            g.indesirable = g.indesirable || cv.indesirable
            g.sourdine = g.sourdine || cv.sourdine
            g.bloquee = g.bloquee || cv.bloquee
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
                // Seulement les valeurs vraies : un ancien index sans ces états garde la même empreinte,
                // et le web traite l'absence comme faux (FINDAY.md section 15).
                if (g.epingleeLe > 0) put("ep", g.epingleeLe)
                if (g.archivee) put("ar", true)
                if (g.indesirable) put("sp", true)
                if (g.sourdine) put("mu", true)
                if (g.bloquee) put("bl", true)
                // Sens et accusé du dernier message (section 15) : le web montre un pictogramme
                // d'état devant l'aperçu quand il vient de l'utilisateur.
                g.messages.maxByOrNull { it.date }?.let { dernier ->
                    put("b", dernier.etat.toString())
                    if (dernier.etat == 'e' && !dernier.mms) dernier.statut?.let { put("st", it.toString()) }
                }
            }
            for ((mois, deMois) in recents.groupBy { mois(it.date) }) {
                blocs += blocsDuMois(c, mois, deMois, pieces)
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

    private fun jsonMessage(m: MessageSource, pieces: Map<String, Int>): JsonObject = buildJsonObject {
        put("id", m.id)
        put("d", m.date)
        put("b", m.etat.toString())
        put("t", m.texte)
        put("m", m.mms)
        if (m.sim != null) put("sim", m.sim)
        // Seulement pour un message envoyé : un message reçu n'a pas d'accusé.
        if (m.statut != null && m.etat == 'e') put("st", m.statut.toString())
        if (m.mms) {
            // Seulement les valeurs non nulles : un MMS de texte seul garde l'empreinte de son bloc (FINDAY.md section 16).
            val publiees = (pieces[m.id] ?: 0).coerceIn(0, m.images.size)
            val restantes = m.images.size + m.autres - publiees
            if (publiees > 0) put("pj", publiees)
            if (restantes > 0) put("pa", restantes)
        }
    }

    /** Les messages d'un mois, du plus récent au plus ancien ; au-delà de la taille permise, `-2`, `-3`… */
    private fun blocsDuMois(c: String, mois: String, messages: List<MessageSource>, pieces: Map<String, Int>): List<BlocClair> {
        val tries = messages.sortedWith(compareByDescending<MessageSource> { it.date }.thenBy { it.id })
        val parts = ArrayList<List<JsonObject>>()
        var courante = ArrayList<JsonObject>()
        var taille = 0
        for (m in tries) {
            val j = jsonMessage(m, pieces)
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

    // --- Images des MMS ----------------------------------------------------------------------

    /** 60 MMS les plus récents des 60 derniers jours (FINDAY.md section 16), au plus 5 images chacun et 60 en tout. */
    const val MMS_PIECES_MAX = 60
    const val JOURS_PIECES = 60
    const val IMAGES_PAR_MMS = 5
    const val PIECES_MAX = 60
    const val PIECE_COTE_MAX = 1024
    const val PIECE_OCTETS_MAX = 100 * 1024

    /**
     * Les blocs d'images passent après tous les blocs de texte (dont les priorités sont des
     * dates ou des valeurs proches du maximum) : un premier envoi montre d'abord les messages.
     * Entre images, les plus récentes d'abord.
     */
    private const val DECALAGE_PIECES = 10_000_000_000_000L

    fun prioritePiece(date: Long): Long = date - DECALAGE_PIECES

    /** Nom du bloc d'une image : « m123-0 ». */
    fun nomPiece(message: String, rang: Int): String = "$message-$rang"

    /**
     * MMS dont les images sont à publier, du plus récent au plus ancien : ceux de la
     * fenêtre qui ont au moins une image, dans la limite de [MMS_PIECES_MAX].
     */
    fun mmsAPublier(messages: List<MessageSource>, maintenant: Long): List<MessageSource> {
        val depuis = maintenant - JOURS_PIECES * 24L * 60 * 60 * 1000
        return messages
            .filter { it.mms && it.images.isNotEmpty() && it.date >= depuis }
            .distinctBy { it.id }
            .sortedWith(compareByDescending<MessageSource> { it.date }.thenBy { it.id })
            .take(MMS_PIECES_MAX)
    }

    /** Contenu clair d'un bloc `pieces` (JPEG en base64 standard, comme les vignettes de contacts). */
    fun jsonPiece(p: PieceSource): String = buildJsonObject {
        put("v", VERSION)
        put("id", p.message)
        put("r", p.rang)
        put("l", p.largeur)
        put("h", p.hauteur)
        put("j", Base64.getEncoder().encodeToString(p.jpeg))
    }.toString()

    // --- SMS programmés ----------------------------------------------------------------------

    /** Bloc `sms/programmes`, toujours publié, liste vide comprise : le web sait ainsi qu'il n'y a rien à attendre. */
    fun blocProgrammes(programmes: List<ProgrammeSource>): BlocClair {
        val json = buildJsonObject {
            put("v", VERSION)
            put(
                "programmes",
                JsonArray(
                    programmes.sortedWith(compareBy<ProgrammeSource> { it.quand }.thenBy { it.id }).map { p ->
                        buildJsonObject {
                            put("id", "p${p.id}")
                            put("a", JsonArray(adressesPubliees(p.adresses).map { JsonPrimitive(it) }))
                            put("t", p.texte)
                            put("q", p.quand)
                            if (p.sim != null) put("sim", p.sim)
                            if (p.conversation != null) put("c", p.conversation)
                        }
                    },
                ),
            )
        }.toString()
        // Juste après les noms de contacts : une liste courte, que le web montre dans la vue « Programmés ».
        return BlocClair("sms", "programmes", json, Long.MAX_VALUE - 500)
    }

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

    // --- Photos de contacts ------------------------------------------------------------------

    /**
     * Les vignettes sont de petites images (96 px, quelques Kio) : au-delà de
     * ces bornes, on laisse la photo de côté plutôt que de manger le quota du
     * compte (20 Mio, partagé avec les messages). 300 photos de 6 Kio pèsent
     * environ 3 Mio une fois en base64, deux fois (bloc puis chiffrement).
     */
    const val PHOTOS_MAX = 300
    const val PHOTO_OCTETS_MAX = 6_000
    const val PHOTOS_PAR_BLOC = 30

    /**
     * Blocs `photos/<i>` : 30 vignettes au plus par bloc, triées par premier
     * numéro pour que l'ajout d'une photo ne réécrive que les blocs décalés.
     * Un bloc de 30 photos de 6 Kio pèse environ 250 Kio, sous la limite.
     */
    fun blocsPhotos(photos: List<PhotoSource>): List<BlocClair> {
        val propres = photos
            .map { p -> PhotoSource(p.numeros.map(::adresseNormalisee).filter { it.isNotEmpty() }.distinct(), p.jpeg) }
            .filter { it.numeros.isNotEmpty() && it.jpeg.isNotEmpty() && it.jpeg.size <= PHOTO_OCTETS_MAX }
            .sortedBy { it.numeros.first() }
            .take(PHOTOS_MAX)
        return propres.chunked(PHOTOS_PAR_BLOC).mapIndexed { i, lot ->
            val json = buildJsonObject {
                put("v", VERSION)
                put(
                    "photos",
                    JsonArray(
                        lot.map { p ->
                            buildJsonObject {
                                put("t", JsonArray(p.numeros.map { JsonPrimitive(it) }))
                                put("j", Base64.getEncoder().encodeToString(p.jpeg))
                            }
                        },
                    ),
                )
            }.toString()
            // Après les noms : une liste sans vignettes reste lisible.
            BlocClair("photos", i.toString(), json, Long.MAX_VALUE - 1000 - i)
        }
    }

    // --- Appareil ----------------------------------------------------------------------------

    private const val NOM_SIM_MAX = 40

    /** Bloc `appareil/sim` : les SIM, pour que le web propose laquelle envoie le SMS. */
    fun blocSims(sims: List<SimSource>): BlocClair {
        val json = buildJsonObject {
            put("v", VERSION)
            put(
                "sims",
                JsonArray(
                    sims.sortedBy { it.emplacement }.map { s ->
                        buildJsonObject {
                            put("e", s.emplacement)
                            put("n", s.nom.trim().take(NOM_SIM_MAX))
                            if (!s.numero.isNullOrBlank()) put("t", adresseNormalisee(s.numero))
                            if (s.parDefaut) put("p", true)
                        }
                    },
                ),
            )
        }.toString()
        return BlocClair("appareil", "sim", json, Long.MAX_VALUE - 2000)
    }

    /**
     * Bloc `appareil/capacites` : ce que ce Finday sait faire sur commande du web,
     * et les rôles par défaut dont certaines actions dépendent. Le web s'en sert
     * pour ne pas proposer une action qui échouerait à coup sûr.
     */
    fun blocCapacites(actions: List<String>, smsParDefaut: Boolean, telephoneParDefaut: Boolean): BlocClair {
        val json = buildJsonObject {
            put("v", VERSION)
            put("actions", JsonArray(actions.map { JsonPrimitive(it) }))
            put("sms", smsParDefaut)
            put("telephone", telephoneParDefaut)
        }.toString()
        return BlocClair("appareil", "capacites", json, Long.MAX_VALUE - 2001)
    }

    fun empreinte(json: String): String = versHex(empreinteSha256(texteVersOctets(json))).take(40)
}
