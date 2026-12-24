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
import com.finday.app.core.enregistrement.ModeAuto
import com.finday.app.core.theme.Accent
import com.finday.app.core.theme.ChatStyle
import com.finday.app.core.theme.ThemeMode
import com.finday.app.core.util.UssdMenus
import com.finday.app.data.recharge.RechargeCode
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
    /** Action du balayage vers la gauche : archive, delete, read, none. */
    val swipeLeft: String = "archive",
    /** Action du balayage vers la droite : archive, delete, read, none. */
    val swipeRight: String = "none",
    /** Suppression automatique des codes de vérification après ce délai, en heures ; 0 = jamais. */
    val autoCleanOtpHours: Int = 0,
    /** Suppression automatique des promotions après ce délai, en jours ; 0 = jamais. */
    val autoCleanPromoDays: Int = 0,
    /** Refuser les appels en numéro masqué. */
    val blockHiddenCalls: Boolean = false,
    /** Refuser les appels des numéros absents du répertoire. */
    val blockUnknownCalls: Boolean = false,
    /** Ranger dans Spam les SMS des numéros absents du répertoire. */
    val unknownSmsToSpam: Boolean = false,
    /** Rappel le matin des anniversaires enregistrés dans les contacts. */
    val birthdayReminders: Boolean = true,
    /** Sauvegarde automatique tous les N jours ; 0 = désactivée. */
    val autoBackupDays: Int = 0,
    /** Dossier choisi pour la sauvegarde automatique (URI d'arborescence persistante). */
    val autoBackupFolder: String = "",
    /** Thème sombre noir profond, économe sur les écrans AMOLED. */
    val pureBlack: Boolean = false,
    /**
     * Animations Noto des émojis, téléchargées sur fonts.gstatic.com : actives par défaut, à la
     * demande du propriétaire, pour que chaque émoji ait sa propre animation. Seul le code de
     * l'émoji part vers Google, jamais le message (politique de confidentialité) ; le réglage
     * dans Apparence les coupe, et l'animation intégrée prend alors le relais sans connexion.
     */
    val animationsEmojisGoogle: Boolean = true,
    /**
     * Vérification quotidienne des nouvelles versions (version hors Google Play) : active par
     * défaut, sinon les téléphones partagés restaient des mois sur une ancienne version sans le
     * savoir. Elle ne lit qu'un numéro de version sur GitHub et n'envoie rien sur la personne
     * (politique de confidentialité) ; elle se coupe dans Paramètres > À propos.
     */
    val updateCheck: Boolean = true,
    /** Date de la dernière vérification de mise à jour. */
    val lastUpdateCheck: Long = 0L,
    /** Format de recharge par carte, « {code} » remplacé par le code lu : code USSD, ou numéro appelé (Orange). */
    val rechargeYas: String = "#321*{code}#",
    /** Format de recharge par carte, « {code} » remplacé par le code lu : code USSD, ou numéro appelé (Orange). */
    val rechargeOrange: String = "202{code}",
    /** Format de recharge par carte, « {code} » remplacé par le code lu : code USSD, ou numéro appelé (Orange). */
    val rechargeAirtel: String = "*888*{code}#",
    /** Rapports de plantage anonymes envoyés au lancement suivant (CDC 17, FINDAY.md 11) : désactivés par défaut. */
    val crashReports: Boolean = false,
    /** Appels Internet refusés hors Wi-Fi, pour ne pas consommer le forfait de données (lot 3) : désactivé par défaut. */
    val appelsWifiSeulement: Boolean = false,
    /** Enregistrement automatique des appels : désactivé par défaut. */
    val enregistrementAuto: ModeAuto = ModeAuto.NON,
    /** Dossier choisi pour les enregistrements (URI d'arborescence persistante) ; vide = dossier de Finday. */
    val enregistrementDossier: String = "",
    /** L'avertissement « prévenez votre correspondant » a été lu : il ne s'affiche qu'une fois. */
    val enregistrementAvertiVu: Boolean = false,
    /** Sons courts dans les discussions : envoi d'un message, message reçu dans la discussion ouverte. */
    val sonsDiscussion: Boolean = true,
)

class Preferences(private val context: Context) {

    private object K {
        val sonsDiscussion = booleanPreferencesKey("sons_discussion")
        val enregistrementAuto = stringPreferencesKey("enregistrement_auto")
        val enregistrementDossier = stringPreferencesKey("enregistrement_dossier")
        val enregistrementAvertiVu = booleanPreferencesKey("enregistrement_averti_vu")
        val theme = stringPreferencesKey("theme")
        val accent = stringPreferencesKey("accent")
        val textScale = floatPreferencesKey("text_scale")
        val notificationPreview = booleanPreferencesKey("notification_preview")
        val showOnLockScreen = booleanPreferencesKey("show_on_lock_screen")
        val crashReports = booleanPreferencesKey("crash_reports")
        val appelsWifiSeulement = booleanPreferencesKey("appels_wifi_seulement")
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
        val swipeLeft = stringPreferencesKey("swipe_left")
        val swipeRight = stringPreferencesKey("swipe_right")
        val autoCleanOtpHours = intPreferencesKey("auto_clean_otp_hours")
        val autoCleanPromoDays = intPreferencesKey("auto_clean_promo_days")
        val blockHiddenCalls = booleanPreferencesKey("block_hidden_calls")
        val blockUnknownCalls = booleanPreferencesKey("block_unknown_calls")
        val unknownSmsToSpam = booleanPreferencesKey("unknown_sms_to_spam")
        val birthdayReminders = booleanPreferencesKey("birthday_reminders")
        val autoBackupDays = intPreferencesKey("auto_backup_days")
        val autoBackupFolder = stringPreferencesKey("auto_backup_folder")
        val pureBlack = booleanPreferencesKey("pure_black")
        val animationsEmojisGoogle = booleanPreferencesKey("animations_emojis_google")
        val updateCheck = booleanPreferencesKey("update_check")
        val lastUpdateCheck = longPreferencesKey("last_update_check")
        val rechargeYas = stringPreferencesKey("recharge_yas")
        val rechargeOrange = stringPreferencesKey("recharge_orange")
        val rechargeAirtel = stringPreferencesKey("recharge_airtel")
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
                crashReports = p[K.crashReports] ?: d.crashReports,
                appelsWifiSeulement = p[K.appelsWifiSeulement] ?: d.appelsWifiSeulement,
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
                swipeLeft = p[K.swipeLeft] ?: d.swipeLeft,
                swipeRight = p[K.swipeRight] ?: d.swipeRight,
                autoCleanOtpHours = p[K.autoCleanOtpHours] ?: d.autoCleanOtpHours,
                autoCleanPromoDays = p[K.autoCleanPromoDays] ?: d.autoCleanPromoDays,
                blockHiddenCalls = p[K.blockHiddenCalls] ?: d.blockHiddenCalls,
                blockUnknownCalls = p[K.blockUnknownCalls] ?: d.blockUnknownCalls,
                unknownSmsToSpam = p[K.unknownSmsToSpam] ?: d.unknownSmsToSpam,
                birthdayReminders = p[K.birthdayReminders] ?: d.birthdayReminders,
                autoBackupDays = p[K.autoBackupDays] ?: d.autoBackupDays,
                autoBackupFolder = p[K.autoBackupFolder] ?: d.autoBackupFolder,
                pureBlack = p[K.pureBlack] ?: d.pureBlack,
                animationsEmojisGoogle = p[K.animationsEmojisGoogle] ?: d.animationsEmojisGoogle,
                updateCheck = p[K.updateCheck] ?: d.updateCheck,
                lastUpdateCheck = p[K.lastUpdateCheck] ?: d.lastUpdateCheck,
                rechargeYas = p[K.rechargeYas] ?: d.rechargeYas,
                rechargeOrange = p[K.rechargeOrange] ?: d.rechargeOrange,
                rechargeAirtel = p[K.rechargeAirtel] ?: d.rechargeAirtel,
                enregistrementAuto = ModeAuto.de(p[K.enregistrementAuto]),
                enregistrementDossier = p[K.enregistrementDossier] ?: d.enregistrementDossier,
                enregistrementAvertiVu = p[K.enregistrementAvertiVu] ?: d.enregistrementAvertiVu,
                sonsDiscussion = p[K.sonsDiscussion] ?: d.sonsDiscussion,
            )
        }

    suspend fun current(): Settings = settings.first()

    suspend fun setSonsDiscussion(v: Boolean) = context.dataStore.edit { it[K.sonsDiscussion] = v }
    suspend fun setTheme(v: ThemeMode) = context.dataStore.edit { it[K.theme] = v.key }
    suspend fun setAccent(v: Accent) = context.dataStore.edit { it[K.accent] = v.key }
    suspend fun setTextScale(v: Float) = context.dataStore.edit { it[K.textScale] = v }
    suspend fun setNotificationPreview(v: Boolean) = context.dataStore.edit { it[K.notificationPreview] = v }
    suspend fun setShowOnLockScreen(v: Boolean) = context.dataStore.edit { it[K.showOnLockScreen] = v }
    suspend fun setCrashReports(v: Boolean) = context.dataStore.edit { it[K.crashReports] = v }
    suspend fun setAppelsWifiSeulement(v: Boolean) = context.dataStore.edit { it[K.appelsWifiSeulement] = v }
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
    suspend fun setSwipeLeft(v: String) = context.dataStore.edit { it[K.swipeLeft] = v }
    suspend fun setSwipeRight(v: String) = context.dataStore.edit { it[K.swipeRight] = v }
    suspend fun setAutoCleanOtpHours(v: Int) = context.dataStore.edit { it[K.autoCleanOtpHours] = v }
    suspend fun setAutoCleanPromoDays(v: Int) = context.dataStore.edit { it[K.autoCleanPromoDays] = v }
    suspend fun setBlockHiddenCalls(v: Boolean) = context.dataStore.edit { it[K.blockHiddenCalls] = v }
    suspend fun setBlockUnknownCalls(v: Boolean) = context.dataStore.edit { it[K.blockUnknownCalls] = v }
    suspend fun setUnknownSmsToSpam(v: Boolean) = context.dataStore.edit { it[K.unknownSmsToSpam] = v }
    suspend fun setBirthdayReminders(v: Boolean) = context.dataStore.edit { it[K.birthdayReminders] = v }
    suspend fun setAutoBackupDays(v: Int) = context.dataStore.edit { it[K.autoBackupDays] = v }
    suspend fun setAutoBackupFolder(v: String) = context.dataStore.edit { it[K.autoBackupFolder] = v }
    suspend fun setPureBlack(v: Boolean) = context.dataStore.edit { it[K.pureBlack] = v }
    suspend fun setAnimationsEmojisGoogle(v: Boolean) = context.dataStore.edit { it[K.animationsEmojisGoogle] = v }
    suspend fun setUpdateCheck(v: Boolean) = context.dataStore.edit { it[K.updateCheck] = v }
    suspend fun setLastUpdateCheck(v: Long) = context.dataStore.edit { it[K.lastUpdateCheck] = v }
    suspend fun setRechargeYas(v: String) = context.dataStore.edit { it[K.rechargeYas] = v }
    suspend fun setRechargeOrange(v: String) = context.dataStore.edit { it[K.rechargeOrange] = v }
    suspend fun setRechargeAirtel(v: String) = context.dataStore.edit { it[K.rechargeAirtel] = v }
    suspend fun setEnregistrementAuto(v: ModeAuto) = context.dataStore.edit { it[K.enregistrementAuto] = v.cle }
    suspend fun setEnregistrementDossier(v: String) = context.dataStore.edit { it[K.enregistrementDossier] = v }
    suspend fun setEnregistrementAvertiVu(v: Boolean) = context.dataStore.edit { it[K.enregistrementAvertiVu] = v }

    private val styleCommun = stringPreferencesKey("chat_style")
    private fun styleDe(threadId: Long) = stringPreferencesKey("chat_style_$threadId")

    /** Style d'une discussion : le sien, sinon celui commun à toutes. */
    fun chatStyle(threadId: Long): Flow<ChatStyle> = context.dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { ChatStyle.decode(it[styleDe(threadId)] ?: it[styleCommun]) }

    suspend fun setChatStyle(threadId: Long, v: ChatStyle) =
        context.dataStore.edit { it[styleDe(threadId)] = v.encode() }

    /** Style commun à toutes les discussions sans choix propre. */
    val commonChatStyle: Flow<ChatStyle> = context.dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { ChatStyle.decode(it[stringPreferencesKey("chat_style")]) }

    /** Change le style commun sans toucher aux discussions personnalisées. */
    suspend fun setCommonChatStyle(v: ChatStyle) = context.dataStore.edit { it[styleCommun] = v.encode() }

    /** Discussions ayant un style propre, par identifiant. */
    suspend fun ownChatStyles(): Map<Long, String> = context.dataStore.data.first().asMap()
        .mapNotNull { (k, v) ->
            val id = k.name.removePrefix("chat_style_").takeIf { k.name.startsWith("chat_style_") }?.toLongOrNull()
            if (id != null && v is String) id to v else null
        }.toMap()

    private val ussdMenus = stringPreferencesKey("ussd_menus")

    /**
     * Codes USSD qui ouvrent un menu à valider (« 1 pour confirmer ») : Android ne
     * laisse pas une application y répondre, ils passent par la fenêtre du système.
     */
    suspend fun ussdMenus(): Set<String> =
        context.dataStore.data.first()[ussdMenus]?.split('|')?.filter { it.isNotEmpty() }?.toSet().orEmpty()

    /**
     * Retient un code menant à un menu. Jamais un code portant un numéro de carte
     * ou un code secret (CDC 17) : seuls les codes de service courts sont gardés.
     */
    suspend fun retenirUssdMenu(code: String) {
        if (!UssdMenus.retenable(code)) return
        context.dataStore.edit { p ->
            val actuels = p[ussdMenus]?.split('|')?.filter { it.isNotEmpty() }.orEmpty()
            p[ussdMenus] = (actuels - code + code).takeLast(UssdMenus.MAX).joinToString("|")
        }
    }

    /** Photos de fond encore utilisées par un style. */
    suspend fun usedChatPhotos(): Set<String> = context.dataStore.data.first().asMap()
        .filterKeys { it.name.startsWith("chat_style") }
        .values.map { ChatStyle.decode(it as? String).photo }
        .filter { it.isNotEmpty() }
        .toSet()

    /** Retour au style commun. */
    suspend fun clearChatStyle(threadId: Long) = context.dataStore.edit { it.remove(styleDe(threadId)) }

    /** Applique le style partout et efface les choix propres à chaque discussion. */
    suspend fun setChatStyleForAll(v: ChatStyle) = context.dataStore.edit { p ->
        p.asMap().keys.map { it.name }.filter { it.startsWith("chat_style_") }
            .forEach { p.remove(stringPreferencesKey(it)) }
        p[styleCommun] = v.encode()
    }

    /** Réinitialisation des préférences (CDC 15) ; garde l'accueil déjà vu. */
    suspend fun reset() = context.dataStore.edit {
        it.clear()
        it[K.onboardingDone] = true
    }

    /** Export brut pour la sauvegarde locale (CDC 16.1). */
    suspend fun exportMap(): Map<String, String> =
        context.dataStore.data.first().asMap().mapKeys { it.key.name }.mapValues { it.value.toString() }
            // Le consentement aux rapports de plantage est propre à l'appareil : une sauvegarde ne l'emporte pas.
            // Le dossier des enregistrements est une autorisation propre à l'appareil.
            .filterKeys { !it.startsWith("chat_style_") && it != "crash_reports" && it != "enregistrement_dossier" }

    /**
     * Restauration : on ne relit que les clés connues, avec leur type et leurs bornes attendus ;
     * une clé inconnue, d'une version plus récente, ou mal typée est ignorée sans erreur.
     *
     * Jamais restaurés, parce qu'ils dépendent de l'appareil ou de son état : les SIM préférées
     * (`sms_subscription_id`, `call_account_id`), le verrouillage (`app_lock`), l'accueil déjà vu,
     * les dates de dernière sauvegarde et de dernière vérification de mise à jour. Le dossier de
     * sauvegarde automatique n'est repris que si Finday détient encore l'autorisation d'y écrire
     * (même appareil) : sinon, la fréquence non plus, pour ne pas afficher une sauvegarde
     * automatique qui ne s'exécuterait jamais (CDC 22).
     */
    suspend fun importMap(values: Map<String, String>) = context.dataStore.edit { p ->
        fun bool(cle: String) = values[cle]?.toBooleanStrictOrNull()
        fun entier(cle: String) = values[cle]?.toIntOrNull()?.takeIf { it >= 0 }
        fun reel(cle: String, bornes: ClosedFloatingPointRange<Float>) =
            values[cle]?.toFloatOrNull()?.takeIf { it.isFinite() && it in bornes }

        values["theme"]?.takeIf { v -> ThemeMode.entries.any { it.key == v } }?.let { p[K.theme] = it }
        values["accent"]?.takeIf { v -> Accent.entries.any { it.key == v } }?.let { p[K.accent] = it }
        reel("text_scale", 0.8f..1.4f)?.let { p[K.textScale] = it }
        reel("conversation_zoom", 0.8f..1.8f)?.let { p[K.conversationZoom] = it }
        bool("pure_black")?.let { p[K.pureBlack] = it }
        bool("notification_preview")?.let { p[K.notificationPreview] = it }
        bool("show_on_lock_screen")?.let { p[K.showOnLockScreen] = it }
        bool("sons_discussion")?.let { p[K.sonsDiscussion] = it }
        bool("confirm_delete")?.let { p[K.confirmDelete] = it }
        values["mms_download"]?.takeIf { v -> MmsDownload.entries.any { it.key == v } }?.let { p[K.mmsDownload] = it }
        entier("app_lock_delay")?.let { p[K.appLockDelay] = it }
        entier("backup_reminder_days")?.let { p[K.backupReminderDays] = it }
        bool("spam_filter")?.let { p[K.spamFilter] = it }
        bool("auto_categories")?.let { p[K.autoCategories] = it }
        bool("otp_in_notification")?.let { p[K.otpInNotification] = it }
        bool("search_history")?.let { p[K.searchHistory] = it }
        bool("haptics")?.let { p[K.haptics] = it }
        values["swipe_left"]?.takeIf { it in ACTIONS_BALAYAGE }?.let { p[K.swipeLeft] = it }
        values["swipe_right"]?.takeIf { it in ACTIONS_BALAYAGE }?.let { p[K.swipeRight] = it }
        entier("auto_clean_otp_hours")?.let { p[K.autoCleanOtpHours] = it }
        entier("auto_clean_promo_days")?.let { p[K.autoCleanPromoDays] = it }
        bool("block_hidden_calls")?.let { p[K.blockHiddenCalls] = it }
        bool("block_unknown_calls")?.let { p[K.blockUnknownCalls] = it }
        bool("unknown_sms_to_spam")?.let { p[K.unknownSmsToSpam] = it }
        bool("birthday_reminders")?.let { p[K.birthdayReminders] = it }
        bool("animations_emojis_google")?.let { p[K.animationsEmojisGoogle] = it }
        bool("update_check")?.let { p[K.updateCheck] = it }
        bool("appels_wifi_seulement")?.let { p[K.appelsWifiSeulement] = it }
        values["recharge_yas"]?.takeIf { RechargeCode.isValidTemplate(it) }?.let { p[K.rechargeYas] = it.trim() }
        values["recharge_orange"]?.takeIf { RechargeCode.isValidTemplate(it) }?.let { p[K.rechargeOrange] = it.trim() }
        values["recharge_airtel"]?.takeIf { RechargeCode.isValidTemplate(it) }?.let { p[K.rechargeAirtel] = it.trim() }
        // L'avertissement lu va avec le mode automatique : l'enregistreur n'enregistre seul qu'une fois l'avertissement lu.
        bool("enregistrement_averti_vu")?.let { p[K.enregistrementAvertiVu] = it }
        values["enregistrement_auto"]?.takeIf { v -> ModeAuto.entries.any { it.cle == v } }?.let { p[K.enregistrementAuto] = it }
        // Les codes retenus repassent par le même filtre qu'à l'origine : jamais de code secret (CDC 17).
        values["ussd_menus"]?.let { brut ->
            val codes = brut.split('|').filter { it.isNotEmpty() && UssdMenus.retenable(it) }.distinct().takeLast(UssdMenus.MAX)
            if (codes.isNotEmpty()) p[ussdMenus] = codes.joinToString("|")
        }
        val dossier = values["auto_backup_folder"].orEmpty()
        val jours = entier("auto_backup_days")
        if (jours != null && dossier.isNotBlank() && dossierAccessible(dossier)) {
            p[K.autoBackupFolder] = dossier
            p[K.autoBackupDays] = jours
        }
        values["chat_style"]?.let { p[styleCommun] = it }
    }

    /** Finday détient-elle encore l'autorisation persistante d'écrire dans ce dossier ? */
    private fun dossierAccessible(uri: String): Boolean = runCatching {
        context.contentResolver.persistedUriPermissions.any { it.uri.toString() == uri && it.isWritePermission }
    }.getOrDefault(false)

    private companion object {
        /** Actions de balayage connues de la liste des conversations. */
        val ACTIONS_BALAYAGE = setOf("archive", "delete", "read", "none")
    }
}
