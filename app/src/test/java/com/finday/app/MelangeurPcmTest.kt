package com.finday.app

import com.finday.app.core.enregistrement.MelangeurPcm
import com.finday.app.core.enregistrement.SourcePcm
import com.finday.app.core.enregistrement.TAUX_CIBLE
import com.finday.app.core.enregistrement.pcm16
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MelangeurPcmTest {

    @Test
    fun octetsPetitBoutiste() {
        // 0x0102 = 258, puis 0xFFFE = -2 ; l'octet isolé final est ignoré.
        val pcm = pcm16(byteArrayOf(0x02, 0x01, 0xFE.toByte(), 0xFF.toByte(), 0x7F))
        assertArrayEquals(shortArrayOf(258, -2), pcm)
    }

    @Test
    fun tauxCibleSansRegle() {
        val m = MelangeurPcm()
        m.ajouter(SourcePcm.MICRO, shortArrayOf(1, 2, 3, 4), TAUX_CIBLE, 1)
        assertArrayEquals(shortArrayOf(1, 2, 3, 4, 0, 0), m.extraire(6))
    }

    @Test
    fun sommeDesDeuxVoixBornee() {
        val m = MelangeurPcm()
        m.ajouter(SourcePcm.MICRO, shortArrayOf(100, 30_000, -30_000), TAUX_CIBLE, 1)
        m.ajouter(SourcePcm.RECU, shortArrayOf(-40, 30_000, -30_000), TAUX_CIBLE, 1)
        assertArrayEquals(shortArrayOf(60, Short.MAX_VALUE, Short.MIN_VALUE), m.extraire(3))
    }

    @Test
    fun stereoRamenneeEnMono() {
        val m = MelangeurPcm()
        m.ajouter(SourcePcm.RECU, shortArrayOf(100, 300, -50, 50), TAUX_CIBLE, 2)
        assertArrayEquals(shortArrayOf(200, 0), m.extraire(2))
    }

    @Test
    fun reechantillonnageGardeLaDuree() {
        val m = MelangeurPcm()
        // Une seconde à 48 kHz, livrée par blocs de 10 ms comme libwebrtc : 16 000 échantillons en sortie, à une trame près.
        repeat(100) { m.ajouter(SourcePcm.RECU, ShortArray(480) { 1000 }, 48_000, 1) }
        val sortie = m.extraire(TAUX_CIBLE + 100)
        val nonNuls = sortie.count { it.toInt() != 0 }
        assertTrue("attendu ~16000, obtenu $nonNuls", nonNuls in (TAUX_CIBLE - 2)..TAUX_CIBLE)
        // Un signal constant le reste après interpolation.
        assertTrue(sortie.take(nonNuls).all { it.toInt() == 1000 })
    }

    @Test
    fun reechantillonnage44100SansDerive() {
        val m = MelangeurPcm()
        repeat(100) { m.ajouter(SourcePcm.MICRO, ShortArray(441) { 500 }, 44_100, 1) }
        val nonNuls = m.extraire(TAUX_CIBLE + 100).count { it.toInt() != 0 }
        assertTrue("attendu ~16000, obtenu $nonNuls", nonNuls in (TAUX_CIBLE - 3)..TAUX_CIBLE)
    }

    @Test
    fun silenceQuandUneSourceNaRienLivre() {
        val m = MelangeurPcm()
        m.ajouter(SourcePcm.MICRO, shortArrayOf(7, 7), TAUX_CIBLE, 1)
        assertTrue(m.aLivre(SourcePcm.MICRO))
        assertFalse(m.aLivre(SourcePcm.RECU))
        assertArrayEquals(shortArrayOf(7, 7, 0), m.extraire(3))
    }

    @Test
    fun retardBorneParLaCapacite() {
        val m = MelangeurPcm()
        // Plus de deux secondes d'avance : les plus anciens échantillons sont abandonnés, le retard ne grandit pas.
        val trop = TAUX_CIBLE * 3
        m.ajouter(SourcePcm.MICRO, ShortArray(trop) { 5 }, TAUX_CIBLE, 1)
        val tout = m.extraire(trop)
        assertEquals(TAUX_CIBLE * 2, tout.count { it.toInt() == 5 })
    }
}
