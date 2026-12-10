package com.finday.app

import com.finday.app.core.db.MIGRATION_5_6
import com.finday.app.core.db.RechargeJournal
import com.finday.app.core.db.SQL_CREER_RECHARGE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * Le schéma n'est pas exporté (exportSchema = false) : la migration 5 vers 6 est
 * vérifiée contre l'entité elle-même, comme celle des enregistrements. Room
 * contrôle le même accord à l'ouverture de la base ; ce test le fait échouer
 * plus tôt, sans émulateur.
 */
class MigrationRechargeTest {

    /** Colonnes nullables en Kotlin : la réflexion Java ne voit pas `String?`. */
    private val nullables = setOf("reponse")

    @Test
    fun versionsDeLaMigration() {
        assertEquals(5, MIGRATION_5_6.startVersion)
        assertEquals(6, MIGRATION_5_6.endVersion)
    }

    @Test
    fun tableEtColonnesAccordeesALEntite() {
        assertTrue(SQL_CREER_RECHARGE.contains("`recharge`"))
        val champs = RechargeJournal::class.java.declaredFields.filter { !it.isSynthetic && !Modifier.isStatic(it.modifiers) }
        assertEquals(6, champs.size)
        for (champ in champs) {
            val colonne = "`${champ.name}`"
            val debut = SQL_CREER_RECHARGE.indexOf(colonne)
            assertTrue("colonne absente : ${champ.name}", debut >= 0)
            val definition = SQL_CREER_RECHARGE.substring(debut).substringBefore(",").substringBefore(")")
            val affinite = when (champ.type) {
                Long::class.javaPrimitiveType, Long::class.javaObjectType -> "INTEGER"
                String::class.java -> "TEXT"
                else -> error("type inattendu : ${champ.type}")
            }
            assertTrue("${champ.name} : $definition", definition.contains(affinite))
            val nonNul = champ.name !in nullables
            assertEquals("${champ.name} : $definition", nonNul, definition.contains("NOT NULL"))
        }
    }

    @Test
    fun cleAutoIncrementee() {
        assertTrue(SQL_CREER_RECHARGE.contains("`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL"))
        assertFalse(SQL_CREER_RECHARGE.contains("DEFAULT"))
    }
}
