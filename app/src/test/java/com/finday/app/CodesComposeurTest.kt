package com.finday.app

import com.finday.app.core.util.CodeComposeur
import com.finday.app.core.util.CodesComposeur
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodesComposeurTest {
    @Test
    fun imeiEtCodesSecrets() {
        assertEquals(CodeComposeur.Imei, CodesComposeur.classer("*#06#"))
        assertEquals(CodeComposeur.Secret("4636"), CodesComposeur.classer("*#*#4636#*#*"))
        assertTrue(CodesComposeur.immediat("*#06#"))
        assertTrue(CodesComposeur.immediat("*#*#4636#*#*"))
        // Code secret incomplet : rien pendant la frappe.
        assertFalse(CodesComposeur.immediat("*#*#4636#"))
    }

    @Test
    fun codesDeFabricant() {
        for (code in listOf("*#0*#", "*#1234#", "*#0228#", "*#9900#", "*#2663#", "*#07#")) {
            assertEquals(code, CodeComposeur.Fabricant(code), CodesComposeur.classer(code))
        }
        assertFalse(CodesComposeur.immediat("*#0*#"))
    }

    @Test
    fun codesDuReseau() {
        for (code in listOf("*123#", "#123#", "**21*0341234567#", "*#21#", "*#43#", "##002#", "*31#0341234567", "*#21*11#", "#31#0341234567")) {
            assertEquals(code, CodeComposeur.Reseau, CodesComposeur.classer(code))
        }
    }

    @Test
    fun numeros() {
        assertEquals(CodeComposeur.Numero, CodesComposeur.classer("0341234567"))
        assertEquals(CodeComposeur.Numero, CodesComposeur.classer("+261341234567"))
        assertEquals(CodeComposeur.Numero, CodesComposeur.classer(""))
        assertFalse(CodesComposeur.estCode("0341234567"))
        assertTrue(CodesComposeur.estCode("*123#"))
    }
}
