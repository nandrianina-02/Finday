package com.finday.app.unichat.donnees

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Ce que montre la liste des discussions. Les réglages (sourdine, épingle,
 * archive, « non lu ») sont ceux du web, partagés entre mes appareils.
 */
data class ApercuDiscussion(
    val conversation: String,
    val dernier: JsonObject,
    val nonLus: Int,
    val epinglee: Boolean = false,
    val archivee: Boolean = false,
    val muette: Boolean = false,
    /** « Marquer comme non lu » : un point dans la liste jusqu'à la prochaine ouverture. */
    val marqueeNonLue: Boolean = false,
)

/**
 * La base d'un compte sur l'appareil : messages, personnes et groupes. Comme
 * sur le web (une base par compte), l'historique vit sur l'appareil, le
 * serveur ne le garde que le temps de le remettre.
 *
 * Un message est rangé dans la forme du web (MessageLocal, en JSON) : un
 * historique transmis par l'ordinateur s'y range tel quel, sans rien perdre
 * des champs que l'appli ne montre pas encore. Les champs qui servent aux
 * recherches ont en plus leur colonne.
 */
class Base(contexte: Context, compte: String) : SQLiteOpenHelper(contexte, "unichat-$compte.db", null, 1) {
    private val _version = MutableStateFlow(0L)
    /** Change à chaque écriture : les écrans relisent. */
    val version: StateFlow<Long> = _version.asStateFlow()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE messages (
                id TEXT PRIMARY KEY,
                conversation TEXT NOT NULL,
                de TEXT NOT NULL,
                le INTEGER NOT NULL,
                lu INTEGER NOT NULL DEFAULT 1,
                indechiffrable INTEGER NOT NULL DEFAULT 0,
                contenu TEXT NOT NULL
            )""",
        )
        db.execSQL("CREATE INDEX messages_conversation ON messages (conversation, le)")
        db.execSQL("CREATE TABLE personnes (id TEXT PRIMARY KEY, contenu TEXT NOT NULL)")
        db.execSQL("CREATE TABLE groupes (id TEXT PRIMARY KEY, contenu TEXT NOT NULL)")
        db.execSQL("CREATE TABLE conversations (id TEXT PRIMARY KEY, contenu TEXT NOT NULL)")
        db.execSQL("CREATE TABLE reglages (cle TEXT PRIMARY KEY, valeur TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, ancienne: Int, nouvelle: Int) = Unit

    fun signaler() {
        // Incrément atomique : deux écritures signalées au même instant depuis deux fils donnaient
        // la même valeur, et la seconde ne relançait aucune lecture (écran en retard d'un message).
        _version.update { it + 1 }
    }

    // --- Fermeture sans risque ----------------------------------------------------------
    //
    // Une base se ferme alors que d'autres la tiennent encore : écrans qui finissent une
    // lecture, actions lancées sur la portée de l'application, travaux du compte qui n'ont pas
    // encore rendu la main. SQLite rejette toute instruction sur une connexion fermée
    // (IllegalStateException), même au milieu d'une transaction. Chaque opération compte donc
    // comme un usage, et la fermeture attend qu'il n'y en ait plus aucun. Une opération qui
    // arrive après coup rouvre la base (comportement de SQLiteOpenHelper) le temps de s'exécuter,
    // puis la referme : elle aboutit au lieu de planter.

    private val verrouUsages = Any()
    private var usages = 0
    private var fermetureDemandee = false

    private inline fun <T> utiliser(bloc: () -> T): T {
        synchronized(verrouUsages) { usages++ }
        try {
            return bloc()
        } finally {
            synchronized(verrouUsages) {
                usages--
                if (usages == 0 && fermetureDemandee) fermerConnexion()
            }
        }
    }

    /** Appelée sous [verrouUsages] : aucune opération ne peut commencer pendant la fermeture. */
    private fun fermerConnexion() {
        super.close()
    }

    /**
     * Ferme la base dès qu'aucune opération n'est en cours, tout de suite s'il n'y en a pas.
     * Sans attente : l'appelant n'est jamais bloqué par une lecture d'un autre fil.
     */
    override fun close() {
        synchronized(verrouUsages) {
            fermetureDemandee = true
            if (usages == 0) fermerConnexion()
        }
    }

    /**
     * Contenu rangé, relu. Une ligne illisible (historique importé abîmé, écriture coupée)
     * est traitée comme absente : elle ne doit ni faire échouer l'application d'un lot du
     * journal, ni vider tout un écran.
     */
    private fun lire(contenu: String?): JsonObject? =
        contenu?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }

    // --- Messages -------------------------------------------------------------------

    fun message(id: String): JsonObject? = utiliser {
        readableDatabase.rawQuery("SELECT contenu FROM messages WHERE id = ?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) lire(c.getString(0)) else null
        }
    }

    /** [db] : la connexion d'une transaction en cours ; sinon celle de la base, prise une fois l'usage compté. */
    fun ecrireMessage(m: JsonObject, db: SQLiteDatabase? = null) = utiliser {
        val valeurs = ContentValues().apply {
            put("id", m.texte("id"))
            put("conversation", m.texte("conversation"))
            put("de", m.texte("de"))
            put("le", (m["le"] as? JsonPrimitive)?.longOrNull ?: 0L)
            put("lu", if ((m["lu"] as? JsonPrimitive)?.booleanOrNull == false) 0 else 1)
            put("indechiffrable", if ((m["indechiffrable"] as? JsonPrimitive)?.booleanOrNull == true) 1 else 0)
            put("contenu", m.toString())
        }
        (db ?: writableDatabase).insertWithOnConflict("messages", null, valeurs, SQLiteDatabase.CONFLICT_REPLACE)
        Unit
    }

    fun supprimerMessage(id: String) = utiliser {
        writableDatabase.delete("messages", "id = ?", arrayOf(id))
        Unit
    }

    /** Les derniers messages d'une discussion, du plus ancien au plus récent. */
    fun messages(conversation: String, limite: Int = 500): List<JsonObject> = utiliser {
        readableDatabase.rawQuery(
            "SELECT contenu FROM (SELECT contenu, le FROM messages WHERE conversation = ? ORDER BY le DESC LIMIT ?) ORDER BY le",
            arrayOf(conversation, limite.toString()),
        ).use { c -> buildList<JsonObject> { while (c.moveToNext()) lire(c.getString(0))?.let { add(it) } } }
    }

    /**
     * Une ligne par discussion : son dernier message et ses non-lus. Les
     * épinglées d'abord, puis la plus récente en haut. Une discussion effacée
     * (sans être supprimée) reste dans la liste, à la date de l'effacement.
     */
    fun discussions(moi: String, maintenant: Long = System.currentTimeMillis()): List<ApercuDiscussion> = utiliser {
        val reglages = HashMap<String, JsonObject>()
        readableDatabase.rawQuery("SELECT id, contenu FROM conversations", null).use { c ->
            while (c.moveToNext()) lire(c.getString(1))?.let { reglages[c.getString(0)] = it }
        }
        fun avecReglages(a: ApercuDiscussion): ApercuDiscussion {
            val r = reglages[a.conversation]?.objet("reglages") ?: return a
            val muet = r.entier("muetJusqua")
            return a.copy(
                epinglee = r.vrai("epingle"),
                archivee = r.vrai("archive"),
                muette = muet != null && muet > maintenant,
                marqueeNonLue = r.vrai("nonLu"),
            )
        }
        val parMessages = discussionsDesMessages(moi)
        val presentes = parMessages.map { it.conversation }.toSet()
        val videes = reglages.values.filter { it.texte("id") !in presentes && it.entier("videeLe") != null }.map { c ->
            ApercuDiscussion(c.texte("id"), buildJsonObject {
                put("id", "")
                put("conversation", c.texte("id"))
                put("de", "")
                put("texte", "")
                put("type", "texte")
                put("le", c.entier("videeLe") ?: 0L)
            }, 0)
        }
        (parMessages + videes).map(::avecReglages)
            .sortedWith(compareByDescending<ApercuDiscussion> { it.epinglee }.thenByDescending { it.dernier.entier("le") ?: 0L })
    }

    private fun discussionsDesMessages(moi: String): List<ApercuDiscussion> {
        val nonLus = HashMap<String, Int>()
        readableDatabase.rawQuery("SELECT conversation, COUNT(*) FROM messages WHERE lu = 0 AND de <> ? GROUP BY conversation", arrayOf(moi)).use { c ->
            while (c.moveToNext()) nonLus[c.getString(0)] = c.getInt(1)
        }
        return readableDatabase.rawQuery(
            """SELECT m.conversation, m.contenu FROM messages m
               JOIN (SELECT conversation, MAX(le) AS le FROM messages GROUP BY conversation) d
                 ON d.conversation = m.conversation AND d.le = m.le
               ORDER BY m.le DESC""",
            null,
        ).use { c ->
            val vues = HashSet<String>()
            buildList<ApercuDiscussion> {
                while (c.moveToNext()) {
                    // Deux messages à la même milliseconde : un seul représente la discussion.
                    if (!vues.add(c.getString(0))) continue
                    lire(c.getString(1))?.let { add(ApercuDiscussion(c.getString(0), it, nonLus[c.getString(0)] ?: 0)) }
                }
            }
        }
    }

    /**
     * Mes messages pas encore partis, du plus ancien au plus récent : ils
     * partent dès que la connexion revient. L'état vit dans le contenu (forme
     * du web) ; le filtre SQL dégrossit, la lecture tranche.
     */
    fun enAttente(moi: String): List<JsonObject> = utiliser {
        readableDatabase.rawQuery("SELECT contenu FROM messages WHERE de = ? AND contenu LIKE '%\"attente\"%' ORDER BY le", arrayOf(moi)).use { c ->
            buildList<JsonObject> { while (c.moveToNext()) lire(c.getString(0))?.let { add(it) } }
        }.filter { it.texteOuNul("etat") == "attente" }
    }

    /** Messages reçus pas encore lus, du plus ancien au plus récent : ce que la notification d'un réveil annonce. */
    fun nonLus(moi: String): List<JsonObject> = utiliser {
        readableDatabase.rawQuery("SELECT contenu FROM messages WHERE lu = 0 AND de <> ? ORDER BY le", arrayOf(moi)).use { c ->
            buildList<JsonObject> { while (c.moveToNext()) lire(c.getString(0))?.let { add(it) } }
        }
    }

    /** Messages reçus d'une discussion marqués lus sur cet appareil ; rend leurs identifiants et auteurs. */
    fun marquerLus(conversation: String, moi: String): List<Pair<String, String>> = utiliser {
        val db = writableDatabase
        val lus = db.rawQuery("SELECT id, de, contenu FROM messages WHERE conversation = ? AND lu = 0 AND de <> ?", arrayOf(conversation, moi)).use { c ->
            buildList<Triple<String, String, JsonObject>> { while (c.moveToNext()) lire(c.getString(2))?.let { add(Triple(c.getString(0), c.getString(1), it)) } }
        }
        if (lus.isEmpty()) return@utiliser emptyList<Pair<String, String>>()
        db.beginTransaction()
        try {
            lus.forEach { (_, _, m) -> ecrireMessage(m.avec("lu", true), db) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        signaler()
        lus.map { it.first to it.second }
    }

    // --- Personnes, groupes, discussions, réglages --------------------------------------

    private fun lireObjet(table: String, id: String): JsonObject? = utiliser {
        readableDatabase.rawQuery("SELECT contenu FROM $table WHERE id = ?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) lire(c.getString(0)) else null
        }
    }

    private fun ecrireObjet(table: String, id: String, contenu: JsonObject) = utiliser {
        writableDatabase.insertWithOnConflict(table, null, ContentValues().apply {
            put("id", id)
            put("contenu", contenu.toString())
        }, SQLiteDatabase.CONFLICT_REPLACE)
        Unit
    }

    fun personne(id: String) = lireObjet("personnes", id)
    fun ecrirePersonne(p: JsonObject) = ecrireObjet("personnes", p.texte("id"), p)
    fun groupe(id: String) = lireObjet("groupes", id)
    fun ecrireGroupe(g: JsonObject) = ecrireObjet("groupes", g.texte("id"), g)
    fun conversation(id: String) = lireObjet("conversations", id)

    /**
     * Un réglage de discussion, reçu de mes autres appareils ou décidé ici
     * (appliquerPreference du web) : effacement des messages jusqu'à une
     * date, retrait de la liste, sourdine, épingle, archive, « non lu ».
     */
    fun appliquerPreference(conversation: String, p: JsonObject) = utiliser {
        val db = writableDatabase
        p.entier("effaceAvant")?.let { avant ->
            // Un message pas encore parti n'a pas d'heure définitive : on le garde.
            val ids = db.rawQuery("SELECT id, contenu FROM messages WHERE conversation = ? AND le <= ?", arrayOf(conversation, avant.toString())).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        if (lire(c.getString(1))?.texteOuNul("etat") != "attente") add(c.getString(0))
                    }
                }
            }
            ids.forEach { db.delete("messages", "id = ?", arrayOf(it)) }
        }
        if (p.vrai("supprimee")) {
            db.delete("conversations", "id = ?", arrayOf(conversation))
            return@utiliser
        }
        val existante = conversation(conversation) ?: buildJsonObject { put("id", conversation) }
        var reglages = existante.objet("reglages") ?: JsonObject(emptyMap())
        for (cle in listOf("muetJusqua", "favori", "archive", "epingle", "nonLu")) {
            if (cle in p) reglages = reglages.avec(cle, p[cle])
        }
        var c = existante.avec("reglages", reglages)
        p.entier("effaceAvant")?.let { c = c.avec("videeLe", it) }
        ecrireConversation(c)
    }

    /** Heure du dernier message d'une discussion, 0 si elle n'en a pas. */
    fun dernierLe(conversation: String): Long = utiliser {
        readableDatabase.rawQuery("SELECT MAX(le) FROM messages WHERE conversation = ?", arrayOf(conversation)).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L
        }
    }
    fun ecrireConversation(c: JsonObject) = ecrireObjet("conversations", c.texte("id"), c)

    fun reglage(cle: String): String? = utiliser {
        readableDatabase.rawQuery("SELECT valeur FROM reglages WHERE cle = ?", arrayOf(cle)).use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }

    fun ecrireReglage(cle: String, valeur: String) = utiliser {
        writableDatabase.insertWithOnConflict("reglages", null, ContentValues().apply {
            put("cle", cle)
            put("valeur", valeur)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        Unit
    }

    // --- Sauvegarde, recherche, suppression locales ---------------------------------------

    /**
     * Les messages à sauvegarder, du plus ancien au plus récent. Ceux qui n'ont
     * pas encore quitté l'appareil (file d'envoi) et les illisibles n'ont rien à
     * garder : restaurés ailleurs, les premiers partiraient en double.
     */
    fun messagesASauvegarder(): List<JsonObject> = utiliser {
        readableDatabase.rawQuery("SELECT contenu FROM messages WHERE indechiffrable = 0 ORDER BY le", null).use { c ->
            buildList<JsonObject> { while (c.moveToNext()) lire(c.getString(0))?.let { add(it) } }
        }.filter { it.texteOuNul("etat") != "attente" }
    }

    /**
     * Range des messages sauvegardés : rend (ajoutés, déjà présents). Un identifiant
     * connu n'est jamais réécrit (restauration sans doublon). [remplacer] vide
     * d'abord les messages de la base. Les messages restaurés sont marqués lus :
     * ce ne sont pas de nouveaux messages.
     */
    fun restaurerMessages(messages: List<JsonObject>, remplacer: Boolean): Pair<Int, Int> {
        var ajoutes = 0
        var doublons = 0
        transaction {
            val db = writableDatabase
            // Les messages encore en file d'envoi ne sont dans aucune sauvegarde : les effacer les perdrait.
            if (remplacer) db.delete("messages", "contenu NOT LIKE ?", arrayOf("%\"etat\":\"attente\"%"))
            for (m in messages) {
                val id = m.texteOuNul("id")
                val le = m.entier("le")
                if (id.isNullOrEmpty() || le == null || m.texte("conversation").isEmpty() || m.texte("de").isEmpty()) continue
                val existe = db.rawQuery("SELECT 1 FROM messages WHERE id = ?", arrayOf(id)).use { it.moveToFirst() }
                if (existe) {
                    doublons++
                } else {
                    ecrireMessage(m.avec("lu", true), db)
                    ajoutes++
                }
            }
        }
        signaler()
        return ajoutes to doublons
    }

    /**
     * Messages dont le texte contient [requete], du plus récent au plus ancien.
     * Le texte vit dans le JSON : un filtre SQL dégrossit quand la requête s'écrit
     * sans échappement JSON (ASCII simple), la lecture tranche toujours.
     */
    fun rechercher(requete: String, limite: Int): List<JsonObject> = utiliser {
        val q = requete.trim()
        if (q.isEmpty()) return@utiliser emptyList<JsonObject>()
        val filtrable = q.all { it.code in 32..126 && it != '"' && it != '\\' }
        val curseur = if (filtrable) {
            val motif = "%" + q.replace("%", "\\%").replace("_", "\\_") + "%"
            readableDatabase.rawQuery("SELECT contenu FROM messages WHERE contenu LIKE ? ESCAPE '\\' ORDER BY le DESC", arrayOf(motif))
        } else {
            readableDatabase.rawQuery("SELECT contenu FROM messages ORDER BY le DESC", null)
        }
        curseur.use { c ->
            buildList<JsonObject> {
                while (size < limite && c.moveToNext()) {
                    val m = lire(c.getString(0)) ?: continue
                    val type = m.texteOuNul("type")
                    if ((type == null || type == "texte") && !m.vrai("supprime") && !m.vrai("indechiffrable") &&
                        m.texte("texte").contains(q, ignoreCase = true)
                    ) {
                        add(m)
                    }
                }
            }
        }
    }

    /**
     * Retire la discussion de cet appareil seulement : ses messages et, si elle
     * avait été « effacée » avant, la date d'effacement qui la maintenait dans la
     * liste. Aucune préférence n'est envoyée aux autres appareils (contrairement
     * à appliquerPreference). Les réglages (sourdine, épingle) restent.
     */
    fun supprimerConversationLocale(conversation: String) {
        transaction {
            writableDatabase.delete("messages", "conversation = ?", arrayOf(conversation))
            conversation(conversation)?.takeIf { "videeLe" in it }?.let { ecrireConversation(it.avec("videeLe", null)) }
        }
        signaler()
    }

    /** Vrai si la sourdine de la discussion court encore. */
    fun muette(conversation: String, maintenant: Long = System.currentTimeMillis()): Boolean =
        (conversation(conversation)?.objet("reglages")?.entier("muetJusqua") ?: 0L) > maintenant


    /** Plusieurs écritures d'un coup : un lot du journal se range entièrement, ou pas du tout. */
    fun <T> transaction(bloc: () -> T): T = utiliser {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val r = bloc()
            db.setTransactionSuccessful()
            r
        } finally {
            db.endTransaction()
        }
    }
}
