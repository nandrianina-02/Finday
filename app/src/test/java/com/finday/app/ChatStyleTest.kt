package com.finday.app

import com.finday.app.core.theme.Accent
import com.finday.app.core.theme.ChatBackground
import com.finday.app.core.theme.ChatStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatStyleTest {
    @Test
    fun allerRetour() {
        val style = ChatStyle(Accent.CORAIL, ChatBackground.PHOTO, Accent.BLEU, "a.jpg", 0.6f, true, 1.25f)
        assertEquals(style, ChatStyle.decode(style.encode()))
        assertEquals(ChatStyle(), ChatStyle.decode(ChatStyle().encode()))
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
