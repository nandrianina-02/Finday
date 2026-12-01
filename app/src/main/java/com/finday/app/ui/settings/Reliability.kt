package com.finday.app.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as AndroidSettings

/**
 * Réception fiable des SMS et des appels (CDC 13, 19, 24) : plusieurs
 * fabricants (Tecno, Infinix, itel, Xiaomi, Oppo...) arrêtent les
 * applications en arrière-plan. Finday ne peut pas changer ces réglages
 * lui-même ; il ouvre la bonne page et explique quoi faire.
 */
object Reliability {

    fun isIgnoringBatteryOptimizations(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    /**
     * Liste des applications exemptées d'optimisation. On n'utilise pas la
     * demande directe d'exemption : elle exige une autorisation que Google
     * Play réserve à quelques catégories d'applications (CDC 24).
     */
    fun openBatterySettings(context: Context) {
        if (safeStart(context, Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) return
        openAppDetails(context)
    }

    fun openAppDetails(context: Context) {
        safeStart(
            context,
            Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
        )
    }

    private val fabricants = mapOf(
        "xiaomi" to listOf(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        ),
        "redmi" to listOf(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        ),
        "poco" to listOf(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        ),
        // Tecno, Infinix et itel partagent le gestionnaire de Transsion.
        "tecno" to transsion(),
        "infinix" to transsion(),
        "itel" to transsion(),
        "oppo" to coloros(),
        "realme" to coloros(),
        "oneplus" to coloros(),
        "vivo" to listOf(
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
        ),
        "huawei" to listOf(
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
        ),
        "honor" to listOf(
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        ),
        "samsung" to listOf(
            ComponentName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
        ),
    )

    private fun transsion() = listOf(
        ComponentName("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"),
        ComponentName("com.transsion.phonemanager", "com.itel.autobootmanager.activity.AutoBootMgrActivity"),
    )

    private fun coloros() = listOf(
        ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
        ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
        ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
    )

    /** Nom du fabricant s'il est connu pour couper les applications en arrière-plan, sinon null. */
    fun manufacturerWithAutostart(): String? {
        val m = Build.MANUFACTURER.orEmpty().lowercase()
        val b = Build.BRAND.orEmpty().lowercase()
        return if (fabricants.containsKey(m) || fabricants.containsKey(b)) Build.MANUFACTURER else null
    }

    /**
     * Ouvre la page de démarrage automatique du fabricant. Ces pages ne sont
     * pas documentées et changent selon les versions : on les essaie une à
     * une, puis on se replie sur la page de l'application.
     */
    fun openAutostartSettings(context: Context) {
        val m = Build.MANUFACTURER.orEmpty().lowercase()
        val b = Build.BRAND.orEmpty().lowercase()
        val essais = fabricants[m] ?: fabricants[b] ?: emptyList()
        for (c in essais) {
            if (safeStart(context, Intent().setComponent(c))) return
        }
        openAppDetails(context)
    }
}
