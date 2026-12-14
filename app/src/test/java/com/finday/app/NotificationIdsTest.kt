package com.finday.app

import com.finday.app.unichat.NotificationsInternet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Identifiants de notification : deux fonctions ne doivent jamais partager un identifiant,
 * sinon l'une efface l'autre (une mise à jour remplaçait l'avis d'un appel Internet).
 */
class NotificationIdsTest {

    private val extremes = listOf(0L, 1L, -1L, 9_999L, 99_999L, 999_999L, 1_000_000L, Long.MAX_VALUE, Long.MIN_VALUE, 123_456_789L)
    private val textes = listOf("", "a", "d:compte", "g:groupe", "appel:x", "Aa", "BB", "polygenelubricants", "\u0000")

    @Test
    fun lesPlagesNeSeChevauchentPas() {
        val plages = NotificationIds.RANGES
        for (i in plages.indices) {
            for (j in i + 1 until plages.size) {
                val a = plages[i]
                val b = plages[j]
                assertFalse("$a et $b se chevauchent", a.first <= b.last && b.first <= a.last)
            }
        }
    }

    @Test
    fun lesIdentifiantsFixesSontDistinctsEtDansLeurPlage() {
        val fixes = NotificationIds.FIXED
        assertEquals(fixes.size, fixes.toSet().size)
        fixes.forEach { assertTrue("$it hors plage", it in NotificationIds.FIXED_RANGE) }
    }

    @Test
    fun chaqueFormuleResteDansSaPlage() {
        for (v in extremes) {
            assertTrue(NotificationIds.conversation(v) in NotificationIds.CONVERSATIONS)
            assertTrue(NotificationIds.webCommand(v) in NotificationIds.WEB_COMMANDS)
            assertTrue(NotificationIds.birthday(v) in NotificationIds.BIRTHDAYS)
            assertTrue(NotificationIds.callReminder(v) in NotificationIds.CALL_REMINDERS)
        }
        // String.hashCode atteint Int.MIN_VALUE pour « polygenelubricants » : le cas qui casse un abs() naïf.
        for (t in textes) {
            assertTrue(NotificationIds.internetDiscussion(t) in NotificationIds.INTERNET_DISCUSSIONS)
            assertTrue(NotificationIds.newOnFinday(t) in NotificationIds.NEW_ON_FINDAY)
            assertEquals(NotificationIds.internetDiscussion(t), NotificationsInternet.identifiant(t))
        }
    }

    @Test
    fun lesFormulesDesConversationsEtDesDiscussionsNOntPasChange() {
        // Une notification affichée avant la mise à jour doit encore s'effacer à la lecture.
        assertEquals(10_000 + 4242, NotificationIds.conversation(4242L))
        assertEquals(10_000 + 42, NotificationIds.conversation(1_000_042L))
        val cle = "d:compte"
        assertEquals(2_000_000 + kotlin.math.abs(cle.hashCode() % 1_000_000), NotificationIds.internetDiscussion(cle))
    }

    @Test
    fun lesCodesDeRequeteDesDiscussionsTiennentDansUnEntier() {
        // codeRequete multiplie l'identifiant par 4 : il ne doit pas déborder.
        assertTrue(NotificationIds.INTERNET_DISCUSSIONS.last.toLong() * 4 + 3 < Int.MAX_VALUE)
    }
}
