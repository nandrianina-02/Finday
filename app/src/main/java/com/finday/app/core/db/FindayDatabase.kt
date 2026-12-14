package com.finday.app.core.db

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import com.finday.app.R
import com.finday.app.core.system.Language
import java.util.Locale
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/*
 * Base propre à Finday (CDC 16) : uniquement ce que le système ne stocke pas.
 * Les SMS, appels et contacts restent dans les fournisseurs Android ; on ne
 * les duplique pas ici.
 */

/** État d'une conversation propre à Finday : épinglage, archivage, spam. */
@Entity(tableName = "thread_meta")
data class ThreadMeta(
    @PrimaryKey val threadId: Long,
    val pinned: Boolean = false,
    val pinnedAt: Long = 0L,
    val archived: Boolean = false,
    val spam: Boolean = false,
    /** Notifications coupées jusqu'à cette date (ms) ; Long.MAX_VALUE = toujours ; 0 = actives. */
    @ColumnInfo(defaultValue = "0") val muteUntil: Long = 0L,
    /** Conversation privée : cachée de la liste, visible après authentification. */
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
)

/** Brouillon chiffré par la clé du Keystore (CDC 17). */
@Entity(tableName = "draft")
data class Draft(
    /** Identifiant de conversation, ou « a:<adresse> » pour une conversation pas encore créée. */
    @PrimaryKey val key: String,
    val cipherText: String,
    val updatedAt: Long,
)

/** Catégorie corrigée par l'utilisateur pour un expéditeur (CDC 6). */
@Entity(tableName = "sender_category")
data class SenderCategory(
    @PrimaryKey val addressKey: String,
    val category: String,
)

/** Réponses rapides, modèles et messages de rejet d'appel (CDC 7, 4 bis). */
@Entity(tableName = "quick_reply")
data class QuickReply(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** « reply », « template » ou « reject ». */
    val kind: String,
    val text: String,
    val position: Int = 0,
)

/** Mot surveillé par le filtre anti-spam local (CDC 6). */
@Entity(tableName = "spam_word")
data class SpamWord(@PrimaryKey val word: String)

/**
 * Numéro bloqué par Finday quand le blocage système n'est pas accessible
 * (Finday n'a ni le rôle SMS ni le rôle Téléphone).
 */
@Entity(tableName = "local_block")
data class LocalBlock(
    @PrimaryKey val addressKey: String,
    val display: String,
    val addedAt: Long,
)

@Entity(tableName = "search_history")
data class SearchEntry(
    @PrimaryKey val query: String,
    val at: Long,
)

@Dao
interface ThreadMetaDao {
    @Query("SELECT * FROM thread_meta")
    fun observeAll(): Flow<List<ThreadMeta>>

    @Query("SELECT * FROM thread_meta WHERE threadId = :id")
    suspend fun get(id: Long): ThreadMeta?

    @Upsert
    suspend fun upsert(meta: ThreadMeta)

    @Query("DELETE FROM thread_meta WHERE threadId IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("SELECT * FROM thread_meta")
    suspend fun all(): List<ThreadMeta>
}

@Dao
interface DraftDao {
    @Query("SELECT * FROM draft")
    fun observeAll(): Flow<List<Draft>>

    @Query("SELECT * FROM draft WHERE `key` = :key")
    suspend fun get(key: String): Draft?

    @Upsert
    suspend fun upsert(draft: Draft)

    @Query("DELETE FROM draft WHERE `key` = :key")
    suspend fun delete(key: String)
}

@Dao
interface SenderCategoryDao {
    @Query("SELECT * FROM sender_category")
    fun observeAll(): Flow<List<SenderCategory>>

    @Query("SELECT * FROM sender_category")
    suspend fun all(): List<SenderCategory>

    @Upsert
    suspend fun upsert(value: SenderCategory)

    @Query("DELETE FROM sender_category")
    suspend fun clear()
}

@Dao
interface QuickReplyDao {
    @Query("SELECT * FROM quick_reply WHERE kind = :kind ORDER BY position, id")
    fun observe(kind: String): Flow<List<QuickReply>>

    @Query("SELECT * FROM quick_reply WHERE kind = :kind ORDER BY position, id")
    suspend fun list(kind: String): List<QuickReply>

    @Query("SELECT * FROM quick_reply ORDER BY kind, position, id")
    suspend fun all(): List<QuickReply>

    @Insert
    suspend fun insert(value: QuickReply): Long

    @Upsert
    suspend fun upsert(value: QuickReply)

    @Query("DELETE FROM quick_reply WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface SpamWordDao {
    @Query("SELECT * FROM spam_word ORDER BY word")
    fun observeAll(): Flow<List<SpamWord>>

    @Query("SELECT * FROM spam_word")
    suspend fun all(): List<SpamWord>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(value: SpamWord)

    @Query("DELETE FROM spam_word WHERE word = :word")
    suspend fun delete(word: String)
}

@Dao
interface LocalBlockDao {
    @Query("SELECT * FROM local_block ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<LocalBlock>>

    @Query("SELECT * FROM local_block")
    suspend fun all(): List<LocalBlock>

    @Upsert
    suspend fun upsert(value: LocalBlock)

    @Query("DELETE FROM local_block WHERE addressKey = :key")
    suspend fun delete(key: String)
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY at DESC LIMIT 12")
    fun observeRecent(): Flow<List<SearchEntry>>

    @Upsert
    suspend fun upsert(value: SearchEntry)

    @Query("DELETE FROM search_history WHERE `query` = :query")
    suspend fun delete(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clear()
}

/**
 * Message programmé (envoi différé à une date choisie). Le texte est
 * chiffré par la clé du Keystore, comme les brouillons (CDC 17).
 */
@Entity(tableName = "scheduled_message")
data class ScheduledMessage(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val threadId: Long,
    /** Destinataires séparés par « | ». */
    val addresses: String,
    val cipherText: String,
    val subscriptionId: Int,
    /** Heure d'envoi prévue, en millisecondes. */
    val at: Long,
    val createdAt: Long,
    /**
     * « pending », « sending » (réservé par un envoi en cours, voir
     * [ScheduledDao.reserver]), « sent » ou « failed ».
     */
    val state: String = "pending",
)

@Dao
interface ScheduledDao {
    @Query("SELECT * FROM scheduled_message WHERE state != 'sent' ORDER BY at")
    fun observeOpen(): Flow<List<ScheduledMessage>>

    @Query("SELECT * FROM scheduled_message WHERE state = 'pending' ORDER BY at")
    suspend fun pending(): List<ScheduledMessage>

    @Query("SELECT * FROM scheduled_message WHERE id = :id")
    suspend fun get(id: Long): ScheduledMessage?

    @Insert
    suspend fun insert(value: ScheduledMessage): Long

    @Upsert
    suspend fun upsert(value: ScheduledMessage)

    @Query("DELETE FROM scheduled_message WHERE id = :id")
    suspend fun delete(id: Long)

    /**
     * Réserve le message pour l'envoyer : une seule requête, atomique pour
     * SQLite. Rend 0 si un autre chemin (alarme, changement d'heure, bouton
     * « Envoyer maintenant ») l'a déjà pris : il ne doit pas partir deux fois.
     */
    @Query("UPDATE scheduled_message SET state = 'sending' WHERE id = :id AND state IN ('pending', 'failed')")
    suspend fun reserver(id: Long): Int

    /** Change l'état sans recréer une ligne supprimée entre-temps (message annulé pendant l'envoi). */
    @Query("UPDATE scheduled_message SET state = :state WHERE id = :id")
    suspend fun setState(id: Long, state: String)

    /** Envois interrompus par la mort du processus : on ne sait pas s'ils sont partis, ils sont montrés en échec. */
    @Query("UPDATE scheduled_message SET state = 'failed' WHERE state = 'sending'")
    suspend fun envoisInterrompus(): Int
}

/** Message marqué comme important. Le texte est copié, chiffré : il reste lisible même si le SMS est supprimé. */
@Entity(tableName = "starred_message")
data class StarredMessage(
    /** Clé du message (« s123 » pour un SMS, « m45 » pour un MMS). */
    @PrimaryKey val key: String,
    val threadId: Long,
    val address: String,
    val cipherText: String,
    val date: Long,
    val outgoing: Boolean,
    val starredAt: Long,
)

/** Rappel « Me rappeler de rappeler » posé sur un numéro. */
@Entity(tableName = "call_reminder")
data class CallReminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val number: String,
    val at: Long,
    val createdAt: Long,
)

@Dao
interface StarredDao {
    @Query("SELECT * FROM starred_message ORDER BY starredAt DESC")
    fun observeAll(): Flow<List<StarredMessage>>

    @Query("SELECT `key` FROM starred_message")
    fun observeKeys(): Flow<List<String>>

    @Upsert
    suspend fun upsert(value: StarredMessage)

    @Query("DELETE FROM starred_message WHERE `key` = :key")
    suspend fun delete(key: String)

    @Query("SELECT * FROM starred_message")
    suspend fun all(): List<StarredMessage>
}

@Dao
interface CallReminderDao {
    @Query("SELECT * FROM call_reminder ORDER BY at")
    fun observeAll(): Flow<List<CallReminder>>

    @Query("SELECT * FROM call_reminder ORDER BY at")
    suspend fun all(): List<CallReminder>

    @Query("SELECT * FROM call_reminder WHERE id = :id")
    suspend fun get(id: Long): CallReminder?

    @Insert
    suspend fun insert(value: CallReminder): Long

    @Query("DELETE FROM call_reminder WHERE id = :id")
    suspend fun delete(id: Long)
}

/**
 * Journal des appels voix par Internet (lot 3). Le système ne connaît pas ces
 * appels : ils ne sont pas dans le journal GSM, donc Finday les garde ici, à
 * côté, pour les mêler au journal par date. Le nom est celui affiché au moment
 * de l'appel ; rien de tout cela n'est écrit dans les journaux techniques.
 */
@Entity(tableName = "appel_internet")
data class AppelInternetJournal(
    /** Identifiant de l'appel : un même appel rejoué par une resynchronisation ne s'inscrit qu'une fois. */
    @PrimaryKey val id: String,
    val utilisateurId: String,
    val nom: String,
    val sortant: Boolean,
    /** « manque », « refuse », « termine » ou « echec » (IssueAppel). */
    val issue: String,
    val date: Long,
    val dureeSecondes: Long = 0L,
    val octetsEnvoyes: Long = 0L,
    val octetsRecus: Long = 0L,
    /** Manqué et pas encore vu dans l'onglet Appels : alimente la pastille. */
    @ColumnInfo(defaultValue = "0") val nouveau: Boolean = false,
)

@Dao
interface AppelInternetDao {
    @Query("SELECT * FROM appel_internet ORDER BY date DESC LIMIT :limite")
    fun observe(limite: Int): Flow<List<AppelInternetJournal>>

    @Query("SELECT COUNT(*) FROM appel_internet WHERE nouveau = 1")
    fun observeNouveaux(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun inserer(value: AppelInternetJournal): Long

    @Query("UPDATE appel_internet SET nouveau = 0 WHERE nouveau = 1")
    suspend fun marquerVus()

    @Query("DELETE FROM appel_internet WHERE id IN (:ids)")
    suspend fun supprimer(ids: List<String>)

    /** Appels avec un compte, pour son historique détaillé. */
    @Query("SELECT * FROM appel_internet WHERE utilisateurId = :utilisateurId ORDER BY date DESC")
    fun observePour(utilisateurId: String): Flow<List<AppelInternetJournal>>

    @Query("DELETE FROM appel_internet WHERE utilisateurId = :utilisateurId")
    suspend fun supprimerPour(utilisateurId: String): Int
}

/**
 * Enregistrement d'appel gardé sur le téléphone, jamais envoyé nulle part. Le
 * fichier audio n'est pas dans la base : seul son emplacement l'est (chemin du
 * dossier de Finday, ou « content:// » d'un dossier choisi par la personne).
 */
@Entity(tableName = "enregistrement")
data class Enregistrement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Nom affiché au moment de l'enregistrement (contact, compte Internet ou numéro). */
    override val nom: String,
    /** Numéro de téléphone, ou identifiant du compte pour un appel Internet ; vide si masqué. */
    override val numero: String,
    /** Identifiant du contact du répertoire, null s'il n'y en a pas. */
    val contactId: Long? = null,
    /** Code de [com.finday.app.core.enregistrement.TypeEnregistrement]. */
    val type: String,
    val sortant: Boolean,
    /** Début de l'appel enregistré, en millisecondes. */
    val debut: Long,
    val dureeSecondes: Long,
    val taille: Long,
    val emplacement: String,
) : com.finday.app.core.enregistrement.Recherchable

@Dao
interface EnregistrementDao {
    @Query("SELECT * FROM enregistrement ORDER BY debut DESC")
    fun observeTous(): Flow<List<Enregistrement>>

    @Query("SELECT * FROM enregistrement WHERE id = :id")
    suspend fun get(id: Long): Enregistrement?

    @Insert
    suspend fun inserer(value: Enregistrement): Long

    @Query("DELETE FROM enregistrement WHERE id = :id")
    suspend fun supprimer(id: Long)
}

/**
 * Recharge envoyée depuis Finday : opérateur, ce qui a été rechargé, date et
 * issue. Jamais le code de la carte ni le texte de la réponse USSD (CDC 17).
 */
@Entity(tableName = "recharge")
data class RechargeJournal(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Nom de [com.finday.app.core.util.Operator] : YAS, ORANGE ou AIRTEL. */
    val operateur: String,
    /** Nom de [com.finday.app.data.recharge.TypeRecharge]. */
    val type: String,
    /** Nom de l'offre achetée ; vide pour une recharge par carte. */
    val offre: String,
    val date: Long,
    /**
     * Issue de la recharge, un code de [com.finday.app.data.recharge.IssueRecharge] ;
     * null quand la réponse s'est affichée dans la fenêtre d'Android. La colonne
     * garde son nom pour ne pas changer le schéma ; elle contenait le texte de la
     * réponse avant la version 7, effacé par [MIGRATION_6_7].
     */
    val reponse: String? = null,
)

@Dao
interface RechargeDao {
    @Query("SELECT * FROM recharge ORDER BY date DESC")
    fun observeTout(): Flow<List<RechargeJournal>>

    @Insert
    suspend fun inserer(value: RechargeJournal): Long

    /** Ne garde que les [garder] plus récentes : un historique, pas une archive. */
    @Query("DELETE FROM recharge WHERE id NOT IN (SELECT id FROM recharge ORDER BY date DESC LIMIT :garder)")
    suspend fun elaguer(garder: Int)

    @Query("DELETE FROM recharge")
    suspend fun toutEffacer()
}

@Database(
    entities = [
        ThreadMeta::class, Draft::class, SenderCategory::class, QuickReply::class,
        SpamWord::class, LocalBlock::class, SearchEntry::class, ScheduledMessage::class,
        StarredMessage::class, CallReminder::class, AppelInternetJournal::class,
        Enregistrement::class, RechargeJournal::class,
    ],
    version = 7,
    exportSchema = false,
)
abstract class FindayDatabase : RoomDatabase() {
    abstract fun threadMeta(): ThreadMetaDao
    abstract fun drafts(): DraftDao
    abstract fun senderCategories(): SenderCategoryDao
    abstract fun quickReplies(): QuickReplyDao
    abstract fun spamWords(): SpamWordDao
    abstract fun localBlocks(): LocalBlockDao
    abstract fun searchHistory(): SearchHistoryDao
    abstract fun scheduled(): ScheduledDao
    abstract fun starred(): StarredDao
    abstract fun callReminders(): CallReminderDao
    abstract fun appelsInternet(): AppelInternetDao
    abstract fun enregistrements(): EnregistrementDao
    abstract fun recharges(): RechargeDao

    companion object {
        fun create(context: Context): FindayDatabase =
            Room.databaseBuilder(context, FindayDatabase::class.java, "finday.db")
                .addCallback(object : Callback() {
                    // Quelques réponses prêtes à l'emploi, modifiables dans les paramètres,
                    // écrites dans la langue de Finday ou de l'appareil (CDC 15).
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        reponsesParDefaut(context).forEachIndexed { i, (kind, text) ->
                            db.execSQL(
                                "INSERT INTO quick_reply (kind, text, position) VALUES (?, ?, ?)",
                                arrayOf<Any>(kind, text, i),
                            )
                        }
                    }
                })
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .build()

        /** Genre et texte des réponses par défaut, dans l'ordre où elles s'affichent. */
        internal val REPONSES_PAR_DEFAUT = listOf(
            "reply" to R.string.donnees_rapide_arrive,
            "reply" to R.string.donnees_rapide_rappelle,
            "reply" to R.string.donnees_rapide_merci,
            "reply" to R.string.donnees_rapide_occupe,
            "template" to R.string.donnees_modele_en_route,
            "template" to R.string.donnees_modele_rappeler,
            "reject" to R.string.donnees_rejet_rappelle,
            "reject" to R.string.donnees_rejet_reunion,
            "reject" to R.string.donnees_rejet_route,
        )

        /**
         * La base est créée depuis le contexte de l'application, qui ne suit pas
         * toujours la langue choisie dans Finday (avant Android 13 notamment) : on
         * lit les textes dans un contexte réglé sur cette langue, sinon sur celle
         * de l'appareil.
         */
        private fun reponsesParDefaut(context: Context): List<Pair<String, String>> {
            val tag = runCatching { Language.current(context) }.getOrDefault(Language.SYSTEM)
            val res = if (tag.isEmpty()) {
                context.resources
            } else {
                val config = Configuration(context.resources.configuration)
                config.setLocales(LocaleList(Locale.forLanguageTag(tag)))
                context.createConfigurationContext(config).resources
            }
            return REPONSES_PAR_DEFAUT.map { (kind, id) -> kind to res.getString(id) }
        }
    }
}

/** Version 2 : messages programmés. Les données existantes sont conservées. */
private val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `scheduled_message` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `threadId` INTEGER NOT NULL, " +
                "`addresses` TEXT NOT NULL, `cipherText` TEXT NOT NULL, `subscriptionId` INTEGER NOT NULL, " +
                "`at` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `state` TEXT NOT NULL)",
        )
    }
}

/** Version 3 : sourdine et conversations privées, messages importants, rappels d'appel. */
private val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `thread_meta` ADD COLUMN `muteUntil` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `thread_meta` ADD COLUMN `hidden` INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `starred_message` (`key` TEXT NOT NULL, `threadId` INTEGER NOT NULL, " +
                "`address` TEXT NOT NULL, `cipherText` TEXT NOT NULL, `date` INTEGER NOT NULL, `outgoing` INTEGER NOT NULL, " +
                "`starredAt` INTEGER NOT NULL, PRIMARY KEY(`key`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `call_reminder` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`number` TEXT NOT NULL, `at` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
        )
    }
}

/** Version 4 : journal des appels Internet. */
private val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `appel_internet` (`id` TEXT NOT NULL, `utilisateurId` TEXT NOT NULL, " +
                "`nom` TEXT NOT NULL, `sortant` INTEGER NOT NULL, `issue` TEXT NOT NULL, `date` INTEGER NOT NULL, " +
                "`dureeSecondes` INTEGER NOT NULL, `octetsEnvoyes` INTEGER NOT NULL, `octetsRecus` INTEGER NOT NULL, " +
                "`nouveau` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))",
        )
    }
}

/** Création de la table des enregistrements ; une constante pour que le test la compare à l'entité. */
internal const val SQL_CREER_ENREGISTREMENT =
    "CREATE TABLE IF NOT EXISTS `enregistrement` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
        "`nom` TEXT NOT NULL, `numero` TEXT NOT NULL, `contactId` INTEGER, `type` TEXT NOT NULL, " +
        "`sortant` INTEGER NOT NULL, `debut` INTEGER NOT NULL, `dureeSecondes` INTEGER NOT NULL, " +
        "`taille` INTEGER NOT NULL, `emplacement` TEXT NOT NULL)"

/** Version 5 : enregistrements d'appel. Les données existantes sont conservées. */
internal val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(SQL_CREER_ENREGISTREMENT)
    }
}

/** Création de la table de l'historique des recharges ; une constante pour que le test la compare à l'entité. */
internal const val SQL_CREER_RECHARGE =
    "CREATE TABLE IF NOT EXISTS `recharge` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
        "`operateur` TEXT NOT NULL, `type` TEXT NOT NULL, `offre` TEXT NOT NULL, " +
        "`date` INTEGER NOT NULL, `reponse` TEXT)"

/** Version 6 : historique des recharges. Les données existantes sont conservées. */
internal val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(SQL_CREER_RECHARGE)
    }
}

/** Remplace le texte des réponses déjà gardées par une issue sans contenu ; une constante pour le test. */
internal const val SQL_EFFACER_REPONSES_RECHARGE =
    "UPDATE `recharge` SET `reponse` = 'recue' WHERE `reponse` IS NOT NULL"

/**
 * Version 7 : les réponses USSD ne sont plus conservées (CDC 17). Le schéma ne
 * change pas ; les textes déjà enregistrés sont remplacés par l'issue « reçue »,
 * faute de pouvoir dire après coup si la recharge a réussi.
 */
internal val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(SQL_EFFACER_REPONSES_RECHARGE)
    }
}
