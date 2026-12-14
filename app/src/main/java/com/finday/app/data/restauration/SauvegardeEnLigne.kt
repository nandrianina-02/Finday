package com.finday.app.data.restauration

import android.content.Context
import android.os.Build
import com.finday.app.core.log.Journal
import com.finday.app.data.backup.BackupManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.util.UUID

enum class EchecSauvegarde {
    /** Google demande de nouveau le consentement : seule l'interface peut l'afficher. */
    AUTORISATION,

    /** L'API Google Drive n'est pas activée dans le projet Google de l'application (console Google Cloud). */
    API_DESACTIVEE,
    RESEAU,
    DRIVE,

    /** Le code n'est plus lisible sur ce téléphone (clé du Keystore perdue). */
    CODE_ABSENT,

    /**
     * Un autre téléphone a déposé une sauvegarde plus récente avec le même
     * code : celui-ci s'arrête au lieu d'écraser chaque jour la copie de
     * l'autre (ancien téléphone resté allumé après un changement).
     */
    AUTRE_TELEPHONE,
}

data class EtatSauvegardeEnLigne(
    val active: Boolean = false,
    /** Date de la dernière sauvegarde réussie depuis ce téléphone, 0 s'il n'y en a pas eu. */
    val derniere: Long = 0L,
    val taille: Long = 0L,
    val messages: Int = 0,
    val echec: EchecSauvegarde? = null,
)

sealed interface IssueSauvegarde {
    data class Faite(val taille: Long, val messages: Int) : IssueSauvegarde

    /** Aucun message sur le téléphone : on ne remplace pas une sauvegarde en ligne par un fichier vide. */
    data object RienASauvegarder : IssueSauvegarde

    data class Echec(val raison: EchecSauvegarde) : IssueSauvegarde
}

/**
 * Sauvegarde en ligne des discussions Internet : un fichier chiffré sur le
 * téléphone par le code de restauration, déposé dans le dossier privé de
 * Finday sur le Google Drive de l'utilisateur. Aucun serveur de Finday ne
 * voit passer la sauvegarde, et Google ne détient que des octets chiffrés :
 * sans le code, ni Google ni Finday ne peuvent la lire.
 *
 * Ce qui part : les messages tels que le téléphone les conserve (déjà
 * déchiffrés), avec le compte auquel ils appartiennent. Ce qui ne part
 * jamais : les clés d'identité du chiffrement de bout en bout, qui restent
 * propres à chaque téléphone ; le nouveau téléphone crée les siennes, et les
 * anciens messages restaurés n'en ont plus besoin pour être lus.
 */
object SauvegardeEnLigne {

    private const val FICHIER = "sauvegarde_en_ligne"
    private const val ACTIVE = "active"
    private const val DERNIERE = "derniere"
    private const val TAILLE = "taille"
    private const val MESSAGES = "messages"
    private const val ECHEC = "echec"
    private const val VU_JUSQUA = "vu_jusqua"
    private const val INSTALLATION = "installation"

    private val verrou = Mutex()
    private val _etat = MutableStateFlow<EtatSauvegardeEnLigne?>(null)

    private fun preferences(contexte: Context) =
        contexte.applicationContext.getSharedPreferences(FICHIER, Context.MODE_PRIVATE)

    fun etat(contexte: Context): StateFlow<EtatSauvegardeEnLigne?> {
        if (_etat.value == null) _etat.value = lireEtat(contexte)
        return _etat.asStateFlow()
    }

    fun estActive(contexte: Context): Boolean = preferences(contexte).getBoolean(ACTIVE, false)

    private fun lireEtat(contexte: Context): EtatSauvegardeEnLigne {
        val p = preferences(contexte)
        return EtatSauvegardeEnLigne(
            active = p.getBoolean(ACTIVE, false),
            derniere = p.getLong(DERNIERE, 0L),
            taille = p.getLong(TAILLE, 0L),
            messages = p.getInt(MESSAGES, 0),
            echec = p.getString(ECHEC, null)?.let { nom -> EchecSauvegarde.entries.firstOrNull { it.name == nom } },
        )
    }

    private fun publier(contexte: Context) {
        _etat.value = lireEtat(contexte)
    }

    /**
     * Identifiant tiré au hasard à la première sauvegarde, propre à cette
     * installation : il sert seulement à reconnaître qu'une sauvegarde en
     * ligne vient d'un autre téléphone. Aucun identifiant matériel.
     */
    private fun installation(contexte: Context): String {
        val p = preferences(contexte)
        p.getString(INSTALLATION, null)?.let { return it }
        val id = UUID.randomUUID().toString()
        p.edit().putString(INSTALLATION, id).commit()
        return id
    }

    fun noterEchec(contexte: Context, raison: EchecSauvegarde?) {
        preferences(contexte).edit().putString(ECHEC, raison?.name).commit()
        publier(contexte)
    }

    /**
     * Met en service la sauvegarde avec [code] : le code est rangé dans le
     * coffre du téléphone, puis la sauvegarde quotidienne est planifiée.
     * [adopter] est la date de la sauvegarde en ligne que ce téléphone reprend
     * à son compte (restaurée ou remplacée en connaissance de cause).
     */
    fun activer(contexte: Context, code: String, adopter: Long = 0L): Boolean {
        if (!CoffreCode(contexte).ecrire(code)) return false
        preferences(contexte).edit()
            .putBoolean(ACTIVE, true)
            .putLong(VU_JUSQUA, adopter)
            .remove(ECHEC)
            .commit()
        SauvegardeEnLigneWorker.planifier(contexte, true)
        publier(contexte)
        return true
    }

    /**
     * Arrête la sauvegarde sur ce téléphone et oublie le code. Avec un jeton,
     * la copie en ligne est aussi supprimée de Drive.
     */
    suspend fun desactiver(contexte: Context, jeton: String?) {
        if (jeton != null) {
            val drive = DriveAppData()
            drive.chercher(jeton)?.let { drive.supprimer(jeton, it.id) }
        }
        CoffreCode(contexte).effacer()
        preferences(contexte).edit()
            .putBoolean(ACTIVE, false)
            .remove(DERNIERE).remove(TAILLE).remove(MESSAGES).remove(ECHEC).remove(VU_JUSQUA)
            .commit()
        SauvegardeEnLigneWorker.planifier(contexte, false)
        publier(contexte)
        Journal.event("sauvegarde-en-ligne", "désactivée")
    }

    /** La sauvegarde présente dans Drive, s'il y en a une. */
    suspend fun chercher(jeton: String): SauvegardeDistante? = DriveAppData().chercher(jeton)

    /**
     * Chiffre et dépose les discussions. [forcer] reprend la sauvegarde sur ce
     * téléphone même si un autre en a déposé une plus récente : seulement sur
     * demande explicite depuis l'interface.
     */
    suspend fun sauvegarder(contexte: Context, jeton: String, forcer: Boolean = false): IssueSauvegarde = verrou.withLock {
        val issue = try {
            deposer(contexte, jeton, forcer)
        } catch (e: ErreurDrive) {
            Journal.error("sauvegarde-en-ligne", e)
            // Jeton refusé : retiré du cache de Google, pour que la prochaine demande en rende un neuf.
            if (e.code == 401) AutorisationDrive.oublierJeton(contexte, jeton)
            IssueSauvegarde.Echec(
                when {
                    e.apiDesactivee -> EchecSauvegarde.API_DESACTIVEE
                    e.autorisation -> EchecSauvegarde.AUTORISATION
                    else -> EchecSauvegarde.DRIVE
                },
            )
        } catch (e: IOException) {
            Journal.error("sauvegarde-en-ligne", e)
            IssueSauvegarde.Echec(EchecSauvegarde.RESEAU)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Journal.error("sauvegarde-en-ligne", e)
            IssueSauvegarde.Echec(EchecSauvegarde.DRIVE)
        }
        if (issue is IssueSauvegarde.Echec) noterEchec(contexte, issue.raison)
        issue
    }

    private suspend fun deposer(contexte: Context, jeton: String, forcer: Boolean): IssueSauvegarde {
        val code = CoffreCode(contexte).lire() ?: return IssueSauvegarde.Echec(EchecSauvegarde.CODE_ABSENT)
        val p = preferences(contexte)
        val moi = installation(contexte)
        val drive = DriveAppData()
        val distante = drive.chercher(jeton)
        if (!forcer && distante != null && autreTelephonePlusRecent(distante, moi, p.getLong(VU_JUSQUA, 0L))) {
            return IssueSauvegarde.Echec(EchecSauvegarde.AUTRE_TELEPHONE)
        }
        val (octets, nombre) = BackupManager(contexte).exporterInternet(code)
        if (nombre == 0) return IssueSauvegarde.RienASauvegarder
        val maintenant = System.currentTimeMillis()
        val rangee = drive.deposer(
            jeton = jeton,
            octets = octets,
            existant = distante?.id,
            creeLe = maintenant,
            appareil = "${Build.MANUFACTURER} ${Build.MODEL}",
            messages = nombre,
            installation = moi,
        )
        val taille = rangee.taille.takeIf { it > 0 } ?: octets.size.toLong()
        p.edit()
            .putLong(DERNIERE, maintenant)
            .putLong(TAILLE, taille)
            .putInt(MESSAGES, nombre)
            .putLong(VU_JUSQUA, maintenant)
            .remove(ECHEC)
            .commit()
        publier(contexte)
        Journal.event("sauvegarde-en-ligne", "déposée, $nombre messages")
        return IssueSauvegarde.Faite(taille, nombre)
    }

    /**
     * Télécharge et range la sauvegarde [distante]. Un mauvais code lève
     * BackupException.WrongPassword, sans rien avoir écrit. En cas de
     * succès, ce téléphone garde le même code et prend le relais de la
     * sauvegarde quotidienne : l'ancien téléphone, s'il tourne encore, le
     * verra et s'arrêtera.
     */
    suspend fun restaurer(contexte: Context, jeton: String, distante: SauvegardeDistante, code: String): Pair<Int, Int> {
        val octets = DriveAppData().telecharger(jeton, distante.id)
        val resultat = BackupManager(contexte).restaurerInternet(octets, code)
        activer(contexte, code, adopter = distante.creeLe)
        return resultat
    }

    /** Vrai si [distante] vient d'une autre installation et n'a pas encore été vue par celle-ci. */
    fun autreTelephonePlusRecent(distante: SauvegardeDistante, moi: String, vuJusqua: Long): Boolean =
        distante.installation.isNotEmpty() && distante.installation != moi && distante.creeLe > vuJusqua
}
