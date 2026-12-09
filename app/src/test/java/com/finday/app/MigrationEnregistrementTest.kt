package com.finday.app

import com.finday.app.core.db.Enregistrement
import com.finday.app.core.db.MIGRATION_4_5
import com.finday.app.core.db.SQL_CREER_ENREGISTREMENT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * Le schéma n'est pas exporté (exportSchema = false) : la migration 4 vers 5 est
 * vérifiée contre l'entité elle-même. Room contrôle le même accord à
 * l'ouverture de la base ; ce test le fait échouer plus tôt, sans émulateur.
 */
class MigrationEnregistrementTest {

    @Test
    fun versionsDeLaMigration() {
        assertEquals(4, MIGRATION_4_5.startVersion)
        assertEquals(5, MIGRATION_4_5.endVersion)
    }

    @Test
    fun tableEtColonnesAccordeesALEntite() {
        assertTrue(SQL_CREER_ENREGISTREMENT.contains("`enregistrement`"))
        val champs = Enregistrement::class.java.declaredFields.filter { !it.isSynthetic && !Modifier.isStatic(it.modifiers) }
        assertEquals(10, champs.size)
        for (champ in champs) {
            val colonne = "`${champ.name}`"
            val debut = SQL_CREER_ENREGISTREMENT.indexOf(colonne)
            assertTrue("colonne absente : ${champ.name}", debut >= 0)
            // Définition de la colonne : jusqu'à la virgule ou la parenthèse suivante.
            val definition = SQL_CREER_ENREGISTREMENT.substring(debut).substringBefore(",").substringBefore(")")
            val affinite = when (champ.type) {
                Long::class.javaPrimitiveType, Long::class.javaObjectType, Boolean::class.javaPrimitiveType -> "INTEGER"
                String::class.java -> "TEXT"
                else -> error("type inattendu : ${champ.type}")
            }
            assertTrue("${champ.name} : $definition", definition.contains(affinite))
            // Un type primitif ou String (non nul en Kotlin) exige NOT NULL ; un type encadré (Long?) l'interdit.
            val nonNul = champ.type.isPrimitive || champ.type == String::class.java
            assertEquals("${champ.name} : $definition", nonNul, definition.contains("NOT NULL"))
        }
    }

    @Test
    fun cleAutoIncrementee() {
        assertTrue(SQL_CREER_ENREGISTREMENT.contains("`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL"))
        assertFalse(SQL_CREER_ENREGISTREMENT.contains("DEFAULT"))
    }
}
