package com.finday.app.data.mms

import java.io.ByteArrayOutputStream

/*
 * Encodage binaire des MMS (OMA MMS Encapsulation, en-têtes WSP). Android
 * transporte les MMS (APN, HTTP vers le serveur de l'opérateur) mais laisse
 * à l'application SMS par défaut le soin de lire et d'écrire ces messages.
 * Écrit sans dépendance Android pour être testé hors appareil.
 *
 * Seul ce dont Finday a besoin est couvert : lire un avis de MMS
 * (m-notification-ind) et un MMS téléchargé (m-retrieve-conf), écrire un
 * envoi (m-send-req) et l'accusé de téléchargement (m-notifyresp-ind).
 * Tout en-tête inconnu est sauté sans interrompre la lecture.
 */

object MmsType {
    const val SEND_REQ = 0x80
    const val SEND_CONF = 0x81
    const val NOTIFICATION_IND = 0x82
    const val NOTIFYRESP_IND = 0x83
    const val RETRIEVE_CONF = 0x84
}

/** Statuts d'un accusé m-notifyresp-ind. */
object MmsStatus {
    const val RETRIEVED = 0x81
    const val DEFERRED = 0x83
}

class PduException(message: String) : Exception(message)

class PduPart(
    val contentType: String,
    val data: ByteArray,
    val name: String? = null,
    val contentLocation: String? = null,
    val contentId: String? = null,
    /** Jeu de caractères IANA (106 = UTF-8), 0 si non précisé. */
    val charset: Int = 0,
) {
    val isText: Boolean get() = contentType.startsWith("text/plain", ignoreCase = true)
    val isSmil: Boolean get() = contentType.contains("smil", ignoreCase = true)

    fun text(): String {
        val cs = when (charset) {
            3 -> Charsets.US_ASCII
            4 -> Charsets.ISO_8859_1
            1000 -> Charsets.UTF_16
            else -> Charsets.UTF_8
        }
        return String(data, cs)
    }
}

class Pdu(
    val messageType: Int,
    val transactionId: String? = null,
    val from: String? = null,
    val to: List<String> = emptyList(),
    val cc: List<String> = emptyList(),
    val subject: String? = null,
    val contentLocation: String? = null,
    val messageSize: Long = 0L,
    /** Date d'expiration en millisecondes, 0 si absente. */
    val expiry: Long = 0L,
    /** Date d'envoi en millisecondes, 0 si absente. */
    val date: Long = 0L,
    val messageId: String? = null,
    val responseStatus: Int = 0,
    val retrieveStatus: Int = 0,
    val contentType: String? = null,
    val parts: List<PduPart> = emptyList(),
)

/** Table des types de contenu WSP « bien connus », indexée par leur code. */
private val wellKnownTypes = mapOf(
    0x00 to "*/*", 0x01 to "text/*", 0x02 to "text/html", 0x03 to "text/plain",
    0x06 to "text/x-vCalendar", 0x07 to "text/x-vCard", 0x08 to "text/vnd.wap.wml",
    0x0C to "multipart/mixed", 0x0F to "multipart/alternative",
    0x1D to "image/gif", 0x1E to "image/jpeg", 0x1F to "image/tiff", 0x20 to "image/png",
    0x21 to "image/vnd.wap.wbmp", 0x22 to "application/vnd.wap.multipart.*",
    0x23 to "application/vnd.wap.multipart.mixed", 0x26 to "application/vnd.wap.multipart.alternative",
    0x27 to "application/xml", 0x28 to "text/xml", 0x33 to "application/vnd.wap.multipart.related",
    0x3E to "application/vnd.wap.mms-message",
)

private class Reader(private val b: ByteArray) {
    var pos = 0

    val eof: Boolean get() = pos >= b.size

    fun peek(): Int {
        if (pos >= b.size) throw PduException("fin inattendue")
        return b[pos].toInt() and 0xFF
    }

    fun u8(): Int = peek().also { pos++ }

    fun uintvar(): Long {
        var r = 0L
        repeat(5) {
            val c = u8()
            r = (r shl 7) or (c and 0x7F).toLong()
            if (c and 0x80 == 0) return r
        }
        throw PduException("uintvar trop long")
    }

    fun valueLength(): Int {
        val c = u8()
        return when {
            c < 31 -> c
            c == 31 -> uintvar().toInt()
            else -> throw PduException("longueur attendue")
        }
    }

    fun bytes(n: Int): ByteArray {
        if (n < 0 || pos + n > b.size) throw PduException("longueur hors limites")
        return b.copyOfRange(pos, pos + n).also { pos += n }
    }

    /** Text-string ou Quoted-string, terminée par un octet nul. */
    fun text(): String {
        if (!eof && (peek() == 0x7F || peek() == 0x22)) pos++
        val debut = pos
        while (pos < b.size && b[pos] != 0.toByte()) pos++
        val s = String(b, debut, pos - debut, Charsets.UTF_8)
        if (pos < b.size) pos++
        return s
    }

    fun longInteger(): Long {
        val n = u8()
        if (n > 8) throw PduException("entier long invalide")
        var r = 0L
        repeat(n) { r = (r shl 8) or u8().toLong() }
        return r
    }

    fun integer(): Long = if (peek() >= 0x80) (u8() and 0x7F).toLong() else longInteger()

    /** Encoded-string-value : texte simple, ou longueur + jeu de caractères + texte. */
    fun encodedString(): String {
        if (peek() >= 0x20) return text()
        val len = valueLength()
        val fin = pos + len
        val charset = integer().toInt()
        var dernier = fin
        while (dernier > pos && b[dernier - 1] == 0.toByte()) dernier--
        if (pos < dernier && (b[pos].toInt() and 0xFF) == 0x7F) pos++
        val cs = if (charset == 4) Charsets.ISO_8859_1 else Charsets.UTF_8
        val s = String(b, pos, maxOf(0, dernier - pos), cs)
        pos = fin
        return s
    }

    /** Saute une valeur selon la règle générale d'encodage WSP. */
    fun skipValue() {
        val c = peek()
        when {
            c < 31 -> { pos++; pos += c }
            c == 31 -> { pos++; val n = uintvar(); pos += n.toInt() }
            c < 0x80 -> text()
            else -> pos++
        }
    }

    private fun media(): String {
        val c = peek()
        return when {
            c >= 0x80 -> wellKnownTypes[u8() and 0x7F] ?: "application/octet-stream"
            c >= 0x20 -> text()
            else -> wellKnownTypes[longInteger().toInt()] ?: "application/octet-stream"
        }
    }

    /** Content-type : type et paramètres utiles (charset, name). */
    fun contentType(): Triple<String, Int, String?> {
        val c = peek()
        if (c >= 0x20) return Triple(media(), 0, null)
        val len = valueLength()
        val fin = pos + len
        val type = media()
        var charset = 0
        var name: String? = null
        while (pos < fin) {
            val t = peek()
            if (t >= 0x80) {
                pos++
                when (t and 0x7F) {
                    0x01 -> charset = integer().toInt()
                    0x05, 0x06, 0x17, 0x18 -> name = text()
                    else -> skipValue()
                }
            } else {
                text()
                if (pos < fin) skipValue()
            }
        }
        pos = fin
        return Triple(type, charset, name)
    }
}

object MmsPdu {

    fun parse(bytes: ByteArray): Pdu {
        val r = Reader(bytes)
        var type = -1
        var tx: String? = null
        var from: String? = null
        val to = mutableListOf<String>()
        val cc = mutableListOf<String>()
        var subject: String? = null
        var location: String? = null
        var size = 0L
        var expiry = 0L
        var date = 0L
        var messageId: String? = null
        var response = 0
        var retrieve = 0
        var contentType: String? = null
        var parts: List<PduPart> = emptyList()

        while (!r.eof) {
            val h = r.peek()
            if (h < 0x80) {
                // En-tête applicatif en texte : nom puis valeur.
                r.text(); if (!r.eof) r.text()
                continue
            }
            r.pos++
            when (h and 0x7F) {
                0x0C -> type = r.u8()
                0x18 -> tx = r.text()
                0x09 -> {
                    val len = r.valueLength()
                    val fin = r.pos + len
                    if (r.u8() == 0x80 && r.pos < fin) from = clean(r.encodedString())
                    r.pos = fin
                }
                0x17 -> to += clean(r.encodedString())
                0x02 -> cc += clean(r.encodedString())
                0x16 -> subject = r.encodedString().takeIf { it.isNotBlank() }
                0x03 -> location = r.text()
                0x0E -> size = r.longInteger()
                0x08 -> {
                    val len = r.valueLength()
                    val fin = r.pos + len
                    val absolu = r.u8() == 0x80
                    val v = r.integer()
                    expiry = if (absolu) v * 1000 else System.currentTimeMillis() + v * 1000
                    r.pos = fin
                }
                0x05 -> date = r.longInteger() * 1000
                0x0B -> messageId = r.text()
                0x12 -> response = r.u8()
                0x19 -> retrieve = r.u8()
                0x04 -> {
                    val (ct, charset, name) = r.contentType()
                    contentType = ct
                    // Le type de contenu est le dernier en-tête : le corps suit.
                    parts = if (ct.contains("multipart", ignoreCase = true)) {
                        multipart(r)
                    } else {
                        listOf(PduPart(ct, r.bytes(bytes.size - r.pos), name = name, charset = charset))
                    }
                    break
                }
                else -> r.skipValue()
            }
        }
        if (type < 0) throw PduException("type de message absent")
        return Pdu(type, tx, from, to, cc, subject, location, size, expiry, date, messageId, response, retrieve, contentType, parts)
    }

    private fun multipart(r: Reader): List<PduPart> {
        if (r.eof) return emptyList()
        val n = r.uintvar().toInt()
        val out = ArrayList<PduPart>(n)
        repeat(n) {
            val lenEntetes = r.uintvar().toInt()
            val lenDonnees = r.uintvar().toInt()
            val debut = r.pos
            val (ct, charset, name) = r.contentType()
            var location: String? = null
            var cid: String? = null
            while (r.pos < debut + lenEntetes) {
                val h = r.peek()
                if (h >= 0x80) {
                    r.pos++
                    when (h and 0x7F) {
                        0x0E -> location = r.text()
                        0x40 -> cid = r.text()
                        else -> r.skipValue()
                    }
                } else {
                    r.text()
                    if (r.pos < debut + lenEntetes) r.text()
                }
            }
            r.pos = debut + lenEntetes
            out += PduPart(ct, r.bytes(lenDonnees), name ?: location, location, cid, charset)
        }
        return out
    }

    /** « +261341234567/TYPE=PLMN » → « +261341234567 ». */
    private fun clean(address: String): String = address.substringBefore("/TYPE=").trim()

    // --- Écriture ---

    private class Writer {
        val out = ByteArrayOutputStream()
        val size: Int get() = out.size()
        fun u8(v: Int) = out.write(v and 0xFF)
        fun short(v: Int) = u8(v or 0x80)
        fun bytes(b: ByteArray) = out.write(b, 0, b.size)
        fun uintvar(v: Long) {
            val groupes = ArrayList<Int>()
            var x = v
            do {
                groupes += (x and 0x7F).toInt()
                x = x shr 7
            } while (x > 0)
            for (i in groupes.indices.reversed()) u8(groupes[i] or if (i > 0) 0x80 else 0)
        }
        fun text(s: String) {
            val b = s.toByteArray(Charsets.UTF_8)
            if (b.isNotEmpty() && (b[0].toInt() and 0xFF) >= 0x80) u8(0x7F)
            bytes(b)
            u8(0)
        }
        fun quoted(s: String) {
            u8(0x22)
            bytes(s.toByteArray(Charsets.UTF_8))
            u8(0)
        }
        fun valueLength(n: Int) {
            if (n < 31) u8(n) else { u8(31); uintvar(n.toLong()) }
        }
        fun longInteger(v: Long) {
            val b = ArrayList<Int>()
            var x = v
            do {
                b.add(0, (x and 0xFF).toInt())
                x = x shr 8
            } while (x > 0)
            u8(b.size)
            b.forEach { u8(it) }
        }
        fun encodedString(s: String) {
            if (s.all { it.code in 0x20..0x7E }) {
                text(s)
            } else {
                val w = Writer()
                w.short(106)
                w.text(s)
                valueLength(w.size)
                bytes(w.out.toByteArray())
            }
        }
        fun block(w: Writer) {
            valueLength(w.size)
            bytes(w.out.toByteArray())
        }
    }

    /** Adresse au format attendu par le serveur MMS : chiffres et « + », suffixe PLMN. */
    fun formatAddress(address: String): String {
        val a = address.trim()
        if (a.contains('@')) return a
        return a.filter { it.isDigit() || it == '+' } + "/TYPE=PLMN"
    }

    /** Requête d'envoi m-send-req (en-têtes puis corps multipart/related). */
    fun sendRequest(
        transactionId: String,
        to: List<String>,
        subject: String?,
        parts: List<PduPart>,
        dateSeconds: Long,
    ): ByteArray {
        val w = Writer()
        w.short(0x0C); w.short(MmsType.SEND_REQ and 0x7F)
        w.short(0x18); w.text(transactionId)
        w.short(0x0D); w.short(0x12)
        w.short(0x05); w.longInteger(dateSeconds)
        // From : jeton « insérer l'adresse », complété par le serveur de l'opérateur.
        w.short(0x09); w.u8(1); w.short(0x01)
        to.forEach { w.short(0x17); w.encodedString(formatAddress(it)) }
        subject?.takeIf { it.isNotBlank() }?.let { w.short(0x16); w.encodedString(it) }
        w.short(0x0A); w.short(0x00) // classe : personnel
        w.short(0x0F); w.short(0x01) // priorité normale
        w.short(0x06); w.short(0x01) // pas d'accusé de remise
        w.short(0x10); w.short(0x01) // pas d'accusé de lecture

        val smil = parts.firstOrNull { it.isSmil }
        val ct = Writer()
        ct.short(0x33) // application/vnd.wap.multipart.related
        if (smil != null) {
            ct.short(0x0A); ct.text("<${smil.contentId ?: "smil"}>")
            ct.short(0x09); ct.text("application/smil")
        }
        w.short(0x04); w.block(ct)

        w.uintvar(parts.size.toLong())
        parts.forEach { p ->
            val e = Writer()
            val type = Writer()
            type.text(p.contentType)
            if (p.charset != 0) { type.short(0x01); type.short(p.charset) }
            p.name?.let { type.short(0x05); type.text(it) }
            e.block(type)
            p.contentId?.let { e.short(0x40); e.quoted("<$it>") }
            p.contentLocation?.let { e.short(0x0E); e.text(it) }
            w.uintvar(e.size.toLong())
            w.uintvar(p.data.size.toLong())
            w.bytes(e.out.toByteArray())
            w.bytes(p.data)
        }
        return w.out.toByteArray()
    }

    /** Accusé m-notifyresp-ind : le serveur cesse de renvoyer l'avis. */
    fun notifyResponse(transactionId: String, status: Int): ByteArray {
        val w = Writer()
        w.short(0x0C); w.short(MmsType.NOTIFYRESP_IND and 0x7F)
        w.short(0x18); w.text(transactionId)
        w.short(0x0D); w.short(0x12)
        w.short(0x15); w.short(status and 0x7F)
        return w.out.toByteArray()
    }

    /**
     * Présentation SMIL pour des médias de types variés : chaque paire est
     * (balise SMIL « img », « video » ou « audio », nom de la pièce). Les
     * fichiers et contacts n'y figurent pas : ils restent des pièces jointes.
     */
    fun smilMedia(media: List<Pair<String, String>>, textLocation: String?): String = buildString {
        append("<smil><head><layout><root-layout/>")
        append("<region id=\"Image\" fit=\"meet\" top=\"0\" left=\"0\" height=\"80%\" width=\"100%\"/>")
        append("<region id=\"Text\" top=\"80%\" left=\"0\" height=\"20%\" width=\"100%\"/>")
        append("</layout></head><body>")
        if (media.isEmpty() && textLocation != null) {
            append("<par dur=\"5000ms\"><text src=\"$textLocation\" region=\"Text\"/></par>")
        }
        media.forEachIndexed { i, (balise, nom) ->
            append("<par dur=\"5000ms\"><$balise src=\"$nom\" region=\"Image\"/>")
            if (i == 0 && textLocation != null) append("<text src=\"$textLocation\" region=\"Text\"/>")
            append("</par>")
        }
        append("</body></smil>")
    }

    /** Présentation SMIL minimale : une image et/ou un texte par diapositive. */
    fun smil(imageLocations: List<String>, textLocation: String?): String = buildString {
        append("<smil><head><layout><root-layout/>")
        append("<region id=\"Image\" fit=\"meet\" top=\"0\" left=\"0\" height=\"80%\" width=\"100%\"/>")
        append("<region id=\"Text\" top=\"80%\" left=\"0\" height=\"20%\" width=\"100%\"/>")
        append("</layout></head><body>")
        if (imageLocations.isEmpty() && textLocation != null) {
            append("<par dur=\"5000ms\"><text src=\"$textLocation\" region=\"Text\"/></par>")
        }
        imageLocations.forEachIndexed { i, img ->
            append("<par dur=\"5000ms\"><img src=\"$img\" region=\"Image\"/>")
            if (i == 0 && textLocation != null) append("<text src=\"$textLocation\" region=\"Text\"/>")
            append("</par>")
        }
        append("</body></smil>")
    }
}
