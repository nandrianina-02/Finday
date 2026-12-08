package com.finday.app

import com.finday.app.core.crash.RapportPlantage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rapport de plantage (FINDAY.md 11) : noms de classes et lignes de pile, jamais un message d'exception. */
class RapportPlantageTest {

    private class ErreurMetier(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

    @Test
    fun leMessageDeLExceptionNEstJamaisDansLaTrace() {
        val secret = "Salut Hery, mon code est 482913 et mon numero 0341234567"
        val e = ErreurMetier(secret, IllegalStateException("cause avec 0331234567"))
        val trace = RapportPlantage.trace(e)
        assertFalse(trace.contains("482913"))
        assertFalse(trace.contains("0341234567"))
        assertFalse(trace.contains("0331234567"))
        assertFalse(trace.contains("Hery"))
        // Les noms de classes, eux, y sont : c'est ce qui sert à corriger le plantage.
        assertTrue(trace.startsWith(ErreurMetier::class.java.name))
        assertTrue(trace.contains("Caused by: java.lang.IllegalStateException"))
        assertTrue(trace.contains("  at "))
    }

    @Test
    fun leRapportEntierNePorteAucunMessage() {
        val e = ErreurMetier("texte prive 777000")
        val corps = RapportPlantage.json("5b0f2a47-7d9e-4d6c-9c1e-2f3a4b5c6d7e", 1_700_000_000_000L, 42, "1.0.42", "Marque Modele", 34, RapportPlantage.trace(e))
        assertFalse(corps.contains("777000"))
        val objet = Json.parseToJsonElement(corps).jsonObject
        assertEquals(setOf("id", "date", "versionCode", "versionNom", "appareil", "android", "trace"), objet.keys)
        assertEquals(42, objet.getValue("versionCode").jsonPrimitive.int)
        assertEquals(34, objet.getValue("android").jsonPrimitive.int)
    }

    @Test
    fun uneCauseCirculaireNeBoucleSurRien() {
        // Exception sans cause transmise : sa cause reste libre et initCause peut fermer le cycle
        // (un constructeur qui passe une cause nulle la fige, et initCause lèverait une erreur).
        val a = Exception("a")
        val b = Exception("b", a)
        a.initCause(b)
        val trace = RapportPlantage.trace(a)
        assertTrue(trace.isNotEmpty())
        assertTrue(trace.length <= RapportPlantage.TRACE_MAX)
    }

    @Test
    fun laTraceRespecteLaTailleMaximaleEtResteEnAscii() {
        val e = ErreurMetier("x")
        e.stackTrace = Array(5_000) { StackTraceElement("com.finday.app.Classe$it", "méthodeÉlaborée", "Fichier.kt", it) }
        val trace = RapportPlantage.trace(e)
        assertTrue(trace.length <= RapportPlantage.TRACE_MAX)
        assertTrue(trace.all { it == '\n' || it.code in 32..126 })
    }

    @Test
    fun lesChampsLongsSontRognesAuxLimitesDuServeur() {
        val corps = RapportPlantage.json("id", 0L, 1, "v".repeat(80), "a".repeat(300), 30, "t")
        val objet = Json.parseToJsonElement(corps).jsonObject
        assertEquals(40, objet.getValue("versionNom").jsonPrimitive.content.length)
        assertEquals(100, objet.getValue("appareil").jsonPrimitive.content.length)
    }

    @Test
    fun leFichierEstGardeSauSiLeServeurLAccepteOuLeRefuseDeFinitivement() {
        assertTrue(RapportPlantage.effacerApres(200))
        assertTrue(RapportPlantage.effacerApres(204))
        assertTrue(RapportPlantage.effacerApres(400))
        // Route pas encore en ligne, limite horaire, panne : on réessaiera au lancement suivant.
        assertFalse(RapportPlantage.effacerApres(404))
        assertFalse(RapportPlantage.effacerApres(429))
        assertFalse(RapportPlantage.effacerApres(500))
        assertFalse(RapportPlantage.effacerApres(503))
    }
}
