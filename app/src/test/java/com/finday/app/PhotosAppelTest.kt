package com.finday.app

import com.finday.app.core.appel.FiltrePhoto
import com.finday.app.core.appel.PhotoResolue
import com.finday.app.core.appel.PhotosAppel
import com.finday.app.core.appel.ReglagePhotoAppel
import com.finday.app.core.appel.ReglagesPhotosAppel
import com.finday.app.core.appel.RenduPhoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhotosAppelTest {
    private val photoContact = "content://com.android.contacts/contacts/12/photo"

    @Test
    fun clesNormalisees() {
        assertEquals("tel:341234567", PhotosAppel.cleTelephone("+261 34 12 345 67"))
        assertEquals(PhotosAppel.cleTelephone("034 12 345 67"), PhotosAppel.cleTelephone("+261341234567"))
        assertNull(PhotosAppel.cleTelephone(null))
        assertNull(PhotosAppel.cleTelephone(""))
        assertEquals("net:abc", PhotosAppel.cleInternet("abc"))
        assertNull(PhotosAppel.cleInternet(" "))
    }

    @Test
    fun rienSansReglage() {
        val r = ReglagesPhotosAppel()
        assertNull(PhotosAppel.resoudre(r, listOf("tel:341234567"), photoContact))
    }

    @Test
    fun reglageGeneralAvecPhotoDuContact() {
        val rendu = RenduPhoto(FiltrePhoto.SEPIA, 4f, 0.5f)
        val r = ReglagesPhotosAppel(pleinEcran = true, defaut = rendu)
        assertEquals(PhotoResolue(null, photoContact, rendu), PhotosAppel.resoudre(r, listOf("tel:341234567"), photoContact))
        // Sans photo de contact, le réglage général ne peut rien afficher.
        assertNull(PhotosAppel.resoudre(r, listOf("tel:341234567"), null))
    }

    @Test
    fun reglagePropreLEmporte() {
        val propre = ReglagePhotoAppel(fichier = "a.jpg", rendu = RenduPhoto(FiltrePhoto.NOIR_BLANC, 0f, 0.2f))
        val r = ReglagesPhotosAppel(pleinEcran = true, parCorrespondant = mapOf("tel:341234567" to propre))
        assertEquals(PhotoResolue("a.jpg", null, propre.rendu), PhotosAppel.resoudre(r, listOf(null, "tel:341234567"), photoContact))
        // Réglage propre sans photo choisie : la photo du contact, avec son rendu à lui.
        val surContact = r.copy(parCorrespondant = mapOf("tel:341234567" to propre.copy(fichier = null)))
        assertEquals(PhotoResolue(null, photoContact, propre.rendu), PhotosAppel.resoudre(surContact, listOf("tel:341234567"), photoContact))
        // Le compte Internet passe avant le numéro.
        val deux = r.copy(parCorrespondant = mapOf("tel:341234567" to propre, "net:u1" to propre.copy(fichier = "b.jpg")))
        assertEquals("b.jpg", PhotosAppel.resoudre(deux, listOf("net:u1", "tel:341234567"), null)?.fichier)
    }

    @Test
    fun allerRetour() {
        val r = ReglagesPhotosAppel(
            pleinEcran = true,
            defaut = RenduPhoto(FiltrePhoto.FROID, 8f, 0.4f),
            parCorrespondant = mapOf("net:u1" to ReglagePhotoAppel("x.jpg", RenduPhoto(FiltrePhoto.VIF, 2f, 0.1f), "Rado")),
        )
        assertEquals(r, PhotosAppel.decoder(PhotosAppel.encoder(r)))
    }

    @Test
    fun lectureTolerante() {
        assertEquals(ReglagesPhotosAppel(), PhotosAppel.decoder(null))
        assertEquals(ReglagesPhotosAppel(), PhotosAppel.decoder("pas du json"))
        val lu = PhotosAppel.decoder(
            """{"pleinEcran":true,"defaut":{"filtre":"INCONNU","flou":99,"assombrir":-1},""" +
                """"parCorrespondant":{"tel:1":{"fichier":"../../x.jpg"}},"autre":1}""",
        )
        assertEquals(true, lu.pleinEcran)
        assertEquals(FiltrePhoto.AUCUN, lu.defaut.filtre)
        assertEquals(24f, lu.defaut.flou, 0.001f)
        assertEquals(0f, lu.defaut.assombrir, 0.001f)
        // Un nom de fichier ne remonte jamais vers un autre dossier.
        assertEquals("x.jpg", lu.parCorrespondant["tel:1"]?.fichier)
    }
}
