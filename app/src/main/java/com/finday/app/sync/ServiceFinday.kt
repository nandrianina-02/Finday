package com.finday.app.sync

import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager
import com.finday.app.BuildConfig
import com.finday.app.core.log.Journal
import com.finday.app.unichat.Internet
import com.finday.app.unichat.donnees.AppareilFinday
import com.finday.app.unichat.donnees.ConfigFinday
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val JOUR = 24 * 60 * 60 * 1000L
private const val SIX_HEURES = 6 * 60 * 60 * 1000L

/**
 * Ce que Finday sait de son côté serveur, hors messages : la configuration à
 * distance, le rapport d'appareil et les réglages de la synchronisation web
 * (FINDAY.md sections 6 et 7). Tout est gardé en préférences pour fonctionner
 * hors connexion : une configuration jamais relue garde sa dernière valeur.
 *
 * Le rapport d'appareil ne contient que le numéro et le nom de version et le
 * choix de synchroniser : aucun contenu, aucun numéro de téléphone (CDC 17).
 */
class ServiceFinday(private val context: Context, private val internet: Internet) {

    private val verrou = Mutex()

    // Préférences en stockage chiffré : illisibles avant le premier déverrouillage (CDC 19).
    private val prefs: SharedPreferences? by lazy {
        val um = context.getSystemService(UserManager::class.java)
        if (um == null || um.isUserUnlocked) context.getSharedPreferences("finday_web", Context.MODE_PRIVATE) else null
    }

    private val _config = MutableStateFlow(lireConfig())

    /** Dernière configuration connue ; les valeurs par défaut du serveur tant qu'aucune n'a été lue. */
    val config: StateFlow<ConfigFinday> = _config.asStateFlow()

    private val _syncActive = MutableStateFlow(prefs?.getBoolean(CLE_SYNC_ACTIVE, false) ?: false)

    /** Réglage de l'utilisateur : désactivé par défaut, activé par un consentement explicite (CDC 17). */
    val syncActive: StateFlow<Boolean> = _syncActive.asStateFlow()

    private val _derniereSync = MutableStateFlow(prefs?.getLong(CLE_DERNIERE_SYNC, 0L) ?: 0L)

    /** Date de la dernière passe de synchronisation menée sans erreur, en millisecondes ; 0 si aucune. */
    val derniereSync: StateFlow<Long> = _derniereSync.asStateFlow()

    private val _quotaLe = MutableStateFlow(prefs?.getLong(CLE_QUOTA, 0L) ?: 0L)

    /** Date du dernier refus 413 quota_finday ; la synchronisation ne réessaie qu'au bout d'un jour. */
    val quotaLe: StateFlow<Long> = _quotaLe.asStateFlow()

    private fun lireConfig(): ConfigFinday {
        val p = prefs ?: return ConfigFinday()
        return ConfigFinday(
            versionMin = p.getInt(CLE_VERSION_MIN, 0),
            messagerieInternet = p.getBoolean(CLE_MESSAGERIE, true),
            syncWeb = p.getBoolean(CLE_SYNC_WEB, true),
        )
    }

    /** Relit les préférences si l'application a démarré avant le déverrouillage. */
    fun recharger() {
        val p = prefs ?: return
        _config.value = lireConfig()
        _syncActive.value = p.getBoolean(CLE_SYNC_ACTIVE, false)
        _derniereSync.value = p.getLong(CLE_DERNIERE_SYNC, 0L)
        _quotaLe.value = p.getLong(CLE_QUOTA, 0L)
    }

    // --- Réglage utilisateur --------------------------------------------------------------

    fun definirSyncActive(actif: Boolean) {
        prefs?.edit()?.putBoolean(CLE_SYNC_ACTIVE, actif)?.apply()
        _syncActive.value = actif
    }

    fun noterSync(le: Long) {
        prefs?.edit()?.putLong(CLE_DERNIERE_SYNC, le)?.apply()
        _derniereSync.value = le
    }

    fun noterQuota(le: Long) {
        prefs?.edit()?.putLong(CLE_QUOTA, le)?.apply()
        _quotaLe.value = le
    }

    fun quotaRecent(): Boolean = _quotaLe.value != 0L && System.currentTimeMillis() - _quotaLe.value < JOUR

    /**
     * Le serveur a répondu 503 finday_sync_coupee : l'administration a coupé la
     * synchronisation. On le retient tout de suite plutôt que d'attendre la
     * prochaine lecture de la configuration, pour ne pas reboucler.
     */
    fun noterSyncCoupee() {
        prefs?.edit()?.putBoolean(CLE_SYNC_WEB, false)?.apply()
        _config.value = _config.value.copy(syncWeb = false)
    }

    /** Effacement des copies du serveur à refaire : il a échoué faute de réseau. */
    var effacementEnAttente: Boolean
        get() = prefs?.getBoolean(CLE_EFFACEMENT, false) ?: false
        set(v) {
            prefs?.edit()?.putBoolean(CLE_EFFACEMENT, v)?.apply()
        }

    /** Tout ce qui est propre au compte qui s'en va : le suivant repart de zéro. */
    fun oublierCompte() {
        prefs?.edit()?.clear()?.apply()
        _config.value = ConfigFinday()
        _syncActive.value = false
        _derniereSync.value = 0L
        _quotaLe.value = 0L
    }

    // --- Rapport d'appareil et configuration -------------------------------------------

    /**
     * Rapport d'appareil puis lecture de la configuration, au plus une fois
     * par jour chacun (le serveur n'écrit d'ailleurs que si une valeur change
     * ou si le dernier rapport a plus de 12 h). [forcer] : le réglage de
     * synchronisation vient de changer, le tableau d'administration doit le savoir.
     * La configuration est aussi relue au bout de six heures par la
     * synchronisation, pour qu'une coupure décidée par l'administration
     * soit vue sans attendre le lendemain. Sans réseau, rien n'est perdu :
     * les dates ne sont écrites qu'en cas de succès.
     */
    suspend fun actualiser(forcer: Boolean = false, maxAgeConfig: Long = JOUR): Unit = verrou.withLock {
        val p = prefs ?: return@withLock
        if (!internet.connecte()) return@withLock
        val maintenant = System.currentTimeMillis()

        if (forcer || maintenant - p.getLong(CLE_RAPPORT_LE, 0L) >= JOUR) {
            val rapport = AppareilFinday(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME.take(40), _syncActive.value)
            internet.api { findayAppareil(rapport) }
                .onSuccess { p.edit().putLong(CLE_RAPPORT_LE, maintenant).apply() }
                .onFailure { Journal.event("finday_rapport", it.javaClass.simpleName) }
        }

        if (forcer || maintenant - p.getLong(CLE_CONFIG_LE, 0L) >= maxAgeConfig) {
            internet.api { findayConfig() }
                .onSuccess { c ->
                    p.edit()
                        .putInt(CLE_VERSION_MIN, c.versionMin)
                        .putBoolean(CLE_MESSAGERIE, c.messagerieInternet)
                        .putBoolean(CLE_SYNC_WEB, c.syncWeb)
                        .putLong(CLE_CONFIG_LE, maintenant)
                        .apply()
                    _config.value = c
                }
                .onFailure { Journal.event("finday_config", it.javaClass.simpleName) }
        }
    }

    /** Relecture de la configuration au rythme de la synchronisation (six heures). */
    suspend fun actualiserConfigSiVieille() {
        actualiser(forcer = false, maxAgeConfig = SIX_HEURES)
    }

    private companion object {
        const val CLE_VERSION_MIN = "cfg_version_min"
        const val CLE_MESSAGERIE = "cfg_messagerie"
        const val CLE_SYNC_WEB = "cfg_sync_web"
        const val CLE_CONFIG_LE = "cfg_le"
        const val CLE_RAPPORT_LE = "rapport_le"
        const val CLE_SYNC_ACTIVE = "sync_active"
        const val CLE_DERNIERE_SYNC = "derniere_sync"
        const val CLE_QUOTA = "quota_le"
        const val CLE_EFFACEMENT = "effacement_en_attente"
    }
}
