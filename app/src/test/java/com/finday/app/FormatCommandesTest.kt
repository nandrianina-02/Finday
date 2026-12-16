package com.finday.app

import com.finday.app.sync.CommandeWeb
import com.finday.app.sync.FormatCommandes
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatCommandesTest {
    private fun lire(json: String) = FormatCommandes.lire(Json.parseToJsonElement(json).jsonObject)

    private val c = "0123456789abcdef"

    @Test
    fun smsInchange() {
        val sms = lire("""{"v":1,"type":"sms","a":["0341234567"],"t":"Bonjour","d":1}""") as CommandeWeb.Sms
        assertEquals(listOf("0341234567"), sms.adresses)
        assertNull(sms.sim)
        assertEquals(2, (lire("""{"v":1,"type":"sms","a":["0341234567"],"t":"x","sim":2}""") as CommandeWeb.Sms).sim)
        // SIM présente mais invalide : refusée, pas ignorée.
        assertNull(lire("""{"v":1,"type":"sms","a":["0341234567"],"t":"x","sim":5}"""))
        assertNull(lire("""{"v":1,"type":"sms","a":["Airtel"],"t":"x"}"""))
    }

    @Test
    fun etatsDeConversation() {
        for (type in listOf("lu", "epingler", "archiver", "sourdine", "indesirable", "bloquer")) {
            val e = lire("""{"v":1,"type":"$type","c":"$c","val":true}""") as CommandeWeb.Etat
            assertEquals(type, e.type)
            assertEquals(c, e.conversation)
            assertTrue(e.valeur)
        }
        // val obligatoire, booléen véritable.
        assertNull(lire("""{"v":1,"type":"archiver","c":"$c"}"""))
        assertNull(lire("""{"v":1,"type":"archiver","c":"$c","val":"true"}"""))
        assertNull(lire("""{"v":1,"type":"archiver","c":"$c","val":1}"""))
        // Identifiant de conversation : 16 hexadécimaux minuscules exactement.
        assertNull(lire("""{"v":1,"type":"archiver","c":"0123456789ABCDEF","val":true}"""))
        assertNull(lire("""{"v":1,"type":"archiver","c":"0123","val":true}"""))
    }

    @Test
    fun suppressions() {
        assertEquals(c, (lire("""{"v":1,"type":"supprimer","c":"$c"}""") as CommandeWeb.Supprimer).conversation)
        val m = lire("""{"v":1,"type":"supprimer_messages","c":"$c","ids":["s12","m7","s12"]}""") as CommandeWeb.SupprimerMessages
        assertEquals(listOf("s12", "m7"), m.ids)
        assertNull(lire("""{"v":1,"type":"supprimer_messages","c":"$c","ids":[]}"""))
        assertNull(lire("""{"v":1,"type":"supprimer_messages","c":"$c","ids":["a12"]}"""))
        val trop = (1..101).joinToString(",") { "\"s$it\"" }
        assertNull(lire("""{"v":1,"type":"supprimer_messages","c":"$c","ids":[$trop]}"""))
        val a = lire("""{"v":1,"type":"supprimer_appels","ids":["a99","a100"]}""") as CommandeWeb.SupprimerAppels
        assertEquals(listOf(99L, 100L), a.ids)
        assertNull(lire("""{"v":1,"type":"supprimer_appels","ids":["s99"]}"""))
    }

    @Test
    fun appeler() {
        val a = lire("""{"v":1,"type":"appeler","n":"+261341234567","sim":1}""") as CommandeWeb.Appeler
        assertEquals("+261341234567", a.numero)
        assertEquals(1, a.sim)
        assertNull((lire("""{"v":1,"type":"appeler","n":"0341234567"}""") as CommandeWeb.Appeler).sim)
        // Jamais de code USSD à distance (mobile money), ni de lettres.
        assertNull(lire("""{"v":1,"type":"appeler","n":"*111#"}"""))
        assertNull(lire("""{"v":1,"type":"appeler","n":"#123"}"""))
        assertNull(lire("""{"v":1,"type":"appeler","n":"Airtel"}"""))
        assertEquals("0341234567", (lire("""{"v":1,"type":"appeler","n":"034 12 345 67"}""") as CommandeWeb.Appeler).numero)
        assertNull(lire("""{"v":1,"type":"appeler","n":"12"}"""))
    }

    @Test
    fun formeInconnueRefusee() {
        assertNull(lire("""{"v":2,"type":"archiver","c":"$c","val":true}"""))
        assertNull(lire("""{"v":1,"type":"formater","c":"$c"}"""))
        assertNull(lire("""{"v":1}"""))
        assertTrue(FormatCommandes.ACTIONS.containsAll(listOf("sms", "appeler", "supprimer_appels")))
    }

    private val maintenant = 1_800_000_000_000L
    private val heure = 60 * 60 * 1000L

    private fun lireA(json: String) = FormatCommandes.lire(Json.parseToJsonElement(json).jsonObject, maintenant)

    @Test
    fun programmer() {
        val q = maintenant + heure
        val p = lireA("""{"v":1,"type":"programmer","a":["0341234567"],"t":"Rappel","q":$q,"sim":2}""") as CommandeWeb.Programmer
        assertEquals(listOf("0341234567"), p.adresses)
        assertEquals("Rappel", p.texte)
        assertEquals(q, p.quand)
        assertEquals(2, p.sim)
        assertNull((lireA("""{"v":1,"type":"programmer","a":["0341234567"],"t":"x","q":$q}""") as CommandeWeb.Programmer).sim)
        // Dans le passé, à plus d'un an, absente ou écrite en texte : refusée.
        assertNull(lireA("""{"v":1,"type":"programmer","a":["0341234567"],"t":"x","q":${maintenant - 1}}"""))
        assertNull(lireA("""{"v":1,"type":"programmer","a":["0341234567"],"t":"x","q":${maintenant + 367 * 24 * heure}}"""))
        assertNull(lireA("""{"v":1,"type":"programmer","a":["0341234567"],"t":"x"}"""))
        assertNull(lireA("""{"v":1,"type":"programmer","a":["0341234567"],"t":"x","q":"$q"}"""))
        // Mêmes règles que l'envoi immédiat pour les destinataires et le texte.
        assertNull(lireA("""{"v":1,"type":"programmer","a":["Airtel"],"t":"x","q":$q}"""))
        assertNull(lireA("""{"v":1,"type":"programmer","a":["0341234567"],"t":" ","q":$q}"""))
        val onze = (1..11).joinToString(",") { "\"03412345$it\"" }
        assertNull(lireA("""{"v":1,"type":"programmer","a":[$onze],"t":"x","q":$q}"""))
    }

    @Test
    fun actionsSurUnProgramme() {
        val q = maintenant + heure
        val m = lireA("""{"v":1,"type":"modifier_programme","id":"p12","t":"Nouveau","q":$q}""") as CommandeWeb.ModifierProgramme
        assertEquals(12L, m.id)
        assertEquals("Nouveau", m.texte)
        assertEquals(q, m.quand)
        assertNull(lireA("""{"v":1,"type":"modifier_programme","id":"p12","t":"Nouveau","q":${maintenant - heure}}"""))
        assertNull(lireA("""{"v":1,"type":"modifier_programme","id":"p12","q":$q}"""))
        assertEquals(7L, (lireA("""{"v":1,"type":"annuler_programme","id":"p7"}""") as CommandeWeb.AnnulerProgramme).id)
        assertEquals(7L, (lireA("""{"v":1,"type":"envoyer_programme","id":"p7"}""") as CommandeWeb.EnvoyerProgramme).id)
        // Identifiant : « p » suivi de chiffres, rien d'autre.
        assertNull(lireA("""{"v":1,"type":"annuler_programme","id":"12"}"""))
        assertNull(lireA("""{"v":1,"type":"annuler_programme","id":"s12"}"""))
        assertNull(lireA("""{"v":1,"type":"envoyer_programme","id":"p"}"""))
        assertTrue(FormatCommandes.ACTIONS.containsAll(listOf("programmer", "modifier_programme", "annuler_programme", "envoyer_programme")))
    }
}
