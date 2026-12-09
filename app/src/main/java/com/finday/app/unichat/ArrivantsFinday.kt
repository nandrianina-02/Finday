package com.finday.app.unichat

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.finday.app.MainActivity
import com.finday.app.R
import com.finday.app.core.log.Journal
import com.finday.app.data.contacts.ContactIndex

/**
 * Réglages et mémoire des contacts joignables : annonce facultative « <Nom> est
 * maintenant sur Finday » et invitation refermable de la liste des conversations.
 *
 * Seuls des identifiants de compte sont gardés (jamais un numéro) et rien de
 * personnel n'est journalisé (CDC 17). Le réglage est désactivé par défaut :
 * prévenir d'une inscription est une attention, pas une obligation.
 */
class ArrivantsFinday(context: Context) {
    private val contexte = context.applicationContext
    private val prefs by lazy { contexte.getSharedPreferences("joignables", Context.MODE_PRIVATE) }

    /** Annonce des nouveaux arrivants (désactivée par défaut). */
    fun annonceActivee(): Boolean = prefs.getBoolean(CLE_ANNONCE, false)

    fun activerAnnonce(active: Boolean) {
        prefs.edit().putBoolean(CLE_ANNONCE, active).apply()
    }

    /** L'invitation en tête des conversations a été refermée : elle ne revient plus. */
    fun invitationFermee(): Boolean = prefs.getBoolean(CLE_INVITATION_FERMEE, false)

    fun fermerInvitation() {
        prefs.edit().putBoolean(CLE_INVITATION_FERMEE, true).apply()
    }

    /**
     * Compare le résultat d'une découverte à ce que l'on connaissait, retient le
     * nouvel ensemble puis annonce les nouveaux arrivants si le réglage est actif.
     * Le point de départ est enregistré même réglage coupé : activer l'annonce plus
     * tard ne déclenche pas une rafale pour des contacts déjà là.
     */
    fun traiter(trouves: Collection<ContactInternet>, repertoire: ContactIndex?) {
        val connus = prefs.getStringSet(CLE_CONNUS, null)?.toSet()
        val r = nouveauxArrivants(connus, trouves)
        if (connus == null || r.connusApres != connus) {
            prefs.edit().putStringSet(CLE_CONNUS, r.connusApres).apply()
        }
        if (r.aAnnoncer.isEmpty() || !annonceActivee()) return
        // Seulement les contacts du répertoire : « un contact est sur Finday » n'a pas de sens pour un inconnu.
        val annonces = r.aAnnoncer.filter { repertoire?.find(it.numero) != null }
        annonces.forEach { notifier(it, repertoire) }
        if (annonces.isNotEmpty()) Journal.event("internet_arrivants", annonces.size.toString())
    }

    private fun notifier(c: ContactInternet, repertoire: ContactIndex?) {
        if (Build.VERSION.SDK_INT >= 33 &&
            contexte.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        if (!NotificationManagerCompat.from(contexte).areNotificationsEnabled()) return
        val nm = contexte.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CANAL, contexte.getString(R.string.joignables_channel), NotificationManager.IMPORTANCE_LOW),
        )
        // Le nom du répertoire prime : c'est celui que l'utilisateur connaît.
        val nom = repertoire?.find(c.numero)?.name?.takeIf { it.isNotBlank() }
            ?: c.nom.takeIf { it.isNotBlank() }
            ?: contexte.getString(R.string.internet_compte_sans_nom)
        val id = NOTIF_BASE + (c.utilisateurId.hashCode() and 0xFFFF)
        // Ouvre la discussion avec ce numéro (même chemin que la notification d'un groupe).
        val ouvrir = PendingIntent.getActivity(
            contexte,
            id,
            Intent(contexte, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_GROUP)
                .putExtra(MainActivity.EXTRA_ADDRESS, c.numero)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(contexte, CANAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(contexte.getString(R.string.joignables_notif_titre, nom))
            .setContentText(contexte.getString(R.string.joignables_notif_texte))
            .setContentIntent(ouvrir)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .build()
        runCatching { NotificationManagerCompat.from(contexte).notify(id, n) }
    }

    private companion object {
        const val CLE_ANNONCE = "annonce"
        const val CLE_CONNUS = "connus"
        const val CLE_INVITATION_FERMEE = "invitation_fermee"
        const val CANAL = "nouveaux_sur_finday"

        // Au-dessus des identifiants réservés et des notifications par conversation.
        const val NOTIF_BASE = 2_000_000
    }
}
