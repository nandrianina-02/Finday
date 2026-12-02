package com.finday.app.core.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences as DsPreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.finday.app.core.theme.Accent
import com.finday.app.core.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<DsPreferences> by preferencesDataStore(name = "reglages")

/** Téléchargement automatique des MMS (CDC 8). */
enum class MmsDownload(val key: String) {
    ALWAYS("always"), WIFI("wifi"), NEVER("never");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: ALWAYS
    }
}

/**
 * Réglages propres à Finday (CDC 15). Stockés localement uniquement ; aucune
 * synchronisation (CDC 16).
 */
data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val accent: Accent = Accent.BLEU,
    val textScale: Float = 1f,
    /** Aperçu du texte des SMS dans les notifications. */
    val notificationPreview: Boolean = true,
    /** Contenu des messages visible sur l'écran verrouillé (CDC 17). */
    val showOnLockScreen: Boolean = false,
    val confirmDelete: Boolean = true,
    /** SIM préférée pour les SMS : identifiant d'abonnement, -1 = demander. */
    val smsSubscriptionId: Int = -1,
    /** SIM préférée pour les appels : identifiant du compte téléphonique, vide = demander. */
    val callAccountId: String = "",
    val mmsDownload: MmsDownload = MmsDownload.ALWAYS,
    val onboardingDone: Boolean = false,
    val appLock: Boolean = false,
    /** Délai avant reverrouillage quand l'application passe en arrière-plan, en secondes. */
    val appLockDelaySeconds: Int = 30,
    /** Rappel de sauvegarde, en jours ; 0 = désactivé (CDC 16.1). */
    val backupReminderDays: Int = 0,
    val lastBackupAt: Long = 0L,
    val spamFilter: Boolean = true,
    val autoCategories: Boolean = true,
    val otpInNotification: Boolean = true,
    val searchHistory: Boolean = true,
    /** Vibration légère qui confirme les gestes (appui long, suppression, archivage). */
    val haptics: Boolean = true,
    /** Taille du texte des discussions, réglée en pinçant l'écran (0,8 à 1,8). */
    val conversationZoom: Float = 1f,
)

class Preferences(private val context: Context) {

    private object K {
        val theme = stringPreferencesKey("theme")
        val accent = stringPreferencesKey("accent")
        val textScale = floatPreferencesKey("text_scale")
        val notificationPreview = booleanPreferencesKey("notification_preview")
        val showOnLockScreen = booleanPreferencesKey("show_on_lock_screen")
        val confirmDelete = booleanPreferencesKey("confirm_delete")
        val smsSubscriptionId = intPreferencesKey("sms_subscription_id")
        val callAccountId = stringPreferencesKey("call_account_id")
        val mmsDownload = stringPreferencesKey("mms_download")
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val appLock = booleanPreferencesKey("app_lock")
        val appLockDelay = intPreferencesKey("app_lock_delay")
        val backupReminderDays = intPreferencesKey("backup_reminder_days")
        val lastBackupAt = longPreferencesKey("last_backup_at")
        val spamFilter = booleanPreferencesKey("spam_filter")
        val autoCategories = booleanPreferencesKey("auto_categories")
        val otpInNotification = booleanPreferencesKey("otp_in_notification")
        val searchHistory = booleanPreferencesKey("search_history")
        val haptics = booleanPreferencesKey("haptics")
        val conversationZoom = floatPreferencesKey("conversation_zoom")
    }

    val settings: Flow<Settings> = context.dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { p ->
            val d = Settings()
            Settings(
                theme = ThemeMode.of(p[K.theme]),
                accent = Accent.of(p[K.accent]),
                textScale = p[K.textScale] ?: d.textScale,
                notificationPreview = p[K.notificationPreview] ?: d.notificationPreview,
                showOnLockScreen = p[K.showOnLockScreen] ?: d.showOnLockScreen,
                confirmDelete = p[K.confirmDelete] ?: d.confirmDelete,
                smsSubscriptionId = p[K.smsSubscriptionId] ?: d.smsSubscriptionId,
                callAccountId = p[K.callAccountId] ?: d.callAccountId,
                mmsDownload = MmsDownload.of(p[K.mmsDownload]),
                onboardingDone = p[K.onboardingDone] ?: d.onboardingDone,
                appLock = p[K.appLock] ?: d.appLock,
                appLockDelaySeconds = p[K.appLockDelay] ?: d.appLockDelaySeconds,
                backupReminderDays = p[K.backupReminderDays] ?: d.backupReminderDays,
                lastBackupAt = p[K.lastBackupAt] ?: d.lastBackupAt,
                spamFilter = p[K.spamFilter] ?: d.spamFilter,
                autoCategories = p[K.autoCategories] ?: d.autoCategories,
                otpInNotification = p[K.otpInNotification] ?: d.otpInNotification,
                searchHistory = p[K.searchHistory] ?: d.searchHistory,
                haptics = p[K.haptics] ?: d.haptics,
                conversationZoom = p[K.conversationZoom] ?: d.conversationZoom,
            )
        }

    suspend fun current(): Settings = settings.first()

    suspend fun setTheme(v: ThemeMode) = context.dataStore.edit { it[K.theme] = v.key }
    suspend fun setAccent(v: Accent) = context.dataStore.edit { it[K.accent] = v.key }
    suspend fun setTextScale(v: Float) = context.dataStore.edit { it[K.textScale] = v }
    suspend fun setNotificationPreview(v: Boolean) = context.dataStore.edit { it[K.notificationPreview] = v }
    suspend fun setShowOnLockScreen(v: Boolean) = context.dataStore.edit { it[K.showOnLockScreen] = v }
    suspend fun setConfirmDelete(v: Boolean) = context.dataStore.edit { it[K.confirmDelete] = v }
    suspend fun setSmsSubscriptionId(v: Int) = context.dataStore.edit { it[K.smsSubscriptionId] = v }
    suspend fun setCallAccountId(v: String) = context.dataStore.edit { it[K.callAccountId] = v }
    suspend fun setMmsDownload(v: MmsDownload) = context.dataStore.edit { it[K.mmsDownload] = v.key }
    suspend fun setOnboardingDone(v: Boolean) = context.dataStore.edit { it[K.onboardingDone] = v }
    suspend fun setAppLock(v: Boolean) = context.dataStore.edit { it[K.appLock] = v }
    suspend fun setAppLockDelay(v: Int) = context.dataStore.edit { it[K.appLockDelay] = v }
    suspend fun setBackupReminderDays(v: Int) = context.dataStore.edit { it[K.backupReminderDays] = v }
    suspend fun setLastBackupAt(v: Long) = context.dataStore.edit { it[K.lastBackupAt] = v }
    suspend fun setSpamFilter(v: Boolean) = context.dataStore.edit { it[K.spamFilter] = v }
    suspend fun setAutoCategories(v: Boolean) = context.dataStore.edit { it[K.autoCategories] = v }
    suspend fun setOtpInNotification(v: Boolean) = context.dataStore.edit { it[K.otpInNotification] = v }
    suspend fun setSearchHistory(v: Boolean) = context.dataStore.edit { it[K.searchHistory] = v }
    suspend fun setHaptics(v: Boolean) = context.dataStore.edit { it[K.haptics] = v }
    suspend fun setConversationZoom(v: Float) = context.dataStore.edit { it[K.conversationZoom] = v }

    /** Réinitialisation des préférences (CDC 15) ; garde l'accueil déjà vu. */
    suspend fun reset() = context.dataStore.edit {
        it.clear()
        it[K.onboardingDone] = true
    }

    /** Export brut pour la sauvegarde locale (CDC 16.1). */
    suspend fun exportMap(): Map<String, String> =
        context.dataStore.data.first().asMap().mapKeys { it.key.name }.mapValues { it.value.toString() }

    /** Restauration : on ne relit que les clés connues, avec leur type attendu. */
    suspend fun importMap(values: Map<String, String>) = context.dataStore.edit { p ->
        values["theme"]?.let { p[K.theme] = it }
        values["accent"]?.let { p[K.accent] = it }
        values["text_scale"]?.toFloatOrNull()?.let { p[K.textScale] = it }
        values["notification_preview"]?.toBooleanStrictOrNull()?.let { p[K.notificationPreview] = it }
        values["show_on_lock_screen"]?.toBooleanStrictOrNull()?.let { p[K.showOnLockScreen] = it }
        values["confirm_delete"]?.toBooleanStrictOrNull()?.let { p[K.confirmDelete] = it }
        values["mms_download"]?.let { p[K.mmsDownload] = it }
        values["app_lock_delay"]?.toIntOrNull()?.let { p[K.appLockDelay] = it }
        values["backup_reminder_days"]?.toIntOrNull()?.let { p[K.backupReminderDays] = it }
        values["spam_filter"]?.toBooleanStrictOrNull()?.let { p[K.spamFilter] = it }
        values["auto_categories"]?.toBooleanStrictOrNull()?.let { p[K.autoCategories] = it }
        values["otp_in_notification"]?.toBooleanStrictOrNull()?.let { p[K.otpInNotification] = it }
        values["search_history"]?.toBooleanStrictOrNull()?.let { p[K.searchHistory] = it }
        values["haptics"]?.toBooleanStrictOrNull()?.let { p[K.haptics] = it }
        // Les SIM et le verrouillage dépendent de l'appareil : jamais restaurés.
    }
}
