package com.finday.app.core.util

import com.finday.app.data.birthdays.BirthDate

/** Contact lu dans un fichier VCF (CDC 10 : import). */
data class VCardEntry(
    val name: String,
    val givenName: String = "",
    val familyName: String = "",
    val phones: List<Pair<String, String?>> = emptyList(),
    val emails: List<String> = emptyList(),
    val organization: String? = null,
    val jobTitle: String? = null,
    val address: String? = null,
    val note: String? = null,
    /** Date d'anniversaire au format du fournisseur de contacts (« AAAA-MM-JJ » ou « --MM-JJ »). */
    val birthday: String? = null,
) {
    /** Texte lisible pour envoyer un contact par SMS. */
    fun toShareText(): String = buildString {
        append(name)
        phones.forEach { append('\n').append(it.first) }
        emails.forEach { append('\n').append(it) }
    }
}

/**
 * Lecture des fichiers vCard 2.1, 3.0 et 4.0 courants : lignes repliées,
 * quoted-printable des exports de vieux téléphones, paramètres TYPE.
 * Volontairement limité aux champs que Finday sait enregistrer.
 */
object VCard {

    fun parse(text: String): List<VCardEntry> {
        val lignes = unfold(text)
        val out = mutableListOf<VCardEntry>()
        var courant: MutableMap<String, MutableList<Pair<Map<String, String>, String>>>? = null
        for (ligne in lignes) {
            val upper = ligne.uppercase()
            when {
                upper.startsWith("BEGIN:VCARD") -> courant = linkedMapOf()
                upper.startsWith("END:VCARD") -> {
                    courant?.let { entry(it)?.let(out::add) }
                    courant = null
                }
                courant != null -> {
                    val i = ligne.indexOf(':')
                    if (i <= 0) continue
                    val tete = ligne.substring(0, i).split(';')
                    val nom = tete.first().substringAfter('.').uppercase()
                    val params = tete.drop(1).associate { p ->
                        val k = p.substringBefore('=', "TYPE").uppercase()
                        k to p.substringAfter('=', p).uppercase()
                    }
                    var valeur = ligne.substring(i + 1)
                    if (params["ENCODING"] == "QUOTED-PRINTABLE") valeur = quotedPrintable(valeur, params["CHARSET"])
                    courant.getOrPut(nom) { mutableListOf() } += params to valeur
                }
            }
        }
        return out
    }

    private fun entry(m: Map<String, List<Pair<Map<String, String>, String>>>): VCardEntry? {
        fun first(k: String) = m[k]?.firstOrNull()?.second?.let(::unescape)?.trim()?.takeIf { it.isNotEmpty() }
        val n = m["N"]?.firstOrNull()?.second?.split(';').orEmpty().map { unescape(it).trim() }
        val family = n.getOrNull(0).orEmpty()
        val given = n.getOrNull(1).orEmpty()
        val phones = m["TEL"].orEmpty().map { (p, v) ->
            v.trim() to (p["TYPE"] ?: p.values.firstOrNull())?.lowercase()
        }.filter { it.first.isNotBlank() }
        val name = first("FN") ?: listOf(given, family).filter { it.isNotBlank() }.joinToString(" ").ifBlank { null }
            ?: phones.firstOrNull()?.first ?: return null
        val adr = m["ADR"]?.firstOrNull()?.second?.split(';')?.map { unescape(it).trim() }?.filter { it.isNotEmpty() }?.joinToString(", ")
        return VCardEntry(
            name = name,
            givenName = given.ifBlank { if (family.isBlank()) name else "" },
            familyName = family,
            phones = phones,
            emails = m["EMAIL"].orEmpty().map { it.second.trim() }.filter { it.isNotEmpty() },
            organization = first("ORG")?.split(';')?.firstOrNull()?.trim(),
            jobTitle = first("TITLE"),
            address = adr?.takeIf { it.isNotEmpty() },
            note = first("NOTE"),
            // BDAY : « AAAA-MM-JJ » (3.0), « AAAAMMJJ » ou « --MMJJ » (4.0), « --MM-JJ » sans année ;
            // réécrite au format qu'attend Android, ignorée si elle n'est pas une date valide.
            birthday = first("BDAY")?.let { BirthDate.parse(it)?.encode() },
        )
    }

    /** Lignes repliées : une ligne qui commence par un espace prolonge la précédente. */
    private fun unfold(text: String): List<String> {
        val out = mutableListOf<String>()
        text.replace("\r\n", "\n").replace('\r', '\n').split('\n').forEach { l ->
            if ((l.startsWith(" ") || l.startsWith("\t")) && out.isNotEmpty()) {
                out[out.size - 1] = out.last() + l.substring(1)
            } else if (out.isNotEmpty() && out.last().endsWith("=") && out.last().uppercase().contains("QUOTED-PRINTABLE")) {
                out[out.size - 1] = out.last().dropLast(1) + l
            } else {
                out += l
            }
        }
        return out.filter { it.isNotBlank() }
    }

    private fun unescape(s: String) = s.replace("\\n", "\n").replace("\\N", "\n").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\")

    private fun quotedPrintable(s: String, charset: String?): String {
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '=' && i + 2 < s.length + 0 && i + 2 <= s.length - 1) {
                val hex = s.substring(i + 1, i + 3)
                val v = hex.toIntOrNull(16)
                if (v != null) {
                    bytes.write(v); i += 3; continue
                }
            }
            bytes.write(c.code and 0xFF)
            i++
        }
        val cs = runCatching { charset(charset ?: "UTF-8") }.getOrDefault(Charsets.UTF_8)
        return String(bytes.toByteArray(), cs)
    }
}
