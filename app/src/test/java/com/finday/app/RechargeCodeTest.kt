package com.finday.app

import com.finday.app.core.util.Operator
import com.finday.app.data.recharge.RechargeCode
import com.finday.app.data.recharge.StableReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RechargeCodeTest {
    @Test
    fun extraction() {
        assertEquals("12345678901234", RechargeCode.extract("1234 5678 9012 34"))
        assertEquals("12345678901234", RechargeCode.extract("Code : 1234-5678-9012-34\n"))
        assertEquals("98765432109876", RechargeCode.extract("Série 42  9876 5432 1098 76"))
        assertNull(RechargeCode.extract("1234"))
        assertNull(RechargeCode.extract(""))
    }

    @Test
    fun formats() {
        assertTrue(RechargeCode.isValidTemplate("*888*{code}#"))
        assertTrue(RechargeCode.isValidTemplate("#321*{code}#"))
        assertTrue(RechargeCode.isValidTemplate("202{code}"))
        assertTrue(RechargeCode.isUssd("#321*{code}#"))
        assertFalse(RechargeCode.isUssd("202{code}"))
        assertFalse(RechargeCode.isValidTemplate("*100#"))
        assertFalse(RechargeCode.isValidTemplate("{code}"))
        assertFalse(RechargeCode.isValidTemplate("abc{code}"))
        assertEquals("20212345678901234", RechargeCode.ussd("202{code}", "12345678901234"))
        assertEquals("*100*12345678901234#", RechargeCode.ussd("*100*{code}#", "12345678901234"))
    }

    @Test
    fun marques() {
        assertEquals(Operator.YAS, RechargeCode.brandOf("CARTE YAS 1000 Ar"))
        assertEquals(Operator.ORANGE, RechargeCode.brandOf("orange recharge"))
        assertEquals(Operator.AIRTEL, RechargeCode.brandOf("AIRTEL"))
        assertNull(RechargeCode.brandOf("carte de recharge"))
    }

    @Test
    fun lectureStable() {
        val s = StableReading(3)
        assertNull(s.offer("111"))
        assertNull(s.offer("111"))
        assertNull(s.offer("112"))
        assertNull(s.offer("112"))
        assertEquals("112", s.offer("112"))
    }
}
