package com.finday.app

import com.finday.app.core.util.Operator
import com.finday.app.core.util.Operators
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OperatorsTest {
    @Test
    fun prefixes() {
        assertEquals(Operator.YAS, Operators.of("034 12 345 67"))
        assertEquals(Operator.YAS, Operators.of("+261 38 44 456 28"))
        assertEquals(Operator.ORANGE, Operators.of("0321234567"))
        assertEquals(Operator.ORANGE, Operators.of("+261371234567"))
        assertEquals(Operator.AIRTEL, Operators.of("00261331234567"))
        assertEquals(Operator.BIP, Operators.of("0391234567"))
        assertEquals(Operator.FIXE, Operators.of("0202212345"))
    }

    @Test
    fun horsMadagascar() {
        assertNull(Operators.of("+33612345678"))
        assertNull(Operators.of("MVola"))
        assertNull(Operators.of("321"))
    }

    @Test
    fun nomsDeSim() {
        assertEquals(Operator.YAS, Operators.ofCarrierName("YAS MG"))
        assertEquals(Operator.YAS, Operators.ofCarrierName("Telma"))
        assertEquals(Operator.AIRTEL, Operators.ofCarrierName("Airtel MG"))
        assertNull(Operators.ofCarrierName("Free"))
    }
}
