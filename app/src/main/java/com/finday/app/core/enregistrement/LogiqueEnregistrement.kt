package com.finday.app.core.enregistrement

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/*
 * Logique pure de l'enregistrement d'appel : aucune dépendance à Android, pour
 * se tester sans téléphone.
 */

/**
 * Ce qui a réellement été capté. Le type est dit honnêtement : un appel
 * téléphonique classique n'est enregistré que par le micro (Android 10 réserve
 * la source d'appel au système), et un appel Internet peut n'avoir livré
 * qu'une des deux voix si libwebrtc n'a pas fourni l'autre flux.
 */
enum class TypeEnregistrement(val code: String) {
    /** Appel téléphonique : micro seul, la voix du correspondant vient du haut-parleur. */
    GSM_MICRO("gsm_micro"),
    /** Appel Internet : micro local et son reçu, mélangés. */
    INTERNET_DEUX_VOIX("internet_deux_voix"),
    /** Appel Internet dont une seule des deux voix a été captée. */
    INTERNET_PARTIEL("internet_partiel");

    val internet: Boolean get() = this != GSM_MICRO

    companion object {
        fun de(code: String?): TypeEnregistrement = entries.firstOrNull { it.code == code } ?: GSM_MICRO
    }
}

/** Réglage « Enregistrer automatiquement » : désactivé par défaut. */
enum class ModeAuto(val cle: String) {
    NON("off"), TOUS("all"), CONTACTS("contacts"), INCONNUS("unknown");

    companion object {
        fun de(cle: String?): ModeAuto = entries.firstOrNull { it.cle == cle } ?: NON
    }
}

/** Faut-il démarrer seul l'enregistrement de cet appel, d'après le réglage et l'identité du correspondant. */
fun doitEnregistrerAuto(mode: ModeAuto, correspondantConnu: Boolean): Boolean = when (mode) {
    ModeAuto.NON -> false
    ModeAuto.TOUS -> true
    ModeAuto.CONTACTS -> correspondantConnu
    ModeAuto.INCONNUS -> !correspondantConnu
}

/**
 * Nom du fichier : la date seulement. Ni nom ni numéro, qui se retrouveraient
 * dans un dossier partagé ou une sauvegarde sans que l'utilisateur l'ait voulu.
 */
fun nomFichierEnregistrement(debut: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    "Finday_" + DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss").format(Instant.ofEpochMilli(debut).atZone(zone)) + ".m4a"

/** Un emplacement « content:// » est un document d'un dossier choisi ; sinon, un chemin du dossier de Finday. */
fun emplacementEstDocument(emplacement: String): Boolean = emplacement.startsWith("content://")

/** Moins de ce nombre d'octets, le fichier ne contient aucun son exploitable : il est écarté. */
const val TAILLE_MINIMALE_OCTETS = 1024L

/** Un enregistrement de moins d'une seconde est un faux départ (bouton touché par erreur). */
const val DUREE_MINIMALE_SECONDES = 1L

fun enregistrementExploitable(octets: Long, dureeSecondes: Long): Boolean =
    octets >= TAILLE_MINIMALE_OCTETS && dureeSecondes >= DUREE_MINIMALE_SECONDES

/** Type final d'un appel Internet, selon les voix réellement reçues. */
fun typeInternet(microCapte: Boolean, recuCapte: Boolean): TypeEnregistrement =
    if (microCapte && recuCapte) TypeEnregistrement.INTERNET_DEUX_VOIX else TypeEnregistrement.INTERNET_PARTIEL

/** Ligne affichable minimale pour la recherche, indépendante de la base. */
interface Recherchable {
    val nom: String
    val numero: String
}

/**
 * Recherche par nom (sans tenir compte de la casse) ou par numéro (sur les
 * chiffres seulement, pour que « 034 12 » trouve « +261 34 12… »).
 */
fun <T : Recherchable> filtrerEnregistrements(liste: List<T>, requete: String): List<T> {
    val q = requete.trim()
    if (q.isEmpty()) return liste
    val chiffres = q.filter { it.isDigit() }
    return liste.filter { e ->
        e.nom.contains(q, ignoreCase = true) ||
            (chiffres.length >= 2 && e.numero.filter { it.isDigit() }.contains(chiffres))
    }
}
