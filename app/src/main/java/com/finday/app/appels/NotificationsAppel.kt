package com.finday.app.appels

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.finday.app.Channels
import com.finday.app.MainActivity
import com.finday.app.R
import com.finday.app.app
import com.finday.app.unichat.NotificationsInternet

/**
 * Notifications des appels Internet : appel entrant plein écran, appel manqué.
 * La notification de l'appel entrant est celle du service de premier plan
 * ([ServiceAppel]) ; celle de l'appel manqué reste après la fin du service.
 */
object NotificationsAppel {

    /** Extra de [AppelActivity] : la personne a touché « Répondre » dans la notification. */
    const val EXTRA_REPONDRE = "appel_repondre"

    private const val CODE_OUVRIR = 0
    private const val CODE_REPONDRE = 2
    private const val CODE_REFUSER = 3
    private const val CODE_PLEIN_ECRAN = 4

    /**
     * Android 14 permet de retirer l'autorisation de plein écran : sans elle,
     * l'appel entrant s'affiche en bandeau prioritaire, au lieu de s'ouvrir.
     */
    fun peutPleinEcran(contexte: Context): Boolean =
        Build.VERSION.SDK_INT < 34 ||
            contexte.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() != false

    /**
     * Réglage Android 14 « notifications en plein écran » de Finday. Ailleurs, la fiche
     * de l'application, où certains constructeurs rangent « Afficher sur l'écran verrouillé ».
     */
    fun intentionPleinEcran(contexte: Context): Intent {
        val paquet = Uri.parse("package:" + contexte.packageName)
        return if (Build.VERSION.SDK_INT >= 34) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, paquet)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, paquet)
        }
    }

    private fun ouvrirEcran(contexte: Context, code: Int, repondre: Boolean): PendingIntent {
        val intent = Intent(contexte, AppelActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_REPONDRE, repondre)
        return PendingIntent.getActivity(contexte, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Appel entrant : catégorie CALL, plein écran si l'autorisation est accordée, Répondre et Refuser. */
    fun entrant(contexte: Context, a: AppelInternet): Notification {
        val numero = runCatching {
            contexte.app.internet.contactsInternet.value.values.firstOrNull { it.utilisateurId == a.utilisateurId }?.numero
        }.getOrNull()?.takeIf { !it.startsWith("unichat:") }
        val photo = com.finday.app.core.appel.IconeAppel.pour(
            contexte,
            listOf(com.finday.app.core.appel.PhotosAppel.cleInternet(a.utilisateurId), com.finday.app.core.appel.PhotosAppel.cleTelephone(numero)),
            numero,
        )
        val personne = com.finday.app.core.appel.IconeAppel.personne(a.nom, photo)
        val refuser = PendingIntent.getBroadcast(
            contexte,
            CODE_REFUSER,
            Intent(contexte, ActionAppelReceiver::class.java).setAction(ActionAppelReceiver.ACTION_REFUSER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(contexte, Channels.INCOMING_CALLS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(a.nom)
            .setLargeIcon(photo)
            .setContentText(contexte.getString(R.string.appel_entrant))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(ouvrirEcran(contexte, CODE_OUVRIR, repondre = false))
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(personne, refuser, ouvrirEcran(contexte, CODE_REPONDRE, repondre = true)))
            // La notification disparaît d'elle-même au bout du délai d'absence, même si le service est tué.
            .setTimeoutAfter(DELAI_ABSENCE_MS)
        if (peutPleinEcran(contexte)) {
            b.setFullScreenIntent(ouvrirEcran(contexte, CODE_PLEIN_ECRAN, repondre = false), true)
        }
        return b.build()
    }

    /**
     * « Appel Internet manqué » : reste dans le panneau et ouvre la conversation.
     * Le nom n'y figure que si les réglages de Finday l'autorisent (CDC 17).
     */
    @SuppressLint("MissingPermission")
    fun manque(contexte: Context, utilisateurId: String, nom: String, avecNom: Boolean) {
        val permis = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(contexte, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!permis) return
        val ouvrir = PendingIntent.getActivity(
            contexte,
            NotificationsInternet.codeRequete("appel:$utilisateurId", 1),
            MainActivity.groupIntent(contexte, adresseConversation(contexte, utilisateurId)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(contexte, Channels.MISSED_CALLS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(contexte.getString(R.string.appel_manque))
            .setContentText(if (avecNom) nom else contexte.getString(R.string.appel_correspondant))
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setAutoCancel(true)
            .setContentIntent(ouvrir)
            .build()
        NotificationManagerCompat.from(contexte).notify(NotificationsInternet.identifiant("appel:$utilisateurId"), n)
    }

    /** Numéro qui porte la conversation du correspondant, sinon son adresse interne : même règle que les messages. */
    fun adresseConversation(contexte: Context, utilisateurId: String): String {
        val c = contexte.app
        val dates = c.sms.conversations.value.orEmpty().filter { !it.isGroup }
            .groupBy { NotificationsInternet.cleNumero(it.address) }.mapValues { (_, l) -> l.maxOf { it.date } }
        return NotificationsInternet.adresseOuverture(utilisateurId, c.internet.numerosDe(utilisateurId), dates)
    }
}

/** Boutons de la notification d'appel qui n'ouvrent pas d'écran : Refuser. */
class ActionAppelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFUSER -> context.app.appels.refuser()
        }
    }

    companion object {
        const val ACTION_REFUSER = "com.finday.app.appels.REFUSER"
    }
}
