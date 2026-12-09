package com.finday.app.core.system

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.BuildConfig
import com.finday.app.R
import com.finday.app.app
import com.finday.app.appels.NotificationsAppel
import com.finday.app.unichat.EtatCompte
import kotlinx.coroutines.delay

/**
 * Fonctionnement en arrière-plan. Android ne laisse aucune application se retirer
 * elle-même de l'économie de batterie : il faut l'accord de l'utilisateur. La version
 * directe le demande par la fenêtre système « Autoriser » (un seul appui) ; la version
 * Google Play ouvre la liste des réglages, car le règlement du Play Store réserve
 * cette fenêtre à certaines catégories d'applications.
 */
object ArrierePlan {

    private const val PREFS = "finday_arriere_plan"
    private const val CLE_DEMANDE = "demande_faite"

    /** Vrai si Android n'applique plus l'économie de batterie à Finday. */
    fun libre(contexte: Context): Boolean =
        contexte.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(contexte.packageName) ?: true

    /**
     * Fenêtre « Autoriser » (version directe) ou liste des réglages (version Play).
     * BatteryLife : la permission n'est déclarée que dans la version directe (le manifeste
     * de la version Play la retire), seule à emprunter la fenêtre système.
     */
    @SuppressLint("BatteryLife")
    fun intention(contexte: Context): Intent =
        if (BuildConfig.DEMANDE_ARRIERE_PLAN) {
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + contexte.packageName))
        } else {
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        }

    /** Une seule demande spontanée : un refus est respecté, le bouton d'essai des réglages reste là pour revenir dessus. */
    fun dejaDemande(contexte: Context): Boolean =
        contexte.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(CLE_DEMANDE, false)

    fun marquerDemande(contexte: Context) {
        contexte.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(CLE_DEMANDE, true).apply()
    }

    /** Même règle pour le plein écran des appels : une demande spontanée, puis la ligne des réglages Internet. */
    fun pleinEcranDemande(contexte: Context): Boolean =
        contexte.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(CLE_PLEIN_ECRAN, false)

    fun marquerPleinEcran(contexte: Context) {
        contexte.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(CLE_PLEIN_ECRAN, true).apply()
    }

    private const val CLE_PLEIN_ECRAN = "plein_ecran_demande"
}

/**
 * Demandes uniques, dès que le compte Internet est connecté : c'est à ce moment que Finday
 * doit pouvoir être réveillée fermée (messages et appels Internet). D'abord l'économie de
 * batterie, puis, au retour, le plein écran des appels (Android 14 peut le refuser : un
 * appel Internet sonnait alors écran éteint). Rien tant que l'accueil n'est pas fini ou
 * que l'application est verrouillée.
 */
@Composable
fun ArrierePlanHost(actif: Boolean) {
    val contexte = LocalContext.current
    val internet = contexte.app.internet
    val etat by internet.etat.collectAsStateWithLifecycle()
    // Chaque retour de réglage relance l'examen : la demande suivante vient alors.
    var retours by remember { mutableIntStateOf(0) }
    val lanceur = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { retours++ }
    val connecte = etat is EtatCompte.Connecte
    LaunchedEffect(actif, connecte, retours) {
        if (!actif || !connecte || !internet.notificationsActivees()) return@LaunchedEffect
        val batterie = !ArrierePlan.libre(contexte) && !ArrierePlan.dejaDemande(contexte)
        val pleinEcran = !NotificationsAppel.peutPleinEcran(contexte) && !ArrierePlan.pleinEcranDemande(contexte)
        if (!batterie && !pleinEcran) return@LaunchedEffect
        // Laisse l'écran se poser avant la fenêtre système.
        delay(1_500)
        if (batterie) {
            ArrierePlan.marquerDemande(contexte)
            runCatching { lanceur.launch(ArrierePlan.intention(contexte)) }
        } else {
            ArrierePlan.marquerPleinEcran(contexte)
            // Le réglage d'Android n'est qu'un interrupteur sans explication : une ligne la donne.
            Toast.makeText(contexte, R.string.appel_plein_ecran_demande, Toast.LENGTH_LONG).show()
            runCatching { lanceur.launch(NotificationsAppel.intentionPleinEcran(contexte)) }
        }
    }
}
