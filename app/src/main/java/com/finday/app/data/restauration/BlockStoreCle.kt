package com.finday.app.data.restauration

import android.content.Context
import com.finday.app.core.log.Journal
import com.google.android.gms.auth.blockstore.Blockstore
import com.google.android.gms.auth.blockstore.DeleteBytesRequest
import com.google.android.gms.auth.blockstore.RetrieveBytesRequest
import com.google.android.gms.auth.blockstore.StoreBytesData

/**
 * La clé de la sauvegarde en ligne, aussi rangée dans Google Block Store.
 * Block Store suit le compte Google : avec la sauvegarde Google du téléphone
 * active, il est copié dans le cloud, chiffré de bout en bout par le
 * verrouillage d'écran (code, schéma ou mot de passe), et il est recopié lors
 * d'un transfert d'appareil à appareil. Sur le nouveau téléphone, la
 * sauvegarde s'ouvre alors sans demander le code à 6 chiffres ; le coffre du
 * serveur reste le recours quand Block Store n'a rien (pas de verrouillage
 * d'écran, sauvegarde Google coupée, téléphone sans services Google).
 *
 * Tout échec est silencieux : Block Store est un raccourci, jamais une
 * condition. Le journal ne note que l'événement, jamais la clé.
 */
object BlockStoreCle {

    /** Une seule entrée, propre à Finday : Block Store en accepte seize par application. */
    private const val CLE = "finday_cle_sauvegarde_en_ligne"

    suspend fun enregistrer(contexte: Context, cle: ByteArray): Boolean = runCatching {
        val donnees = StoreBytesData.Builder()
            .setKey(CLE)
            .setBytes(cle)
            // Copie dans le cloud si la sauvegarde Google et le chiffrement de bout en bout sont disponibles ;
            // sinon Block Store la garde sur l'appareil, et la transfère d'appareil à appareil.
            .setShouldBackupToCloud(true)
            .build()
        Blockstore.getClient(contexte).storeBytes(donnees).attendre()
        true
    }.getOrElse {
        Journal.event("sauvegarde-en-ligne", "block store indisponible : " + it.javaClass.simpleName)
        false
    }

    /** La clé rangée, ou null (rien, services Google absents, ou contenu qui n'est pas une clé). */
    suspend fun lire(contexte: Context): ByteArray? = runCatching {
        val requete = RetrieveBytesRequest.Builder().setKeys(listOf(CLE)).build()
        val reponse = Blockstore.getClient(contexte).retrieveBytes(requete).attendre()
        reponse.blockstoreDataMap[CLE]?.bytes?.takeIf { it.size == CleSauvegarde.TAILLE }
    }.getOrNull()

    suspend fun effacer(contexte: Context) {
        runCatching {
            val requete = DeleteBytesRequest.Builder().setKeys(listOf(CLE)).build()
            Blockstore.getClient(contexte).deleteBytes(requete).attendre()
        }
    }
}
