package com.finday.app.widget

import android.Manifest
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.CallLog
import android.provider.Telephony
import android.view.View
import android.widget.RemoteViews
import com.finday.app.MainActivity
import com.finday.app.R
import com.finday.app.core.system.Perms
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Widget d'écran d'accueil (CDC 19) : messages non lus, appels manqués et
 * trois raccourcis. Écrit en RemoteViews plutôt qu'avec Glance pour ne pas
 * alourdir l'APK. Pas de réveil périodique (updatePeriodMillis = 0) : les
 * compteurs sont recalculés aux événements qui les changent (SMS reçu, fin
 * d'appel, conversation ou journal consulté), sans coût de batterie.
 */
class FindayWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val enCours = goAsync()
        scope.launch {
            try {
                refreshNow(context)
            } finally {
                enCours.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        refresh(context)
    }

    companion object {

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /**
         * Met à jour toutes les instances, hors du thread principal. [delayMs]
         * laisse à une écriture en cours (message marqué lu) le temps d'aboutir.
         */
        fun refresh(context: Context, delayMs: Long = 0L) {
            val app = context.applicationContext
            scope.launch {
                if (delayMs > 0) delay(delayMs)
                runCatching { refreshNow(app) }
            }
        }

        /** Variante à appeler depuis une coroutine déjà hors du thread principal. */
        suspend fun refreshNow(context: Context): Unit = withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return@withContext
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(app, FindayWidget::class.java)) }.getOrNull()
            if (ids == null || ids.isEmpty()) return@withContext
            val vues = views(app, unreadMessages(app), newMissedCalls(app))
            runCatching { manager.updateAppWidget(ids, vues) }
        }

        /**
         * SMS et MMS reçus non lus ; null sans l'autorisation de lire les SMS : le widget le dit
         * plutôt que d'afficher « Aucun message non lu », qui serait faux (CDC 22).
         */
        private fun unreadMessages(context: Context): Int? {
            if (!Perms.granted(context, Manifest.permission.READ_SMS)) return null
            val r = context.contentResolver
            val sms = runCatching {
                r.query(
                    Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID),
                    "${Telephony.Sms.READ} = 0 AND ${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_INBOX}", null, null,
                )?.use { it.count }
            }.getOrNull() ?: 0
            val mms = runCatching {
                r.query(
                    Telephony.Mms.CONTENT_URI, arrayOf(Telephony.Mms._ID),
                    "${Telephony.Mms.READ} = 0 AND ${Telephony.Mms.MESSAGE_BOX} = ${Telephony.Mms.MESSAGE_BOX_INBOX}", null, null,
                )?.use { it.count }
            }.getOrNull() ?: 0
            return sms + mms
        }

        /** Appels manqués pas encore consultés ; null sans l'accès au journal d'appels. */
        private fun newMissedCalls(context: Context): Int? {
            if (!Perms.granted(context, Manifest.permission.READ_CALL_LOG)) return null
            return runCatching {
                context.contentResolver.query(
                    CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls._ID),
                    "${CallLog.Calls.TYPE} = ${CallLog.Calls.MISSED_TYPE} AND ${CallLog.Calls.NEW} = 1", null, null,
                )?.use { it.count }
            }.getOrNull() ?: 0
        }

        private fun activite(context: Context, code: Int, intent: Intent): PendingIntent =
            PendingIntent.getActivity(
                context, code,
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        private fun ouvrir(context: Context, action: String? = null): Intent =
            Intent(context, MainActivity::class.java).apply { if (action != null) this.action = action }

        private fun views(context: Context, unread: Int?, missed: Int?): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_finday)
            val res = context.resources
            v.setTextViewText(
                R.id.widget_messages,
                when {
                    unread == null -> context.getString(R.string.widget_sms_permission)
                    unread > 0 -> res.getQuantityString(R.plurals.widget_unread, unread, unread)
                    else -> context.getString(R.string.widget_no_unread)
                },
            )
            // Sans accès au journal, la ligne des appels le signale au lieu de disparaître comme s'il n'y avait aucun appel manqué.
            val texteAppels = when {
                missed == null -> context.getString(R.string.widget_calls_permission)
                missed > 0 -> res.getQuantityString(R.plurals.widget_missed, missed, missed)
                else -> null
            }
            if (texteAppels != null) {
                v.setTextViewText(R.id.widget_appels, texteAppels)
                v.setViewVisibility(R.id.widget_appels, View.VISIBLE)
                v.setViewVisibility(R.id.widget_separateur, View.VISIBLE)
            } else {
                v.setViewVisibility(R.id.widget_appels, View.GONE)
                v.setViewVisibility(R.id.widget_separateur, View.GONE)
            }
            // Ouvrir Finday tel quel : il reprend sur l'onglet Messages ou le dernier consulté.
            v.setOnClickPendingIntent(R.id.widget_entete, activite(context, 9100, ouvrir(context)))
            v.setOnClickPendingIntent(R.id.widget_messages, activite(context, 9101, ouvrir(context, MainActivity.ACTION_OPEN_MESSAGES)))
            v.setOnClickPendingIntent(R.id.widget_appels, activite(context, 9102, MainActivity.callsIntent(context)))
            v.setOnClickPendingIntent(R.id.widget_ecrire, activite(context, 9103, ouvrir(context, MainActivity.ACTION_COMPOSE)))
            v.setOnClickPendingIntent(R.id.widget_clavier, activite(context, 9104, ouvrir(context, MainActivity.ACTION_DIALPAD)))
            v.setOnClickPendingIntent(R.id.widget_contacts, activite(context, 9105, ouvrir(context, MainActivity.ACTION_OPEN_CONTACTS)))
            return v
        }
    }
}
