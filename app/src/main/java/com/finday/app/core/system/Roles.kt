package com.finday.app.core.system

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat

/** Groupes d'autorisations demandés ensemble, au moment où ils servent (CDC 2). */
object Perms {
    val CONTACTS = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
    val CONTACTS_READ = arrayOf(Manifest.permission.READ_CONTACTS)
    val CALL_LOG = arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG)
    val CALL_LOG_READ = arrayOf(Manifest.permission.READ_CALL_LOG)
    val SMS = arrayOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS)
    val SMS_READ = arrayOf(Manifest.permission.READ_SMS)
    val PHONE = buildList {
        add(Manifest.permission.CALL_PHONE)
        add(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= 26) add(Manifest.permission.READ_PHONE_NUMBERS)
    }.toTypedArray()
    val PHONE_STATE = arrayOf(Manifest.permission.READ_PHONE_STATE)
    val NOTIFICATIONS: Array<String> =
        if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
    val BLUETOOTH: Array<String> =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_CONNECT) else emptyArray()

    // Nom JVM distinct : un vararg et un tableau ont la même signature compilée.
    @JvmName("grantedAll")
    fun granted(context: Context, vararg perms: String): Boolean =
        perms.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    fun granted(context: Context, perms: Array<String>): Boolean = granted(context, *perms)
}

/**
 * Rôles « application SMS » et « application Téléphone » par défaut. Ils sont
 * indépendants : Finday reste utilisable avec l'un, l'autre ou aucun (CDC 2).
 */
object Roles {

    // Android 10 et plus : le gestionnaire des rôles fait foi. Certains
    // fabricants (Samsung) tardent à mettre à jour l'ancienne réponse après un
    // changement d'application par défaut ; on accepte l'une ou l'autre.
    private fun roleTenu(context: Context, role: String): Boolean =
        Build.VERSION.SDK_INT >= 29 &&
            runCatching { context.getSystemService(RoleManager::class.java)?.isRoleHeld(role) == true }.getOrDefault(false)

    fun isDefaultSms(context: Context): Boolean =
        roleTenu(context, "android.app.role.SMS") ||
            Telephony.Sms.getDefaultSmsPackage(context) == context.packageName

    fun isDefaultDialer(context: Context): Boolean =
        roleTenu(context, "android.app.role.DIALER") ||
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage == context.packageName

    /**
     * Vrai si c'est l'AUTRE Finday installée (version de test ou version
     * légère) qui tient ce rôle : les deux s'appelaient « Finday », on pouvait
     * choisir la mauvaise dans les réglages d'Android.
     */
    fun otherFindayHolds(context: Context, kind: String): Boolean {
        val titulaire = runCatching {
            if (kind == SMS) Telephony.Sms.getDefaultSmsPackage(context)
            else context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        }.getOrNull() ?: return false
        return titulaire != context.packageName && titulaire.startsWith("com.finday.app")
    }

    /** Demande de rôle en cours, pour expliquer un éventuel blocage au retour. */
    val pending = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    const val SMS = "sms"
    const val DIALER = "dialer"

    fun isHeld(context: Context, kind: String): Boolean =
        if (kind == SMS) isDefaultSms(context) else isDefaultDialer(context)

    /** Intention à lancer pour demander le rôle SMS, ou null s'il n'existe pas sur l'appareil. */
    fun requestSmsIntent(context: Context): Intent? {
        return smsIntent(context).also { if (it != null) pending.value = SMS }
    }

    private fun smsIntent(context: Context): Intent? =
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = context.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_SMS)) rm.createRequestRoleIntent(RoleManager.ROLE_SMS) else null
        } else {
            Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
        }

    fun requestDialerIntent(context: Context): Intent? {
        return dialerIntent(context).also { if (it != null) pending.value = DIALER }
    }

    private fun dialerIntent(context: Context): Intent? =
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = context.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER)) rm.createRequestRoleIntent(RoleManager.ROLE_DIALER) else null
        } else {
            Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                .putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, context.packageName)
        }

    /** Page des applications par défaut, pour revenir à l'ancienne application (CDC 16.2). */
    fun defaultAppsSettings(): Intent = Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)

    fun hasTelephony(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
}

/**
 * Signal émis à chaque retour au premier plan : une autorisation ou un rôle
 * a pu être accordé dans Android entre-temps, sans changement des données.
 * Les dépôts le combinent à l'observation des fournisseurs pour se relire.
 */
object Foreground {
    private val _tick = kotlinx.coroutines.flow.MutableStateFlow(0)
    val tick: kotlinx.coroutines.flow.StateFlow<Int> = _tick

    fun resumed() {
        _tick.value = _tick.value + 1
    }
}
