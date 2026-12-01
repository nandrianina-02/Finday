package com.finday.app.core.util

/** Type d'élément cliquable dans un message (CDC 7). */
enum class LinkType { URL, EMAIL, PHONE, USSD }

data class LinkSpan(val start: Int, val end: Int, val type: LinkType, val value: String)

/**
 * Repère liens, adresses e-mail, numéros et codes USSD dans un texte. Écrit
 * sans android.text.util.Linkify, qui ne connaît pas les codes USSD et n'est
 * pas testable hors appareil.
 */
object Links {

    private val ussd = Regex("""(?<![\w*#])[*#][\d*#]{1,30}#""")
    private val email = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val url = Regex(
        """(?i)\b((?:https?://|www\.)[^\s<>"]+|[a-z0-9][a-z0-9-]*(?:\.[a-z0-9-]+)*\.(?:com|net|org|mg|fr|io|app|info|biz|co|me|gov|edu)(?:/[^\s<>"]*)?)""",
    )
    private val phone = Regex("""(?<![\w/@.])\+?\d[\d \-.]{5,16}\d(?![\w@])""")

    fun find(text: String): List<LinkSpan> {
        val spans = mutableListOf<LinkSpan>()
        fun libre(s: Int, e: Int) = spans.none { s < it.end && e > it.start }

        ussd.findAll(text).forEach { spans += LinkSpan(it.range.first, it.range.last + 1, LinkType.USSD, it.value) }
        email.findAll(text).forEach {
            if (libre(it.range.first, it.range.last + 1)) {
                spans += LinkSpan(it.range.first, it.range.last + 1, LinkType.EMAIL, it.value)
            }
        }
        url.findAll(text).forEach {
            var v = it.value.trimEnd('.', ',', ';', ':', ')', '!', '?')
            val e = it.range.first + v.length
            if (v.isNotEmpty() && libre(it.range.first, e)) {
                if (!v.startsWith("http", ignoreCase = true)) v = "https://$v"
                spans += LinkSpan(it.range.first, e, LinkType.URL, v)
            }
        }
        phone.findAll(text).forEach {
            val digits = it.value.count(Char::isDigit)
            if (digits in 7..15 && libre(it.range.first, it.range.last + 1)) {
                spans += LinkSpan(it.range.first, it.range.last + 1, LinkType.PHONE, it.value.filter { c -> c.isDigit() || c == '+' })
            }
        }
        return spans.sortedBy { it.start }
    }
}
