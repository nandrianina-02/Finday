package com.finday.app.ui.calls

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager
import com.finday.app.core.system.Perms
import com.finday.app.core.system.Roles

/**
 * Codes d'appareil du pavé (`*#06#`, `*#*#…#*#*`, codes de fabricant) : leur exécution
 * dépend de ce qu'Android permet à un composeur qui n'est pas celui du fabricant.
 * Aucun code ni identifiant n'est journalisé.
 */
internal object CodesAppareil {

    /**
     * IMEI (ou MEID) de chaque emplacement de SIM, numérotés à partir de 1. Null si Android
     * refuse : depuis Android 10, seul le composeur du fabricant (application système) peut
     * les lire ; une application, même composeur par défaut, reçoit une SecurityException.
     */
    @SuppressLint("MissingPermission", "HardwareIds")
    fun identifiants(context: Context): List<Pair<Int, String>>? {
        if (!Perms.granted(context, Perms.PHONE_STATE)) return null
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return null
        return try {
            val emplacements = if (Build.VERSION.SDK_INT >= 30) tm.activeModemCount else @Suppress("DEPRECATION") tm.phoneCount
            (0 until emplacements).mapNotNull { e ->
                val id = runCatching { tm.getImei(e) }.getOrNull()?.takeIf { it.isNotBlank() }
                    ?: runCatching { tm.getMeid(e) }.getOrNull()?.takeIf { it.isNotBlank() }
                id?.let { e + 1 to it }
            }.takeIf { it.isNotEmpty() }
        } catch (e: SecurityException) {
            null
        }
    }

    /**
     * Code secret `*#*#<code>#*#*`. Android le transmet aux applications qui l'écoutent
     * (menus de test d'Android, du fabricant) seulement à la demande du composeur par défaut.
     * La diffusion SECRET_CODE directe n'est pas un repli : depuis Android 8, une diffusion
     * implicite d'une application n'atteint plus les récepteurs déclarés des autres. Faux si
     * Finday n'a pas ce droit : le composeur du fabricant prend alors le relais.
     */
    @SuppressLint("MissingPermission")
    fun codeSecret(context: Context, code: String): Boolean {
        if (!Roles.isDefaultDialer(context)) return false
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return false
        return runCatching { tm.sendDialerSpecialCode(code) }.isSuccess
    }

    /**
     * Ouvre le composeur préinstallé du fabricant avec [code] déjà saisi : il reconnaît
     * ses propres codes (Samsung, Xiaomi, Huawei…), que rien ne permet à Finday de
     * connaître tous. Faux s'il n'y en a pas (désactivé ou absent).
     */
    fun ouvrirComposeurFabricant(context: Context, code: String): Boolean {
        val pm = context.packageManager
        val cible = Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(code)))
        val candidats = runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.queryIntentActivities(cible, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_SYSTEM_ONLY.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(cible, PackageManager.MATCH_SYSTEM_ONLY)
            }
        }.getOrDefault(emptyList())
            .filter { ri ->
                val a = ri.activityInfo ?: return@filter false
                a.packageName != context.packageName &&
                    !a.packageName.startsWith("com.finday.") &&
                    (a.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            }
        // Les composeurs connus d'abord : certains téléphones exposent aussi ACTION_DIAL dans des applications annexes.
        val prefere = candidats.sortedBy { ri ->
            val i = CONNUS.indexOf(ri.activityInfo.packageName)
            if (i < 0) CONNUS.size else i
        }.firstOrNull() ?: return false
        return runCatching {
            context.startActivity(
                Intent(cible).setClassName(prefere.activityInfo.packageName, prefere.activityInfo.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
    }

    /** Écran « À propos du téléphone », où Android montre l'IMEI quand le composeur ne peut pas. */
    fun ouvrirAPropos(context: Context) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private val CONNUS = listOf(
        "com.samsung.android.dialer",
        "com.google.android.dialer",
        "com.android.dialer",
        "com.android.contacts",
        "com.huawei.contacts",
        "com.android.incallui",
    )
}
