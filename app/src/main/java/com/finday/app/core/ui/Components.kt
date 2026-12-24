package com.finday.app.core.ui

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.finday.app.R
import com.finday.app.core.system.Perms
import com.finday.app.core.theme.FindayTheme

/**
 * État vide sobre : pictogramme nu, titre et une phrase. Pas de pastille ni
 * d'illustration décorative.
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    text: String? = null,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f), modifier = Modifier.size(36.dp))
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (text != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            action()
        }
    }
}

/** Libellé de section dans une liste : petit texte d'accent, casse normale. */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        // Annoncé comme titre : TalkBack permet de sauter de section en section (CDC 20).
        modifier = modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 6.dp).semantics { heading() },
    )
}

/** Filet de séparation pleine largeur, décalé sous le texte quand il y a un avatar. */
@Composable
fun ListDivider(inset: Boolean = false) {
    HorizontalDivider(
        modifier = Modifier.padding(start = if (inset) 76.dp else 0.dp),
        thickness = 0.6.dp,
        color = FindayTheme.colors.divider,
    )
}

/** Ligne de réglage façon Android : icône nue, titre, sous-titre, élément à droite. */
@Composable
fun SettingRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    /** Action irréversible : titre et icône prennent la couleur d'erreur du thème. */
    danger: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    SettingRowLayout(
        title, subtitle, icon, enabled,
        interaction = if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier,
        danger = danger,
        trailing = trailing,
    )
}

/**
 * Mise en page commune des lignes de réglage. Titre, sous-titre et élément
 * de droite sont lus d'un seul tenant par TalkBack (CDC 20).
 */
@Composable
private fun SettingRowLayout(
    title: String,
    subtitle: String?,
    icon: ImageVector?,
    enabled: Boolean,
    interaction: Modifier,
    danger: Boolean = false,
    trailing: (@Composable () -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(interaction)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                icon, null,
                tint = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    danger -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = when {
                    !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                    danger -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.5f),
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val haptics = rememberHaptics()
    // Toute la ligne est l'interrupteur : un seul élément à toucher et à
    // annoncer (« activé », « désactivé »), pas un interrupteur séparé (CDC 20).
    SettingRowLayout(
        title, subtitle, icon, enabled,
        interaction = Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = { haptics.toggle(it); onChange(it) }),
    ) {
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** Confirmation avant une suppression définitive (CDC 6, 15). */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }) {
                Text(confirmLabel, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** Champ de recherche en tête d'onglet (CDC 3, 14.1) : ouvre la recherche globale. */
@Composable
fun SearchPill(hint: String, onClick: () -> Unit, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp),
    ) {
        Row(Modifier.padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(14.dp))
            Text(
                hint,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (trailing != null) trailing()
        }
    }
}

/**
 * Suit une autorisation et la redemande sur action de l'utilisateur. L'état
 * est relu à chaque retour au premier plan : l'utilisateur a pu l'accorder
 * dans les paramètres d'Android entre-temps (CDC 2).
 */
class PermissionState(
    val granted: Boolean,
    /** Refus définitif : seule la page des paramètres d'Android permet de revenir dessus. */
    val permanentlyDenied: Boolean,
    val request: () -> Unit,
)

@Composable
fun rememberPermissionState(permissions: Array<String>, onResult: (Boolean) -> Unit = {}): PermissionState {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(Perms.granted(context, permissions)) }
    var demande by remember { mutableStateOf(false) }
    var refusDefinitif by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        granted = Perms.granted(context, permissions)
        demande = true
        val activity = context as? Activity
        refusDefinitif = !granted && activity != null && permissions.filter { res[it] == false }
            .none { activity.shouldShowRequestPermissionRationale(it) }
        onResult(granted)
    }
    LifecycleResumeEffect(permissions.joinToString()) {
        granted = Perms.granted(context, permissions)
        onPauseOrDispose { }
    }
    return PermissionState(
        granted = granted || permissions.isEmpty(),
        permanentlyDenied = demande && refusDefinitif,
        request = {
            if (demande && refusDefinitif) openAppSettings(context)
            else launcher.launch(permissions)
        },
    )
}

fun openAppSettings(context: android.content.Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/**
 * Explication d'une autorisation manquante, à la place du contenu qu'elle
 * conditionne (CDC 2, 14.2 : état « permission manquante »).
 */
@Composable
fun PermissionRequest(
    icon: ImageVector,
    title: String,
    text: String,
    state: PermissionState,
    modifier: Modifier = Modifier,
    /** Libellé du bouton à la place d'« Autoriser » : « Définir par défaut » quand c'est un rôle qui est proposé. */
    actionLabel: String? = null,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmptyState(icon = icon, title = title, text = if (state.permanentlyDenied) stringResource(R.string.perm_denied_forever) else text) {
            androidx.compose.material3.Button(onClick = state.request) {
                Text(if (state.permanentlyDenied) stringResource(R.string.perm_open_settings) else actionLabel ?: stringResource(R.string.perm_allow))
            }
        }
    }
}

/**
 * Bandeau discret en tête de liste : Finday fonctionne en mode dégradé et
 * propose de devenir l'application par défaut (CDC 2).
 */
@Composable
fun InfoBanner(
    visible: Boolean,
    icon: ImageVector,
    title: String,
    text: String,
    actionLabel: String,
    onAction: () -> Unit,
    onDismiss: (() -> Unit)? = null,
) {
    // Durées explicites : les valeurs par défaut (ressort) ne suivaient pas le rythme des autres transitions.
    androidx.compose.animation.AnimatedVisibility(
        visible,
        enter = fadeIn(Mouvement.entree()) + expandVertically(Mouvement.standard()),
        exit = fadeOut(Mouvement.sortie()) + shrinkVertically(Mouvement.standard(Mouvement.BREF)),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp).size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(2.dp))
                        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (onDismiss != null) {
                        TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    TextButton(onClick = onAction) { Text(actionLabel) }
                }
            }
        }
    }
}

/** Petite pastille de compteur (non-lus, manqués). */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    if (count <= 0) return
    Surface(color = color, shape = RoundedCornerShape(50), modifier = modifier.heightIn(min = 20.dp)) {
        Box(Modifier.padding(horizontal = 6.dp, vertical = 1.dp), contentAlignment = Alignment.Center) {
            Text(
                if (count > 99) "99+" else count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

/** Marges standard du contenu en bas de liste, au-dessus d'un bouton flottant. */
val FabClearance = PaddingValues(bottom = 96.dp)
