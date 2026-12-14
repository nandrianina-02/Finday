package com.finday.app.sms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.finday.app.app
import com.finday.app.core.log.Journal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/** Résultats du transport MMS rendus par Android : téléchargement, envoi, accusé (CDC 8). */
class MmsResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val c = context.app
        val ok = resultCode == Activity.RESULT_OK
        val id = intent.getLongExtra(EXTRA_ID, 0L)
        val chemin = intent.getStringExtra(EXTRA_FILE)
        val enCours = goAsync()
        c.scope.launch(Dispatchers.IO) {
            try {
                when (intent.action) {
                    ACTION_DOWNLOADED -> {
                        if (chemin == null) return@launch
                        val res = c.mms.onDownloaded(id, chemin, ok)
                        if (res != null) {
                            c.messageNotifier.notifyIncoming(res.first, res.second)
                        } else {
                            c.messageNotifier.notifyMmsFailed(id)
                        }
                    }
                    ACTION_SENT -> {
                        c.mms.onSent(id, chemin, ok)
                        if (!ok) c.messageNotifier.notifySendFailed(android.net.Uri.parse("content://mms/$id"))
                    }
                    ACTION_ACK -> chemin?.let { File(it).delete() }
                }
            } catch (e: Exception) {
                // SQLiteException, ou SecurityException si le rôle SMS a été retiré entre-temps.
                Journal.error("mms-resultat", e)
            } finally {
                enCours.finish()
            }
        }
    }

    companion object {
        const val ACTION_DOWNLOADED = "com.finday.app.MMS_DOWNLOADED"
        const val ACTION_SENT = "com.finday.app.MMS_SENT"
        const val ACTION_ACK = "com.finday.app.MMS_ACK"
        const val EXTRA_ID = "id"
        const val EXTRA_FILE = "file"
    }
}
