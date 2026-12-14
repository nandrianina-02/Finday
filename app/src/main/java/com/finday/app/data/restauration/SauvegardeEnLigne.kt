package com.finday.app.data.restauration

import android.content.Context
import android.os.Build
import com.finday.app.core.log.Journal
import com.finday.app.data.backup.BackupCodec
import com.finday.app.data.backup.BackupManager
import com.finday.app.data.backup.ProtectionEnLigne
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

    /** La clé ou le code n'est plus lisible sur ce téléphone (clé du Keystore perdue). */
    CODE_ABSENT,

    /**
     * Un autre téléphone a déposé une sauvegarde plus récente avec le même
     * code : celui-ci s'arrête au lieu d'écraser chaque jour la copie de
     * l'autre (ancien téléphone resté allumé après un changement).
     */
    AUTRE_TELEPHONE,
}

/**
 * Ce qui protège la sauvegarde de ce téléphone. [CLE] : clé aléatoire gardée
 * par le coffre du serveur derrière le code à 6 chiffres ; [CODE] : ancien code
 * de 20 caractères, gardé par les sauvegardes activées avant le coffre.
 */
enum class ModeProtection { CLE, CODE }

data class EtatSauvegardeEnLigne(
    val active: Boolean = false,
    val mode: ModeProtection = ModeProtection.CLE,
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

/** Le coffre local n'a pas pu ranger la clé (Keystore indisponible). */
class CoffreIndisponible : Exception("coffre-indisponible")

/**
 * Sauvegarde en ligne des discussions Internet : un fichier chiffré sur le
 * téléphone, déposé dans le dossier privé de Finday sur le Google Drive de
 * l'utilisateur. Aucun serveur ne voit passer la sauvegarde, et Google ne
 * détient que des octets chiffrés.
 *
 * Ce qui chiffre : une clé aléatoire de 32 octets tirée à l'activation. Elle
 * reste sur le téléphone (Keystore), dans Google Block Store (qui suit le
 * compte Google et ouvre la sauvegarde sur un nouveau téléphone sans rien
 * demander), et dans le coffre du serveur UniChat, qui ne la rend qu'au bon
 * code à 6 chiffres et l'efface au dixième mauvais (docs/FINDAY.md §14
 * d'UniChat). Les sauvegardes activées avant le coffre gardent leur code de
 * 20 caractères (mode CODE) tant que la personne ne passe pas au code court.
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
    private const val MODE = "mode"
    private const val MODE_CLE = "cle"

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
            // Une sauvegarde activée avant le coffre n'a pas cette préférence : c'est l'ancien code.
            mode = if (p.getString(MODE, null) == MODE_CLE || !p.getBoolean(ACTIVE, false)) ModeProtection.CLE else ModeProtection.CODE,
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
     * Ancien mode : met en service la sauvegarde avec le code de 20 caractères,
     * rangé dans le coffre du téléphone. Ne sert plus qu'après la restauration
     * d'une sauvegarde faite avec ce code. [adopter] est la date de la
     * sauvegarde en ligne que ce téléphone reprend à son compte.
     */
    fun activer(contexte: Context, code: String, adopter: Long = 0L): Boolean {
        if (!CoffreCode(contexte).ecrire(code)) return false
        preferences(contexte).edit()
            .putBoolean(ACTIVE, true)
            .remove(MODE)
            .putLong(VU_JUSQUA, adopter)
            .remove(ECHEC)
            .commit()
        SauvegardeEnLigneWorker.planifier(contexte, true)
        publier(contexte)
        return true
    }

    /**
     * Active la sauvegarde avec une clé neuve protégée par [code] : nouvelle
     * activation, remplacement d'une sauvegarde dont le code est perdu
     * ([adopter] = sa date), ou passage depuis l'ancien code. La clé est
     * d'abord confiée au serveur : sans lui, rien n'est activé, pour ne jamais
     * créer une sauvegarde que personne ne pourrait ouvrir sur un autre
     * téléphone.
     */
    suspend fun activerAvecCode(contexte: Context, code: String, adopter: Long = 0L): Result<Unit> {
        val cle = CleSauvegarde.generer()
        CoffreServeur.deposer(contexte, cle, code).onFailure { return Result.failure(it) }
        if (!adopterCle(contexte, cle, adopter)) return Result.failure(CoffreIndisponible())
        Journal.event("sauvegarde-en-ligne", "activée avec le coffre")
        return Result.success(Unit)
    }

    /** Ancien code de 20 caractères vers code à 6 chiffres : la prochaine sauvegarde utilisera la clé. */
    suspend fun passerAuCodeCourt(contexte: Context, code: String): Result<Unit> =
        activerAvecCode(contexte, code, adopter = preferences(contexte).getLong(VU_JUSQUA, 0L))

    /**
     * Nouveau code pour la même clé : l'ancien n'est pas demandé, ce téléphone
     * détient déjà la clé. Les essais repartent à 10 sur le serveur.
     */
    suspend fun changerCode(contexte: Context, code: String): Result<Unit> {
        val cle = CoffreCode(contexte).lireCle() ?: return Result.failure(CoffreIndisponible())
        CoffreServeur.deposer(contexte, cle, code).onFailure { return Result.failure(it) }
        // Au passage, Block Store est remis à jour s'il avait été vidé (réinitialisation des services Google).
        BlockStoreCle.enregistrer(contexte, cle)
        Journal.event("sauvegarde-en-ligne", "code changé")
        return Result.success(Unit)
    }

    /** Range [cle] sur ce téléphone et dans Block Store, puis planifie la sauvegarde quotidienne. */
    private suspend fun adopterCle(contexte: Context, cle: ByteArray, adopter: Long): Boolean {
        val coffre = CoffreCode(contexte)
        if (!coffre.ecrireCle(cle)) return false
        BlockStoreCle.enregistrer(contexte, cle)
        // L'ancien code ne chiffre plus rien depuis ce téléphone.
        coffre.effacer()
        preferences(contexte).edit()
            .putBoolean(ACTIVE, true)
            .putString(MODE, MODE_CLE)
            .putLong(VU_JUSQUA, adopter)
            .remove(ECHEC)
            .commit()
        SauvegardeEnLigneWorker.planifier(contexte, true)
        publier(contexte)
        return true
    }

    /**
     * Arrête la sauvegarde sur ce téléphone et oublie la clé ou le code. Avec
     * un jeton, la copie en ligne est aussi supprimée de Drive, et avec elle
     * tout ce qui servait à l'ouvrir : la clé du coffre du serveur et l'entrée
     * Block Store. Sans jeton, ces deux-là restent : la copie gardée dans
     * Drive doit rester restaurable.
     */
    suspend fun desactiver(contexte: Context, jeton: String?) {
        if (jeton != null) {
            val drive = DriveAppData()
            drive.chercher(jeton)?.let { drive.supprimer(jeton, it.id) }
            CoffreServeur.supprimer(contexte).onFailure { Journal.event("sauvegarde-en-ligne", "coffre du serveur non supprimé : " + it.javaClass.simpleName) }
            BlockStoreCle.effacer(contexte)
        }
        val coffre = CoffreCode(contexte)
        coffre.effacer()
        coffre.effacerCle()
        preferences(contexte).edit()
            .putBoolean(ACTIVE, false)
            .remove(MODE)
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
        val p = preferences(contexte)
        val coffre = CoffreCode(contexte)
        val lue: ProtectionEnLigne? = if (p.getString(MODE, null) == MODE_CLE) {
            coffre.lireCle()?.let { ProtectionEnLigne.Cle(it) }
        } else {
            coffre.lire()?.let { ProtectionEnLigne.Code(it) }
        }
        val protection = lue ?: return IssueSauvegarde.Echec(EchecSauvegarde.CODE_ABSENT)
        val moi = installation(contexte)
        val drive = DriveAppData()
        val distante = drive.chercher(jeton)
        if (!forcer && distante != null && autreTelephonePlusRecent(distante, moi, p.getLong(VU_JUSQUA, 0L))) {
            return IssueSauvegarde.Echec(EchecSauvegarde.AUTRE_TELEPHONE)
        }
        val (octets, nombre) = BackupManager(contexte).exporterInternet(protection)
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
            protection = if (protection is ProtectionEnLigne.Cle) DriveAppData.PROTECTION_CLE else DriveAppData.PROTECTION_CODE,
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
     * Dernier fichier téléchargé : essayer la clé de Block Store puis celle du
     * coffre ne doit pas télécharger deux fois la même sauvegarde.
     */
    @Volatile
    private var telecharge: Pair<String, ByteArray>? = null

    private suspend fun octets(jeton: String, distante: SauvegardeDistante): ByteArray {
        val cle = distante.id + ":" + distante.creeLe
        telecharge?.let { (c, o) -> if (c == cle) return o }
        return DriveAppData().telecharger(jeton, distante.id).also { telecharge = cle to it }
    }

    /**
     * Ancien mode : télécharge et range la sauvegarde [distante] avec le code
     * de 20 caractères. Un mauvais code lève BackupException.WrongPassword,
     * un fichier du nouveau mode BackupException.CleRequise, sans rien avoir
     * écrit. En cas de succès, ce téléphone garde le même code et prend le
     * relais de la sauvegarde quotidienne : l'ancien téléphone, s'il tourne
     * encore, le verra et s'arrêtera.
     */
    suspend fun restaurer(contexte: Context, jeton: String, distante: SauvegardeDistante, code: String): Pair<Int, Int> {
        val resultat = BackupManager(contexte).restaurerInternet(octets(jeton, distante), ProtectionEnLigne.Code(code))
        telecharge = null
        activer(contexte, code, adopter = distante.creeLe)
        return resultat
    }

    /**
     * Nouveau mode : range la sauvegarde avec [cle] (Block Store ou coffre du
     * serveur). Une autre clé lève WrongPassword ; un fichier de l'ancien mode
     * PasswordRequired. En cas de succès, la clé est adoptée par ce téléphone.
     */
    suspend fun restaurerAvecCle(contexte: Context, jeton: String, distante: SauvegardeDistante, cle: ByteArray): Pair<Int, Int> {
        val resultat = BackupManager(contexte).restaurerInternet(octets(jeton, distante), ProtectionEnLigne.Cle(cle))
        telecharge = null
        if (!adopterCle(contexte, cle, adopter = distante.creeLe)) noterEchec(contexte, EchecSauvegarde.CODE_ABSENT)
        return resultat
    }

    /**
     * Restauration sans code : la clé gardée par Block Store (transfert
     * d'appareil, sauvegarde Google), si elle ouvre cette sauvegarde. Rend
     * null s'il n'y en a pas ou si c'est une autre clé : il faut alors le code.
     */
    suspend fun restaurerSansCode(contexte: Context, jeton: String, distante: SauvegardeDistante): Pair<Int, Int>? {
        val cle = BlockStoreCle.lire(contexte) ?: return null
        return try {
            restaurerAvecCle(contexte, jeton, distante, cle)
        } catch (e: com.finday.app.data.backup.BackupException.WrongPassword) {
            Journal.event("sauvegarde-en-ligne", "clé de Block Store sans rapport avec cette sauvegarde")
            null
        }
    }

    /** Comment ouvrir [distante], d'après ses propriétés dans Drive ; l'en-tête du fichier corrige au besoin. */
    fun modeRestauration(distante: SauvegardeDistante): ModeProtection =
        if (distante.protection == DriveAppData.PROTECTION_CLE) ModeProtection.CLE else ModeProtection.CODE

    /** Le mode lu dans l'en-tête même du fichier, qui fait foi si les propriétés de Drive se contredisent. */
    fun modeDuFichier(octets: ByteArray): ModeProtection =
        if (BackupCodec.protegeParCle(octets)) ModeProtection.CLE else ModeProtection.CODE

    /** Vrai si [distante] vient d'une autre installation et n'a pas encore été vue par celle-ci. */
    fun autreTelephonePlusRecent(distante: SauvegardeDistante, moi: String, vuJusqua: Long): Boolean =
        distante.installation.isNotEmpty() && distante.installation != moi && distante.creeLe > vuJusqua
}
