package com.finday.app.core.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.UserManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Premier déverrouillage après un redémarrage (CDC 19). Avant lui, le stockage
 * chiffré de l'application (base Room, préférences, fichiers) est illisible : un
 * processus lancé tôt, par un SMS reçu par exemple, doit attendre ce moment pour
 * relire ses données plutôt que de garder pour toute sa vie un état vide.
 */
object Deverrouillage {

    fun estDeverrouille(context: Context): Boolean =
        context.getSystemService(UserManager::class.java)?.isUserUnlocked != false

    /** Rend la main dès que l'utilisateur a déverrouillé le téléphone (tout de suite s'il l'a déjà fait). */
    suspend fun attendre(context: Context) {
        val app = context.applicationContext
        if (estDeverrouille(app)) return
        suspendCancellableCoroutine { suite ->
            // La diffusion et la vérification ci-dessous peuvent conclure en même temps : une seule reprise.
            val fini = AtomicBoolean(false)
            lateinit var recepteur: BroadcastReceiver
            fun terminer() {
                if (!fini.compareAndSet(false, true)) return
                runCatching { app.unregisterReceiver(recepteur) }
                if (suite.isActive) suite.resume(Unit)
            }
            recepteur = object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) = terminer()
            }
            ContextCompat.registerReceiver(
                app, recepteur, IntentFilter(Intent.ACTION_USER_UNLOCKED), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            suite.invokeOnCancellation {
                if (fini.compareAndSet(false, true)) runCatching { app.unregisterReceiver(recepteur) }
            }
            // Déverrouillé entre la première vérification et l'inscription : la diffusion est déjà passée.
            if (estDeverrouille(app)) terminer()
        }
    }
}
