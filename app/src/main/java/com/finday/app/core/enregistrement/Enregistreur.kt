package com.finday.app.core.enregistrement

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.DocumentsContract
import android.telecom.CallAudioState
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.finday.app.appels.AppelInternet
import com.finday.app.core.db.Enregistrement
import com.finday.app.core.db.FindayDatabase
import com.finday.app.core.log.Journal
import com.finday.app.core.prefs.Preferences
import com.finday.app.data.contacts.ContactsRepository
import com.finday.app.telecom.CallInfo
import com.finday.app.telecom.CallManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/** Ce que l'écran d'appel affiche : un enregistrement est-il en cours, pour quel appel, depuis quand. */
data class EtatEnregistrement(
    val actif: Boolean = false,
    /** Début, en horloge murale, pour la durée affichée. */
    val depuis: Long = 0L,
    val type: TypeEnregistrement? = null,
    /** Identifie l'appel enregistré : l'écran d'un autre appel ne montre pas de voyant. */
    val cle: String = "",
)

/**
 * Enregistrement d'un appel, un à la fois. Tout reste sur le téléphone : aucun
 * fichier ni aucune métadonnée n'est envoyé sur un serveur.
 *
 * Appel téléphonique classique : depuis Android 10, la voix du correspondant
 * (source VOICE_CALL) est réservée au système, même pour l'application
 * Téléphone par défaut. Seul le micro est enregistré (source MIC, pas
 * VOICE_COMMUNICATION dont l'annulation d'écho effacerait le haut-parleur) et
 * le haut-parleur est activé pour que le micro entende le correspondant.
 *
 * Appel Internet : Finday a les deux flux. La voix locale vient du rappel de
 * `JavaAudioDeviceModule`, le son reçu d'un `AudioTrackSink` posé sur la piste
 * distante ; ils sont mélangés ([MelangeurPcm]) puis encodés en AAC ([EncodeurAac]).
 */
@Suppress("DEPRECATION")
class Enregistreur(
    private val contexte: Context,
    private val db: FindayDatabase,
    private val prefs: Preferences,
    private val contacts: ContactsRepository,
    private val scope: CoroutineScope,
) {
    private val _etat = MutableStateFlow(EtatEnregistrement())
    val etat: StateFlow<EtatEnregistrement> = _etat

    private class Session(
        val cle: String,
        val debut: Long,
        val fichier: File,
        val numero: String,
        val nom: String,
        val sortant: Boolean,
        val routePrecedente: Int?,
    ) {
        var recorder: MediaRecorder? = null
        var encodeur: EncodeurAac? = null
        var melangeur: MelangeurPcm? = null
        var fil: Thread? = null
        @Volatile
        var arretDemande = false
        @Volatile
        var echec = false
    }

    private var session: Session? = null
    private val autoTraites = mutableSetOf<String>()

    init {
        // L'appel téléphonique fini, le micro est libéré et le fichier fermé.
        scope.launch {
            CallManager.calls.collect { appels ->
                if (appels.isEmpty() && session?.recorder != null) arreter()
            }
        }
    }

    fun microAccorde(): Boolean =
        ContextCompat.checkSelfPermission(contexte, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun enCoursPour(cle: String): Boolean = _etat.value.let { it.actif && it.cle == cle }

    // --- Démarrage --------------------------------------------------------------------------

    /** Appel téléphonique : enregistre le micro et active le haut-parleur. Faux si Android refuse le micro. */
    @Synchronized
    @Suppress("DEPRECATION")
    fun demarrerGsm(cle: String, numero: String, sortant: Boolean): Boolean {
        if (session != null || !microAccorde()) return false
        val debut = System.currentTimeMillis()
        val fichier = nouveauFichier(debut)
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(contexte) else MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(22_050)
            r.setAudioEncodingBitRate(48_000)
            r.setOutputFile(fichier.path)
            r.prepare()
            r.start()
        } catch (e: Exception) {
            runCatching { r.release() }
            fichier.delete()
            Journal.event("enregistrement", "echec_demarrage_gsm")
            return false
        }
        val route = CallManager.audio.value?.route
        val s = Session(cle, debut, fichier, numero, "", sortant, route)
        s.recorder = r
        session = s
        _etat.value = EtatEnregistrement(true, debut, TypeEnregistrement.GSM_MICRO, cle)
        if (route != null && route != CallAudioState.ROUTE_SPEAKER) CallManager.setRoute(CallAudioState.ROUTE_SPEAKER)
        // Le service naît après l'état « actif » : il se ferme de lui-même dès que l'état redevient inactif.
        ServiceEnregistrement.demarrer(contexte)
        Journal.event("enregistrement", "demarre_gsm")
        return true
    }

    /** Appel Internet : mélange le micro local et le son reçu. Faux si le micro est refusé ou le codec indisponible. */
    @Synchronized
    fun demarrerInternet(cle: String, nom: String, utilisateurId: String, sortant: Boolean): Boolean {
        if (session != null || !microAccorde()) return false
        val debut = System.currentTimeMillis()
        val fichier = nouveauFichier(debut)
        val enc = try {
            EncodeurAac(fichier)
        } catch (e: Exception) {
            fichier.delete()
            Journal.event("enregistrement", "echec_demarrage_internet")
            return false
        }
        val mel = MelangeurPcm()
        val s = Session(cle, debut, fichier, utilisateurId, nom, sortant, null)
        s.encodeur = enc
        s.melangeur = mel
        s.fil = Thread({ boucleMelange(s) }, "finday-enregistrement").apply { isDaemon = true }
        session = s
        CaptureInternet.melangeur = mel
        s.fil?.start()
        _etat.value = EtatEnregistrement(true, debut, TypeEnregistrement.INTERNET_DEUX_VOIX, cle)
        Journal.event("enregistrement", "demarre_internet")
        return true
    }

    /** Écrit dans le fichier, toutes les 20 ms, ce que les deux flux ont livré (avec 100 ms de retard pour absorber la gigue). */
    private fun boucleMelange(s: Session) {
        val mel = s.melangeur ?: return
        val enc = s.encodeur ?: return
        val origine = SystemClock.elapsedRealtime() + RETARD_MS
        var ecrits = 0L
        try {
            while (!s.arretDemande) {
                Thread.sleep(PERIODE_MS)
                val dus = ((SystemClock.elapsedRealtime() - origine) * TAUX_CIBLE / 1000L - ecrits)
                    .coerceAtMost(TAUX_CIBLE.toLong())
                if (dus >= TAUX_CIBLE / 50) {
                    enc.ecrire(mel.extraire(dus.toInt()))
                    ecrits += dus
                }
            }
        } catch (e: InterruptedException) {
            // Arrêt demandé pendant l'attente : la fin normale suit.
        } catch (e: Exception) {
            s.echec = true
            scope.launch { arreter() }
        }
    }

    /** Démarrage automatique d'un appel téléphonique actif, selon le réglage ; sans effet si déjà traité ou refusé. */
    suspend fun demarrerAutoGsm(info: CallInfo) {
        val cle = cleGsm(info)
        synchronized(autoTraites) { if (!autoTraites.add(cle)) return }
        val connu = !info.isHidden && contacts.lookup(info.number) != null
        if (!autoAutorise(connu)) return
        demarrerGsm(cle, if (info.isHidden) "" else info.number, !info.isIncoming)
    }

    /** Démarrage automatique d'un appel Internet établi. [connu] : le correspondant est dans les contacts Internet. */
    suspend fun demarrerAutoInternet(a: AppelInternet, connu: Boolean) {
        val cle = cleInternet(a.id)
        synchronized(autoTraites) { if (!autoTraites.add(cle)) return }
        if (!autoAutorise(connu)) return
        demarrerInternet(cle, a.nom, a.utilisateurId, a.sortant)
    }

    private suspend fun autoAutorise(connu: Boolean): Boolean {
        val s = prefs.current()
        // Sans l'avertissement lu et le micro accordé, rien ne démarre en silence.
        return s.enregistrementAvertiVu && microAccorde() && doitEnregistrerAuto(s.enregistrementAuto, connu)
    }

    // --- Arrêt ------------------------------------------------------------------------------

    /** Arrête l'enregistrement seulement s'il concerne cet appel : la fin d'un appel n'interrompt pas celui d'un autre. */
    fun arreterSi(cle: String) {
        if (enCoursPour(cle)) arreter()
    }

    /** Arrête l'enregistrement en cours ; le fichier est fermé et inscrit en arrière-plan. */
    fun arreter() {
        val s = synchronized(this) {
            val courante = session
            session = null
            CaptureInternet.melangeur = null
            _etat.value = EtatEnregistrement()
            courante
        } ?: return
        s.routePrecedente?.let { precedente ->
            // Haut-parleur rendu seulement si l'appel dure encore.
            if (precedente != CallAudioState.ROUTE_SPEAKER && CallManager.calls.value.isNotEmpty()) CallManager.setRoute(precedente)
        }
        scope.launch(Dispatchers.IO) { finaliser(s) }
    }

    private suspend fun finaliser(s: Session) {
        var type = TypeEnregistrement.GSM_MICRO
        var valide = !s.echec
        s.recorder?.let { r ->
            // stop() lève une exception quand aucun son n'a été capté : le fichier est alors inutilisable.
            if (runCatching { r.stop() }.isFailure) valide = false
            runCatching { r.release() }
        }
        s.encodeur?.let { enc ->
            s.arretDemande = true
            s.fil?.let { f ->
                f.interrupt()
                runCatching { f.join(3_000) }
            }
            if (!enc.terminer()) valide = false
            val mel = s.melangeur
            type = if (mel != null) typeInternet(mel.aLivre(SourcePcm.MICRO), mel.aLivre(SourcePcm.RECU)) else type
        }
        val duree = ((System.currentTimeMillis() - s.debut) / 1000L).coerceAtLeast(0)
        val taille = s.fichier.length()
        if (!valide || !enregistrementExploitable(taille, duree)) {
            s.fichier.delete()
            Journal.event("enregistrement", "ecarte")
            return
        }
        val contact = if (type.internet || s.numero.isBlank()) null else runCatching { contacts.lookup(s.numero) }.getOrNull()
        val nom = contact?.name?.takeIf { it.isNotBlank() }
            ?: s.nom.takeIf { it.isNotBlank() }
            ?: com.finday.app.core.util.PhoneNumbers.pretty(s.numero).ifBlank { contexte.getString(com.finday.app.R.string.common_private_number) }
        var emplacement = s.fichier.absolutePath
        val dossier = runCatching { prefs.current().enregistrementDossier }.getOrDefault("")
        if (dossier.isNotBlank()) {
            copierDansDossier(s.fichier, Uri.parse(dossier), s.fichier.name)?.let { document ->
                emplacement = document.toString()
                s.fichier.delete()
            }
        }
        runCatching {
            db.enregistrements().inserer(
                Enregistrement(
                    nom = nom,
                    numero = s.numero,
                    contactId = contact?.id,
                    type = type.code,
                    sortant = s.sortant,
                    debut = s.debut,
                    dureeSecondes = duree,
                    taille = taille,
                    emplacement = emplacement,
                ),
            )
        }
        Journal.event("enregistrement", "termine_" + type.code)
    }

    // --- Fichiers ---------------------------------------------------------------------------

    /** Dossier de Finday : retiré avec l'application à la désinstallation. */
    fun dossierLocal(): File {
        val base = contexte.getExternalFilesDir("Enregistrements") ?: File(contexte.filesDir, "Enregistrements")
        base.mkdirs()
        return base
    }

    private fun nouveauFichier(debut: Long): File {
        var f = File(dossierLocal(), nomFichierEnregistrement(debut))
        var n = 1
        while (f.exists()) f = File(dossierLocal(), nomFichierEnregistrement(debut).removeSuffix(".m4a") + "_${n++}.m4a")
        return f
    }

    private fun copierDansDossier(source: File, arbre: Uri, nom: String): Uri? {
        return try {
            val parent = DocumentsContract.buildDocumentUriUsingTree(arbre, DocumentsContract.getTreeDocumentId(arbre))
            val document = DocumentsContract.createDocument(contexte.contentResolver, parent, "audio/mp4", nom) ?: return null
            val sortie = contexte.contentResolver.openOutputStream(document) ?: return null
            sortie.use { out -> source.inputStream().use { it.copyTo(out) } }
            document
        } catch (e: Exception) {
            // Autorisation retirée ou dossier supprimé : le fichier reste dans le dossier de Finday.
            Journal.event("enregistrement", "copie_dossier_echec")
            null
        }
    }

    /** Adresse lisible par MediaPlayer. */
    fun uriLecture(e: Enregistrement): Uri =
        if (emplacementEstDocument(e.emplacement)) Uri.parse(e.emplacement) else Uri.fromFile(File(e.emplacement))

    private fun ouvrir(e: Enregistrement): InputStream? =
        if (emplacementEstDocument(e.emplacement)) {
            contexte.contentResolver.openInputStream(Uri.parse(e.emplacement))
        } else {
            File(e.emplacement).takeIf { it.exists() }?.inputStream()
        }

    /** Copie l'enregistrement vers un document choisi par la personne (ACTION_CREATE_DOCUMENT). */
    suspend fun copierVers(e: Enregistrement, destination: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val entree = ouvrir(e) ?: return@runCatching false
            val sortie = contexte.contentResolver.openOutputStream(destination) ?: return@runCatching false
            entree.use { i -> sortie.use { o -> i.copyTo(o) } }
            true
        }.getOrDefault(false)
    }

    /** Adresse à donner à une autre application pour partager le fichier ; null s'il est introuvable. */
    suspend fun uriPartage(e: Enregistrement): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val local = if (emplacementEstDocument(e.emplacement)) {
                // Un document d'un dossier choisi n'est pas partageable tel quel : copie temporaire dans le cache.
                val tmp = File(contexte.cacheDir, "partages").apply { mkdirs() }
                val f = File(tmp, nomFichierEnregistrement(e.debut))
                val entree = ouvrir(e) ?: return@runCatching null
                entree.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                f
            } else {
                File(e.emplacement).takeIf { it.exists() } ?: return@runCatching null
            }
            FileProvider.getUriForFile(contexte, "${contexte.packageName}.fichiers", local)
        }.getOrNull()
    }

    /** Supprime le fichier puis la ligne : une ligne sans fichier ne doit pas survivre à une suppression. */
    suspend fun supprimer(e: Enregistrement) = withContext(Dispatchers.IO) {
        runCatching {
            if (emplacementEstDocument(e.emplacement)) {
                DocumentsContract.deleteDocument(contexte.contentResolver, Uri.parse(e.emplacement))
            } else {
                File(e.emplacement).delete()
            }
        }
        db.enregistrements().supprimer(e.id)
    }

    companion object {
        private const val RETARD_MS = 100L
        private const val PERIODE_MS = 20L

        fun cleGsm(info: CallInfo): String = "gsm:${info.id}"
        fun cleInternet(id: String): String = "internet:$id"
    }
}
