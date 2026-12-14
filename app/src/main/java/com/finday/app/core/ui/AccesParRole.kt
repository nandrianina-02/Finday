package com.finday.app.core.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.finday.app.core.system.Perms
import com.finday.app.core.system.Roles

/**
 * Accès aux SMS ou au journal d'appels. Google Play n'admet READ_SMS et
 * READ_CALL_LOG que pour l'application SMS ou Téléphone par défaut : tant que
 * Finday ne tient pas le rôle, on propose le rôle (qui apporte ces
 * autorisations avec lui) au lieu de demander l'autorisation seule.
 *
 * [etat] se lit comme un [PermissionState] ordinaire ; [roleTenu] permet
 * d'adapter le texte et le bouton (« Définir par défaut » plutôt
 * qu'« Autoriser »).
 */
class AccesParRole(val etat: PermissionState, val roleTenu: Boolean)

@Composable
fun rememberAccesParRole(role: String, permissions: Array<String>, onResult: (Boolean) -> Unit = {}): AccesParRole {
    val context = LocalContext.current
    val resultat by rememberUpdatedState(onResult)
    val autorisation = rememberPermissionState(permissions, onResult)
    var tenu by remember { mutableStateOf(Roles.isHeld(context, role)) }
    val demandeRole = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        tenu = Roles.isHeld(context, role)
        resultat(Perms.granted(context, permissions))
    }
    LifecycleResumeEffect(role) {
        tenu = Roles.isHeld(context, role)
        onPauseOrDispose { }
    }
    val etat = PermissionState(
        granted = autorisation.granted,
        permanentlyDenied = tenu && autorisation.permanentlyDenied,
        request = {
            if (tenu) {
                autorisation.request()
            } else {
                val intention = if (role == Roles.SMS) Roles.requestSmsIntent(context) else Roles.requestDialerIntent(context)
                // Sans écran de rôle (tablette sans téléphonie), la page des applications par défaut d'Android.
                if (intention != null) {
                    runCatching { demandeRole.launch(intention) }
                } else {
                    runCatching { context.startActivity(Roles.defaultAppsSettings().addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
        },
    )
    return AccesParRole(etat, tenu)
}
