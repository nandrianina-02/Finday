package com.finday.app

import com.finday.app.core.theme.Accent
import com.finday.app.core.theme.ChatBackground
import com.finday.app.core.theme.ChatStyle
import com.finday.app.data.chat.FondsEnLigne
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatStyleTest {
    @Test
    fun allerRetour() {
        val style = ChatStyle(Accent.CORAIL, ChatBackground.PHOTO, Accent.BLEU, "a.jpg", 0.6f, true, 1.25f)
        assertEquals(style, ChatStyle.decode(style.encode()))
        assertEquals(ChatStyle(), ChatStyle.decode(ChatStyle().encode()))
    }

    @Test
    fun flouLuEtBorne() {
        val style = ChatStyle(background = ChatBackground.PHOTO, photo = "en-ligne-11.jpg", blur = 12f)
        assertEquals(style, ChatStyle.decode(style.encode()))
        // Style écrit avant l'arrivée du flou : photo nette.
        assertEquals(0f, ChatStyle.decode("|photo||a.jpg|0.4|0|").blur)
        assertEquals(24f, ChatStyle.decode("|photo||a.jpg|0.4|0||99").blur)
    }

    @Test
    fun chaqueFondRevientTelQuel() {
        // Une clé en double ferait ouvrir une discussion sur le mauvais fond.
        assertEquals(ChatBackground.entries.size, ChatBackground.entries.map { it.key }.toSet().size)
        ChatBackground.entries.forEach { fond ->
            assertEquals(fond, ChatStyle.decode(ChatStyle(background = fond).encode()).background)
        }
    }

    @Test
    fun fondsEnLigneNommesPourLeNettoyage() {
        val noms = FondsEnLigne.CATALOGUE.map { FondsEnLigne.nomFichier(it) }
        assertEquals(noms.size, noms.toSet().size)
        noms.forEach { assertTrue(it.startsWith(FondsEnLigne.PREFIXE)) }
    }

    @Test
    fun premierFormatToujoursLu() {
        assertEquals(ChatStyle(Accent.VIOLET, ChatBackground.POINTS), ChatStyle.decode("violet|points"))
    }

    @Test
    fun valeursInvalidesRamenees() {
        assertEquals(ChatStyle(), ChatStyle.decode(null))
        assertEquals(ChatStyle(), ChatStyle.decode("x|y|z||abc|9|NaN"))
        assertEquals(0.8f, ChatStyle.decode("|uni|||5").dim)
    }
}
