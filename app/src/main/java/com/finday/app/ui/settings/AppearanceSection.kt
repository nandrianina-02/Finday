package com.finday.app.ui.settings

import com.finday.app.ui.messages.ChatStyleSheet
import com.finday.app.core.theme.ChatStyle
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Cake
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.ScreenLockPortrait
import androidx.compose.material.icons.outlined.Password
import com.finday.app.core.ui.rememberHaptics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.Channels
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.system.Language
import com.finday.app.core.system.Perms
import com.finday.app.core.theme.Accent
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.theme.ThemeMode
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.SettingRow
import com.finday.app.core.ui.SwitchRow
import com.finday.app.core.ui.rememberPermissionState
import kotlinx.coroutines.launch

/** Thème, couleur d'accent et taille du texte (CDC 15). */
@Composable
internal fun AppearanceSection() {
    val container = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val s by container.prefs.settings.collectAsStateWithLifecycle(Settings())
    // Valeur suivie pendant le glissement : la préférence n'est écrite qu'au
    // relâchement, sinon toute l'interface se recomposerait à chaque pas.
    var taille by remember { mutableFloatStateOf(s.textScale) }
    LaunchedEffect(s.textScale) { taille = s.textScale }
    val haptics = rememberHaptics()

    SectionScaffold(stringResource(R.string.set_appearance)) {
        item { LanguageRow() }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_theme)) }
        ThemeMode.entries.forEach { mode ->
            item(key = "theme-${mode.key}") {
                RadioRow(
                    label = themeName(mode),
                    selected = s.theme == mode,
                    onClick = { scope.launch { container.prefs.setTheme(mode) } },
                    subtitle = if (mode == ThemeMode.SYSTEM) stringResource(R.string.set_theme_system_hint) else null,
                )
            }
        }
        // Le noir profond ne concerne que le thème sombre : masqué en thème clair imposé.
        if (s.theme != ThemeMode.LIGHT) {
            item(key = "noir-profond") {
                SwitchRow(
                    title = stringResource(R.string.set_pure_black),
                    subtitle = stringResource(R.string.set_pure_black_text),
                    checked = s.pureBlack,
                    icon = Icons.Outlined.DarkMode,
                    onChange = { v -> scope.launch { container.prefs.setPureBlack(v) } },
                )
            }
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_accent)) }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Accent.entries.forEach { a ->
                    AccentDisk(
                        accent = a,
                        selected = a == s.accent,
                        label = accentName(a),
                        onClick = {
                            haptics.tap()
                            scope.launch { container.prefs.setAccent(a) }
                        },
                    )
                }
            }
        }
        item { ListDivider() }
        // Chaque groupe de l'écran a son en-tête ; celui des discussions n'en avait pas.
        item { SectionHeader(stringResource(R.string.set_messages)) }
        item { ChatStyleRow() }
        item {
            // Désactivé par défaut : sans ce choix, aucune requête vers les serveurs de Google
            // (l'émoji s'anime avec le mouvement intégré, core/util/PosesEmoji.kt).
            SwitchRow(
                title = stringResource(R.string.conf_emojis_google_titre),
                subtitle = stringResource(R.string.conf_emojis_google_texte),
                checked = s.animationsEmojisGoogle,
                icon = Icons.Outlined.EmojiEmotions,
                onChange = { v -> scope.launch { container.prefs.setAnimationsEmojisGoogle(v) } },
            )
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_text_size)) }
        item {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                Text(
                    stringResource(
                        when {
                            taille < 0.95f -> R.string.set_text_small
                            taille < 1.1f -> R.string.set_text_normal
                            taille < 1.25f -> R.string.set_text_large
                            else -> R.string.set_text_xlarge
                        },
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Slider(
                    value = taille,
                    onValueChange = {
                        // Un léger cran à chaque palier franchi.
                        if (kotlin.math.abs(it - taille) > 0.01f) haptics.tap()
                        taille = it
                    },
                    onValueChangeFinished = { scope.launch { container.prefs.setTextScale(taille) } },
                    valueRange = 0.85f..1.3f,
                    steps = 2,
                )
                // Aperçu : la densité courante porte déjà l'échelle enregistrée,
                // on n'applique que l'écart avec la valeur en cours de réglage.
                val rapport = taille / s.textScale.coerceAtLeast(0.5f)
                val style = MaterialTheme.typography.bodyLarge
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                    Surface(
                        color = FindayTheme.colors.bubbleSent,
                        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 6.dp),
                        modifier = Modifier.widthIn(max = 280.dp),
                    ) {
                        Text(
                            stringResource(R.string.set_text_preview),
                            style = style.copy(fontSize = style.fontSize * rapport, lineHeight = style.lineHeight * rapport),
                            color = FindayTheme.colors.onBubbleSent,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_touch)) }
        item {
            SwitchRow(
                title = stringResource(R.string.set_haptics),
                subtitle = stringResource(R.string.set_haptics_hint),
                icon = Icons.Outlined.Vibration,
                checked = s.haptics,
                onChange = { scope.launch { container.prefs.setHaptics(it) } },
            )
        }
    }
}

/** Style commun des discussions ; celles personnalisées gardent le leur. */
@Composable
private fun ChatStyleRow() {
    val container = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val style by container.prefs.commonChatStyle.collectAsStateWithLifecycle(ChatStyle())
    var ouvert by remember { mutableStateOf(false) }
    SettingRow(
        title = stringResource(R.string.set_chat_style),
        subtitle = stringResource(R.string.set_chat_style_hint),
        icon = Icons.Outlined.Palette,
        onClick = { ouvert = true },
    )
    if (ouvert) {
        ChatStyleSheet(
            style = style,
            title = stringResource(R.string.set_chat_style),
            onChange = { scope.launch { container.prefs.setCommonChatStyle(it) } },
            onDismiss = { ouvert = false },
        )
    }
}

/**
 * Langue de l'interface (CDC 15). Le changement recrée l'écran : Android 13
 * et suivants le font eux-mêmes, Language.apply s'en charge avant.
 */
@Composable
private fun LanguageRow() {
    val context = LocalContext.current
    var langue by remember { mutableStateOf(Language.current(context)) }
    var choix by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()
    val options = listOf(
        Language.SYSTEM to stringResource(R.string.set_language_system),
        "fr" to stringResource(R.string.set_language_fr),
        "mg" to stringResource(R.string.set_language_mg),
        "en" to stringResource(R.string.set_language_en),
    )
    SettingRow(
        title = stringResource(R.string.set_language),
        subtitle = options.firstOrNull { it.first == langue }?.second ?: options.first().second,
        icon = Icons.Outlined.Language,
        onClick = { choix = true },
    )
    if (choix) {
        AlertDialog(
            onDismissRequest = { choix = false },
            title = { Text(stringResource(R.string.set_language), modifier = Modifier.semantics { heading() }) },
            text = {
                Column {
                    options.forEach { (tag, nom) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .selectable(selected = tag == langue, role = Role.RadioButton) {
                                    haptics.tap()
                                    choix = false
                                    if (tag != langue) {
                                        langue = tag
                                        Language.apply(context, tag)
                                    }
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = tag == langue, onClick = null)
                            Text(nom, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choix = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
internal fun AccentDisk(accent: Accent, selected: Boolean, label: String, onClick: () -> Unit) {
    val couleur = if (FindayTheme.colors.isDark) accent.dark else accent.light
    val anneau by animateDpAsState(if (selected) 3.dp else 0.dp, tween(180), label = "anneau")
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .border(anneau, MaterialTheme.colorScheme.onSurface, CircleShape)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = label
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(couleur),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Icons.Outlined.Check, null, tint = encreSur(couleur), modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * Encre la plus lisible sur [fond] : le blanc habituel, ou l'encre sombre sur une teinte claire.
 * Les accents du thème sombre sont clairs : une coche blanche y tombait à 1,8:1 (CDC 20).
 */
@Composable
private fun encreSur(fond: Color): Color {
    val claire = FindayTheme.colors.onColorFill
    val sombre = FindayTheme.colors.onLightFill
    return if (contraste(fond, sombre) > contraste(fond, claire)) sombre else claire
}

/** Rapport de contraste WCAG entre deux couleurs, de 1 à 21. */
private fun contraste(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return if (la > lb) la / lb else lb / la
}

/** Notifications (CDC 13) : ce que Finday décide, puis les canaux gérés par Android. */
@Composable
internal fun NotificationsSection() {
    val context = LocalContext.current
    val container = context.app
    val scope = rememberCoroutineScope()
    val s by container.prefs.settings.collectAsStateWithLifecycle(Settings())
    val permission = rememberPermissionState(Perms.NOTIFICATIONS)
    var actives by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    LifecycleResumeEffect(Unit) {
        actives = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose { }
    }

    val canaux = listOf(
        Channels.MESSAGES to R.string.channel_messages,
        Channels.CODES to R.string.channel_codes,
        Channels.MISSED_CALLS to R.string.channel_missed_calls,
        Channels.INCOMING_CALLS to R.string.channel_incoming_calls,
        Channels.ONGOING_CALLS to R.string.channel_ongoing_calls,
        Channels.SENDING to R.string.channel_sending,
        Channels.BACKUP to R.string.channel_backup,
        Channels.BIRTHDAYS to R.string.contact_birthday_channel,
        Channels.NEW_ON_FINDAY to R.string.joignables_channel,
        Channels.WEB_SENT to R.string.web_sent_channel,
        Channels.AGENT to R.string.agent_channel,
    ) + listOfNotNull(
        // Mêmes conditions qu'à la création des canaux (FindayApp) : un canal absent ouvrirait une page vide.
        (Channels.UPDATES to R.string.set_update_channel).takeIf { Channels.updatesAvailable },
        (Channels.WEB_SYNC to R.string.sync_channel).takeIf { Channels.webSyncVisible },
    )

    SectionScaffold(stringResource(R.string.set_notifications)) {
        if (!permission.granted || !actives) {
            item {
                SettingRow(
                    title = stringResource(R.string.set_notif_disabled),
                    subtitle = stringResource(R.string.set_notif_disabled_text),
                    icon = Icons.Outlined.NotificationsOff,
                    onClick = { if (!permission.granted) permission.request() else openAppNotificationSettings(context) },
                ) {
                    Button(onClick = { if (!permission.granted) permission.request() else openAppNotificationSettings(context) }) {
                        Text(stringResource(R.string.perm_allow))
                    }
                }
            }
            item { ListDivider() }
        }
        item { SectionHeader(stringResource(R.string.set_notif_content)) }
        item {
            SwitchRow(
                title = stringResource(R.string.set_notif_preview),
                subtitle = stringResource(R.string.set_notif_preview_text),
                checked = s.notificationPreview,
                // Une icône par ligne du groupe : sans elle, ces trois titres sortaient de l'alignement des deux suivants.
                icon = Icons.Outlined.Visibility,
                onChange = { v -> scope.launch { container.prefs.setNotificationPreview(v) } },
            )
        }
        item {
            SwitchRow(
                title = stringResource(R.string.set_notif_lockscreen),
                subtitle = stringResource(R.string.set_notif_lockscreen_text),
                checked = s.showOnLockScreen,
                // Même icône que le même réglage dans Confidentialité.
                icon = Icons.Outlined.ScreenLockPortrait,
                onChange = { v -> scope.launch { container.prefs.setShowOnLockScreen(v) } },
            )
        }
        item {
            SwitchRow(
                title = stringResource(R.string.set_notif_otp),
                subtitle = stringResource(R.string.set_notif_otp_text),
                checked = s.otpInNotification,
                icon = Icons.Outlined.Password,
                onChange = { v -> scope.launch { container.prefs.setOtpInNotification(v) } },
            )
        }
        item {
            SwitchRow(
                title = stringResource(R.string.set_sons_discussion),
                subtitle = stringResource(R.string.set_sons_discussion_text),
                checked = s.sonsDiscussion,
                icon = Icons.AutoMirrored.Outlined.VolumeUp,
                onChange = { v -> scope.launch { container.prefs.setSonsDiscussion(v) } },
            )
        }
        item {
            SwitchRow(
                title = stringResource(R.string.set_birthdays),
                subtitle = stringResource(R.string.set_birthdays_text),
                checked = s.birthdayReminders,
                icon = Icons.Outlined.Cake,
                onChange = { v -> scope.launch { container.prefs.setBirthdayReminders(v) } },
            )
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_notif_channels)) }
        item { NoteText(stringResource(R.string.set_notif_channels_text)) }
        canaux.forEach { (id, label) ->
            item(key = "canal-$id") {
                SettingRow(
                    title = stringResource(label),
                    onClick = { openChannelSettings(context, id) },
                    trailing = {
                        TextButton(onClick = { openChannelSettings(context, id) }) { Text(stringResource(R.string.set_open)) }
                    },
                )
            }
        }
    }
}
