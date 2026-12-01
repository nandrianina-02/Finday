package com.finday.app

import com.finday.app.data.mms.MmsPdu
import com.finday.app.data.mms.MmsStatus
import com.finday.app.data.mms.MmsType
import com.finday.app.data.mms.PduPart
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class MmsPduTest {

    private fun avis(): ByteArray {
        val o = ByteArrayOutputStream()
        fun w(vararg v: Int) = v.forEach { o.write(it) }
        fun t(s: String) { o.write(s.toByteArray()); o.write(0) }
        w(0x8C, 0x82)
        w(0x98); t("tx-42")
        w(0x8D, 0x92)
        val de = "+261341234567/TYPE=PLMN"
        w(0x89, de.length + 2, 0x80); t(de)
        w(0x8A, 0x80)
        w(0x8E, 0x02, 0x01, 0xF4)
        w(0x88, 0x05, 0x81, 0x03, 0x03, 0xF4, 0x80)
        w(0x83); t("http://mmsc.exemple.mg/abc")
        return o.toByteArray()
    }

    @Test
    fun lectureDunAvis() {
        val p = MmsPdu.parse(avis())
        assertEquals(MmsType.NOTIFICATION_IND, p.messageType)
        assertEquals("tx-42", p.transactionId)
        assertEquals("+261341234567", p.from)
        assertEquals(500L, p.messageSize)
        assertEquals("http://mmsc.exemple.mg/abc", p.contentLocation)
        assertTrue(p.expiry > System.currentTimeMillis())
    }

    @Test
    fun envoiRelu() {
        val image = ByteArray(3000) { (it % 251).toByte() }
        val parts = listOf(
            PduPart("application/smil", MmsPdu.smil(listOf("image0.jpg"), "text0.txt").toByteArray(), contentId = "smil", contentLocation = "smil.xml", charset = 106),
            PduPart("text/plain", "Bonjour à tous".toByteArray(), contentId = "text0", contentLocation = "text0.txt", charset = 106),
            PduPart("image/jpeg", image, name = "image0.jpg", contentId = "image0", contentLocation = "image0.jpg"),
        )
        val octets = MmsPdu.sendRequest("tx-1", listOf("034 12 345 67", "+261331234567"), "Été", parts, 1_764_000_000L)
        val p = MmsPdu.parse(octets)
        assertEquals(MmsType.SEND_REQ, p.messageType)
        assertEquals("tx-1", p.transactionId)
        assertEquals(listOf("0341234567", "+261331234567"), p.to)
        assertEquals("Été", p.subject)
        assertEquals("application/vnd.wap.multipart.related", p.contentType)
        assertEquals(3, p.parts.size)
        assertEquals("Bonjour à tous", p.parts[1].text())
        assertEquals("<text0>", p.parts[1].contentId)
        assertEquals("image/jpeg", p.parts[2].contentType)
        assertEquals("image0.jpg", p.parts[2].contentLocation)
        assertArrayEquals(image, p.parts[2].data)
        assertEquals(1_764_000_000_000L, p.date)
    }

    @Test
    fun accuseDeTelechargement() {
        val p = MmsPdu.parse(MmsPdu.notifyResponse("tx-42", MmsStatus.RETRIEVED))
        assertEquals(MmsType.NOTIFYRESP_IND, p.messageType)
        assertEquals("tx-42", p.transactionId)
    }

    @Test
    fun adresses() {
        assertEquals("+261341234567/TYPE=PLMN", MmsPdu.formatAddress("+261 34 12 345 67"))
        assertEquals("a@b.mg", MmsPdu.formatAddress("a@b.mg"))
    }
}
