package com.finday.app.unichat.donnees

import android.content.Context
import com.finday.app.R
import com.finday.app.unichat.chiffrement.RoleLiaison
import com.finday.app.unichat.chiffrement.assembler
import com.finday.app.unichat.chiffrement.cleCommune
import com.finday.app.unichat.chiffrement.dechiffrerOctets
import com.finday.app.unichat.chiffrement.depuisBase64
import com.finday.app.unichat.chiffrement.lireCode
import com.finday.app.unichat.chiffrement.ouvrirCleHistorique
import com.finday.app.unichat.chiffrement.ouvrirIdentite
import com.finday.app.unichat.chiffrement.paireEchange
import com.finday.app.unichat.chiffrement.preuveLiaison
import com.finday.app.unichat.chiffrement.scellerIdentite
import com.finday.app.unichat.chiffrement.versBase64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

/** Erreur expliquée à la personne. */
class ErreurLiaison(message: String) : Exception(message)

/** Fin d'une liaison : l'autre appareil, et l'historique rangé (null s'il n'a pas pu passer). */
class FinLiaison(val autre: String?, val historique: Int?)

private const val INTERVALLE = 1500L
/** Sans nouveau morceau pendant ce délai, l'autre appareil n'enverra plus rien. */
private const val ATTENTE_HISTORIQUE = 45_000L
/** Un code de liaison vaut cinq minutes (LIAISON.duree côté serveur). */
private const val DUREE_CODE = 5 * 60 * 1000L

/**
 * Relier ce téléphone à un appareil qui a déjà les clés du compte, porté
 * d'apps/web/src/lib/liaison.ts (lecture du code, rôle receveur). Le QR code
 * affiché par l'autre appareil ne passe que par l'écran ; le serveur relaie
 * sans pouvoir lire l'identité scellée.
 */
class LiaisonAppareil(
    private val contexte: Context,
    private val api: UniChatApi,
    private val cles: ClesAppareil,
    private val base: Base,
) {

    private suspend fun attendre(canal: String, condition: (EtatLiaison) -> Boolean): EtatLiaison {
        val fin = System.currentTimeMillis() + DUREE_CODE
        while (true) {
            val etat = appel { api.liaison(canal) }.getOrThrow()
            if (condition(etat)) return etat
            if (System.currentTimeMillis() > fin) throw ErreurLiaison(contexte.getString(R.string.internet_liaison_expire))
            delay(INTERVALLE)
        }
    }

    /** Le code lu (scanné ou collé) : réponse, identité reçue, inscription, puis l'historique. */
    suspend fun relier(texte: String, etape: (String) -> Unit): FinLiaison {
        val code = lireCode(texte) ?: throw ErreurLiaison(contexte.getString(R.string.internet_liaison_code_invalide))
        if (code.role == RoleLiaison.RECEVEUR) {
            throw ErreurLiaison(contexte.getString(R.string.internet_liaison_role_invalide))
        }
        val paire = paireEchange()
        val cle = cleCommune(code, paire, code.cle)
        etape(contexte.getString(R.string.internet_liaison_etape_code_lu))
        val premier = appel {
            api.repondreLiaison(code.canal, ReponseLiaison(versBase64(paire.publique), versBase64(preuveLiaison(code, paire.publique))))
        }.getOrThrow()
        val avecCles = if (premier.cles != null) premier else attendre(code.canal) { it.cles != null }
        etape(contexte.getString(R.string.internet_liaison_etape_cles))
        val identite = try {
            ouvrirIdentite(cle, code.canal, depuisBase64(avecCles.cles!!))
        } catch (e: Exception) {
            throw ErreurLiaison(contexte.getString(R.string.internet_liaison_verif_echec))
        }
        // L'identité reçue doit être celle que l'annuaire publie pour ce compte.
        val publiee = appel { api.etatCles() }.getOrThrow().identite
        if (publiee == null || publiee.signature != versBase64(identite.signature.publique) || publiee.echange != versBase64(identite.echange.publique)) {
            throw ErreurLiaison(contexte.getString(R.string.internet_liaison_cles_differentes))
        }
        cles.relier(code.canal, identite)
        // Les clés sont passées : un historique qui échoue ne défait pas la liaison.
        val historique = try {
            recevoirHistorique(code.canal, cle, etape)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        return FinLiaison(avecCles.autre, historique)
    }

    /**
     * Rôle donneur (liaison.ts, lireCode avec role = "donneur") : le code lu est
     * celui d'un navigateur UniChat web qui n'a pas les clés. La réponse porte
     * l'identité du compte scellée sous la clé commune ; le serveur la relaie
     * sans pouvoir l'ouvrir. L'historique transmis est vide : les messages
     * Internet ne passent pas par cette liaison (le serveur accepte 0 morceau).
     */
    suspend fun donner(texte: String, etape: (String) -> Unit): FinLiaison {
        val code = lireCode(texte) ?: throw ErreurLiaison(contexte.getString(R.string.internet_liaison_code_invalide))
        if (code.role == RoleLiaison.DONNEUR) {
            throw ErreurLiaison(contexte.getString(R.string.internet_liaison_donner_role_invalide))
        }
        val identite = cles.identite() ?: throw ErreurLiaison(contexte.getString(R.string.internet_liaison_donner_pas_pret))
        val paire = paireEchange()
        val cle = cleCommune(code, paire, code.cle)
        etape(contexte.getString(R.string.internet_liaison_donner_etape_cles))
        val reponse = ReponseLiaison(
            cle = versBase64(paire.publique),
            preuve = versBase64(preuveLiaison(code, paire.publique)),
            cles = versBase64(scellerIdentite(cle, code.canal, identite)),
        )
        appel { api.repondreLiaison(code.canal, reponse) }.getOrThrow()
        etape(contexte.getString(R.string.internet_liaison_donner_etape_fin))
        val fin = attendre(code.canal) { it.etat == "termine" }
        // Rien à transmettre : sans ce dépôt vide, le receveur attendrait l'historique jusqu'au délai.
        try {
            appel { api.finirHistorique(code.canal, FinHistorique(morceaux = 0)) }.getOrThrow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Les clés sont passées : l'appareil relié se passera de l'historique.
        }
        return FinLiaison(fin.autre, 0)
    }

    /** Attend l'archive du donneur, la télécharge, l'ouvre et la range. Null si rien n'arrive. */
    private suspend fun recevoirHistorique(canal: String, cleLiaison: ByteArray, etape: (String) -> Unit): Int? {
        etape(contexte.getString(R.string.internet_liaison_etape_attente_historique))
        var etat = appel { api.etatHistorique(canal) }.getOrThrow()
        var deposes = etat.deposes
        var progres = System.currentTimeMillis()
        while (etat.etat == "attente") {
            if (System.currentTimeMillis() - progres > ATTENTE_HISTORIQUE) return null
            delay(INTERVALLE)
            etat = appel { api.etatHistorique(canal) }.getOrThrow()
            if (etat.deposes != deposes) {
                deposes = etat.deposes
                progres = System.currentTimeMillis()
                etape(contexte.getString(R.string.internet_liaison_etape_envoi_historique))
            }
        }
        val morceaux = etat.morceaux ?: 0
        val cleScellee = etat.cle
        if (morceaux == 0 || cleScellee == null) return 0
        val parties = (0 until morceaux).map { i ->
            etape(contexte.getString(R.string.internet_liaison_etape_telechargement, i * 100 / morceaux))
            depuisBase64(appel { api.morceauHistorique(canal, i).string() }.getOrThrow())
        }
        val cleArchive = ouvrirCleHistorique(cleLiaison, canal, depuisBase64(cleScellee))
        val compresse = dechiffrerOctets(assembler(*parties.toTypedArray()), cleArchive)
        val texte = GZIPInputStream(ByteArrayInputStream(compresse)).use { String(it.readBytes(), Charsets.UTF_8) }
        val archive = Json.parseToJsonElement(texte).jsonObject
        if (archive["v"]?.jsonPrimitive?.intOrNull != 1) throw IllegalStateException("Historique illisible.")
        val messages = archive["messages"]?.jsonArray ?: JsonArray(emptyList())
        etape(contexte.getString(R.string.internet_liaison_etape_rangement, messages.size))
        importer(archive.getValue("messages").jsonArray, archive["personnes"]?.jsonArray, archive["groupes"]?.jsonArray, archive["conversations"]?.jsonArray)
        appel { api.supprimerHistorique(canal) }
        return messages.size
    }

    /**
     * Range l'historique reçu. Un message déjà lisible ici (déchiffré depuis
     * la liaison) est gardé tel quel ; une place « illisible » est remplacée
     * par le message lui-même. Personnes et groupes complètent ce qui manque.
     */
    private fun importer(messages: JsonArray, personnes: JsonArray?, groupes: JsonArray?, conversations: JsonArray?) {
        base.transaction {
            for (e in messages) {
                val m = e.jsonObject
                val local = base.message(m.texte("id"))
                if (local != null && !local.vrai("indechiffrable")) continue
                base.ecrireMessage(m)
            }
            personnes?.forEach { p -> if (base.personne(p.jsonObject.texte("id")) == null) base.ecrirePersonne(p.jsonObject) }
            groupes?.forEach { g -> if (base.groupe(g.jsonObject.texte("id")) == null) base.ecrireGroupe(g.jsonObject) }
            conversations?.forEach { c -> base.ecrireConversation(c.jsonObject) }
        }
        base.signaler()
    }
}
