package com.finday.app.appels

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.theme.FindayTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Écran d'un appel Internet. Le retour arrière ferme l'écran sans raccrocher :
 * l'appel continue, la notification le rouvre.
 */
class AppelActivity : ComponentActivity() {

    // Langue choisie dans Finday (CDC 15), appliquée avant toute ressource.
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(com.finday.app.core.system.Language.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // L'écran d'appel est toujours sombre (forceDark) : sans style explicite, un téléphone en
        // thème clair dessinerait des icônes de barre système sombres sur ce fond sombre.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        repondre.value = intent?.getBooleanExtra(NotificationsAppel.EXTRA_REPONDRE, false) == true

        setContent {
            val s by app.prefs.settings.collectAsStateWithLifecycle(Settings())
            // Toujours sombre, comme l'écran d'appel téléphonique : lisible partout et économe sur OLED.
            FindayTheme(accent = s.accent, textScale = s.textScale, forceDark = true) {
                EcranAppel(onFinish = { if (!isFinishing) finish() }, repondreAuto = repondre.value)
            }
        }

        // Capteur de proximité, comme pour un appel par la SIM (InCallActivity) : écran éteint contre
        // l'oreille dès que le son sort par l'écouteur. Pas pendant la sonnerie d'un appel entrant, où
        // il faut pouvoir répondre, ni en haut-parleur, casque ou Bluetooth.
        lifecycleScope.launch {
            app.appels.appel
                .map { a -> a != null && contreOreille(a) }
                .distinctUntilChanged()
                .collect { actif -> proximite(actif) }
        }
    }

    /**
     * Touche de volume pendant la sonnerie : elle coupe la sonnerie au lieu de régler un
     * volume. En communication, elle règle de nouveau le volume de l'appel.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val a = app.appels.appel.value
        if (com.finday.app.core.appel.CoupureVolume.estToucheVolume(keyCode) &&
            a != null && a.etat == EtatAppel.ENTRANT && !a.accepte
        ) {
            app.appels.couperSonnerie()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun contreOreille(a: AppelInternet): Boolean {
        val enCours = when (a.etat) {
            EtatAppel.SORTANT, EtatAppel.SONNE, EtatAppel.EN_COURS -> true
            EtatAppel.ENTRANT -> a.accepte
            else -> false
        }
        return enCours && a.sortie == TypeSortie.ECOUTEUR
    }

    private var verrouProximite: PowerManager.WakeLock? = null

    private fun proximite(actif: Boolean) {
        if (actif) {
            if (verrouProximite?.isHeld == true) return
            val pm = getSystemService(PowerManager::class.java) ?: return
            if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
            verrouProximite = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "finday:proximite-internet").apply {
                setReferenceCounted(false)
                acquire(4 * 60 * 60 * 1000L)
            }
        } else {
            verrouProximite?.let { if (it.isHeld) it.release() }
            verrouProximite = null
        }
    }

    override fun onDestroy() {
        proximite(false)
        super.onDestroy()
    }

    /** « Répondre » touché dans la notification alors que l'écran est déjà ouvert (singleTop). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(NotificationsAppel.EXTRA_REPONDRE, false)) repondre.value = true
    }

    /** Vrai quand la personne a répondu depuis la notification : l'écran accepte l'appel (micro compris) sans second toucher. */
    private val repondre = mutableStateOf(false)
}
