package com.finday.app.core.prefs

import android.content.Context
import com.finday.app.app
import com.finday.app.core.update.Updates
import com.finday.app.data.backup.AutoBackupWorker
import com.finday.app.data.backup.BackupReminderWorker
import com.finday.app.data.cleanup.MessageCleanup

/**
 * Tâches de fond qui dépendent des réglages. Les écrans les planifient au moment où l'on
 * change un réglage ; mais une remise à zéro ou une restauration réécrit tous les réglages
 * d'un coup, sans passer par ces écrans : sans ce rattrapage, la vérification des mises à
 * jour ou le nettoyage automatique restaient planifiés selon les anciennes valeurs jusqu'au
 * prochain lancement.
 */
object TravauxReglages {

    /** Replanifie ou annule chaque tâche d'après les réglages enregistrés. */
    suspend fun replanifier(context: Context) {
        val ctx = context.applicationContext
        val s = ctx.app.prefs.current()
        runCatching { Updates.schedule(ctx, s.updateCheck) }
        runCatching { MessageCleanup.reschedule(ctx) }
        runCatching { AutoBackupWorker.schedule(ctx, s.autoBackupDays, s.autoBackupFolder) }
        runCatching { BackupReminderWorker.schedule(ctx, s.backupReminderDays) }
    }
}
