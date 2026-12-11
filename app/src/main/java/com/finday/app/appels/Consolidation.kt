package com.finday.app.appels

import java.security.MessageDigest

/*
 * Logique pure de la consolidation des appels Internet (lot 3) : sans Android,
 * donc testable sans téléphone ni WebRTC.
 */

// --- Collisions ---------------------------------------------------------------------------------

/** Ce que fait cet appareil quand une offre arrive alors qu'il appelle déjà (ou occupe déjà la ligne). */
enum class DecisionCollision {
    /** Pas de collision : traitement ordinaire (sonnerie, ou « occupé »). */
    AUCUNE,
    /** Mon appel sortant gagne : l'offre du correspondant est ignorée, il basculera sur mon appel. */
    GARDER_SORTANT,
    /** L'appel du correspondant gagne : j'abandonne le mien en silence et je prends le sien. */
    BASCULER_ENTRANT,
}

/**
 * Deux personnes qui s'appellent en même temps ne doivent pas se répondre
 * « occupé » mutuellement. La règle est la même des deux côtés, sans
 * échange : l'identifiant de compte le plus petit garde son appel sortant.
 * Elle ne vaut que pour un appel sortant pas encore répondu vers cette même
 * personne, avec un autre identifiant d'appel.
 */
fun decisionCollision(
    monId: String?,
    correspondant: String,
    sortantEnAttente: Boolean,
    appelCourant: String?,
    appelOffert: String,
    memeCorrespondantQueLappelCourant: Boolean,
): DecisionCollision {
    if (monId == null || !sortantEnAttente || !memeCorrespondantQueLappelCourant) return DecisionCollision.AUCUNE
    if (appelCourant == appelOffert) return DecisionCollision.AUCUNE
    return if (monId < correspondant) DecisionCollision.GARDER_SORTANT else DecisionCollision.BASCULER_ENTRANT
}

// --- Redémarrage ICE ------------------------------------------------------------------------------

/** Durée maximale de reconnexion avant d'abandonner l'appel. */
const val DELAI_RECONNEXION_MS = 20_000L

/** Intervalle entre deux redémarrages ICE tant que la voix n'est pas revenue. */
const val INTERVALLE_REDEMARRAGE_MS = 5_000L

/** Ce qui peut déclencher (ou non) un redémarrage ICE. */
enum class SignalReseau {
    /** Le réseau par défaut a disparu. */
    RESEAU_PERDU,
    /** Un réseau est disponible, ou le réseau par défaut a changé (Wi-Fi vers mobile, par exemple). */
    RESEAU_DISPONIBLE,
    /** ICE `DISCONNECTED` : souvent passager, libwebrtc peut revenir seul. */
    ICE_DECONNECTE,
    /** ICE `FAILED` : la liaison est morte, il faut renégocier. */
    ICE_ECHEC,
    /** ICE `CONNECTED` ou `COMPLETED` : la voix est revenue. */
    ICE_REVENU,
}

enum class DecisionIce {
    /** Rien à faire (voix rétablie, ou signal sans effet). */
    RIEN,
    /** Afficher « Reconnexion… » et attendre : hors réseau, ou liaison peut-être passagère. */
    ATTENDRE,
    /** Envoyer une offre avec redémarrage ICE. */
    REDEMARRER,
    /** Plus de 20 s sans voix : l'appel est abandonné. */
    ABANDONNER,
}

/**
 * Décide quoi faire d'un signal réseau pendant un appel établi.
 * [reconnexionDepuis] est l'instant où la perte a été constatée, null tant que
 * la voix passe ; [reseauDisponible] dit si l'on peut envoyer la signalisation.
 */
fun decisionRedemarrageIce(
    signal: SignalReseau,
    reconnexionDepuis: Long?,
    maintenant: Long,
    reseauDisponible: Boolean = true,
): DecisionIce {
    if (signal == SignalReseau.ICE_REVENU) return DecisionIce.RIEN
    if (reconnexionDepuis != null && maintenant - reconnexionDepuis >= DELAI_RECONNEXION_MS) return DecisionIce.ABANDONNER
    return when (signal) {
        SignalReseau.RESEAU_PERDU -> DecisionIce.ATTENDRE
        SignalReseau.ICE_DECONNECTE -> DecisionIce.ATTENDRE
        // Sans réseau, l'offre ne partirait pas : elle attend le retour d'un réseau.
        SignalReseau.RESEAU_DISPONIBLE, SignalReseau.ICE_ECHEC -> if (reseauDisponible) DecisionIce.REDEMARRER else DecisionIce.ATTENDRE
        SignalReseau.ICE_REVENU -> DecisionIce.RIEN
    }
}

/** Ce que fait cet appareil d'une offre de renégociation reçue, selon l'état de sa propre offre. */
enum class DecisionRelance { ACCEPTER, ANNULER_PUIS_ACCEPTER, IGNORER }

/**
 * Les deux côtés peuvent redémarrer ICE, donc deux offres peuvent se croiser.
 * L'appelant d'origine garde la sienne ; l'appelé retire la sienne (retour en
 * arrière) et répond à celle de l'appelant. Sans offre locale en attente, on
 * répond simplement.
 */
fun decisionRelance(sortantOrigine: Boolean, offreLocaleEnAttente: Boolean): DecisionRelance = when {
    !offreLocaleEnAttente -> DecisionRelance.ACCEPTER
    sortantOrigine -> DecisionRelance.IGNORER
    else -> DecisionRelance.ANNULER_PUIS_ACCEPTER
}

// --- Code de vérification --------------------------------------------------------------------------

/**
 * Empreinte DTLS d'un SDP, normalisée (algorithme en minuscules, octets
 * hexadécimaux sans séparateur). Null si le SDP n'en porte pas.
 */
fun empreinteDtls(sdp: String?): String? {
    if (sdp == null) return null
    for (ligne in sdp.lineSequence()) {
        val l = ligne.trim()
        if (!l.startsWith("a=fingerprint:")) continue
        val corps = l.removePrefix("a=fingerprint:").trim().split(Regex("\\s+"))
        if (corps.size < 2) continue
        return corps[0].lowercase() + ":" + corps[1].replace(":", "").lowercase()
    }
    return null
}

/**
 * Code à six chiffres à lire à voix haute : le même des deux côtés si, et
 * seulement si, les deux téléphones voient les mêmes deux empreintes DTLS. Un
 * serveur qui aurait substitué une empreinte donnerait deux codes différents.
 * Les empreintes sont triées avant le hachage (SHA-256) : l'ordre local ou
 * distant n'importe pas. Null si l'une des empreintes manque.
 */
fun codeVerification(sdpLocal: String?, sdpDistant: String?): String? {
    val a = empreinteDtls(sdpLocal) ?: return null
    val b = empreinteDtls(sdpDistant) ?: return null
    val trie = listOf(a, b).sorted().joinToString("|")
    val h = MessageDigest.getInstance("SHA-256").digest(trie.toByteArray(Charsets.UTF_8))
    var n = 0L
    for (i in 0 until 4) n = (n shl 8) or (h[i].toLong() and 0xFF)
    return "%06d".format(n % 1_000_000L)
}

/** « 123456 » devient « 123 456 », plus facile à lire à voix haute. */
fun codeEnGroupes(code: String): String = if (code.length == 6) code.substring(0, 3) + " " + code.substring(3) else code

// --- Sorties audio ---------------------------------------------------------------------------------

enum class TypeSortie { ECOUTEUR, HAUT_PARLEUR, CASQUE_FILAIRE, BLUETOOTH }

/**
 * Sortie choisie sans intervention : Bluetooth, puis casque filaire, puis
 * écouteur ; le haut-parleur seulement si le téléphone n'a pas d'écouteur
 * (tablette).
 */
fun sortieAutomatique(disponibles: Set<TypeSortie>): TypeSortie = when {
    TypeSortie.BLUETOOTH in disponibles -> TypeSortie.BLUETOOTH
    TypeSortie.CASQUE_FILAIRE in disponibles -> TypeSortie.CASQUE_FILAIRE
    TypeSortie.ECOUTEUR in disponibles -> TypeSortie.ECOUTEUR
    else -> TypeSortie.HAUT_PARLEUR
}

/**
 * Sortie à utiliser après un changement de matériel ou un choix. Le choix de
 * la personne est respecté tant qu'il reste possible ; un casque ou un
 * Bluetooth qui vient de se connecter reprend la main (comme pour un appel
 * ordinaire) ; une sortie qui disparaît laisse place à l'automatique.
 */
fun sortieApresChangement(
    precedentes: Set<TypeSortie>,
    actuelles: Set<TypeSortie>,
    courante: TypeSortie?,
    choixManuel: Boolean,
): TypeSortie {
    if (courante == null || courante !in actuelles) return sortieAutomatique(actuelles)
    val nouveaux = actuelles - precedentes
    if (TypeSortie.BLUETOOTH in nouveaux || TypeSortie.CASQUE_FILAIRE in nouveaux) return sortieAutomatique(actuelles)
    return if (choixManuel) courante else sortieAutomatique(actuelles)
}

// --- Réseau et réglage Wi-Fi ---------------------------------------------------------------------------

/** « Appels Internet en Wi-Fi seulement » : refusés hors Wi-Fi (ou Ethernet) quand le réglage est actif. */
fun appelInternetPermis(wifiSeulement: Boolean, surWifi: Boolean): Boolean = !wifiSeulement || surWifi

// --- Journal des appels Internet ----------------------------------------------------------------------------

enum class IssueAppel(val code: String) {
    MANQUE("manque"),
    REFUSE("refuse"),
    TERMINE("termine"),
    /** Appel sortant sans aucun téléphone du correspondant qui sonne. */
    INJOIGNABLE("injoignable"),
    ECHEC("echec");

    companion object {
        fun depuis(code: String): IssueAppel = entries.find { it.code == code } ?: TERMINE
    }
}

/**
 * Issue retenue pour le journal. Un appel entrant qui n'a pas été accepté et
 * qui se termine sans refus de ma part est manqué ; un appel « occupé » est
 * rangé avec les échecs.
 */
fun issueJournal(etatFinal: EtatAppel, manque: Boolean): IssueAppel = when {
    manque -> IssueAppel.MANQUE
    etatFinal == EtatAppel.REFUSE -> IssueAppel.REFUSE
    etatFinal == EtatAppel.INJOIGNABLE -> IssueAppel.INJOIGNABLE
    etatFinal == EtatAppel.ECHEC || etatFinal == EtatAppel.OCCUPE -> IssueAppel.ECHEC
    else -> IssueAppel.TERMINE
}

/** Fusionne deux listes déjà triées de la plus récente à la plus ancienne ; à date égale, la première liste passe d'abord. */
fun <T> fusionnerParDate(a: List<T>, b: List<T>, date: (T) -> Long): List<T> {
    val out = ArrayList<T>(a.size + b.size)
    var i = 0
    var j = 0
    while (i < a.size && j < b.size) {
        if (date(a[i]) >= date(b[j])) out += a[i++] else out += b[j++]
    }
    while (i < a.size) out += a[i++]
    while (j < b.size) out += b[j++]
    return out
}

// --- Mise en attente ---------------------------------------------------------------------------------------------

/** Faut-il mettre l'appel Internet en attente ? Un appel GSM est apparu ; l'appel Internet est établi et pas déjà en attente. */
fun doitMettreEnAttente(appelGsmPresent: Boolean, etabli: Boolean, dejaEnAttente: Boolean): Boolean =
    appelGsmPresent && etabli && !dejaEnAttente

/** Faut-il reprendre l'appel Internet ? Plus aucun appel GSM, et l'appel est en attente par notre fait. */
fun doitReprendre(appelGsmPresent: Boolean, enAttenteLocale: Boolean): Boolean = !appelGsmPresent && enAttenteLocale

// --- Sonnerie avant Android 9 --------------------------------------------------------------------------------------

/** `Ringtone.setLooping` n'existe que depuis l'API 28 : avant, la sonnerie est relancée dès qu'elle s'arrête. */
fun doitRelancerSonnerie(api: Int, actif: Boolean, enLecture: Boolean): Boolean = api < 28 && actif && !enLecture
