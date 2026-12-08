package com.finday.app.appels

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.theme.FindayTheme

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
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            val s by app.prefs.settings.collectAsStateWithLifecycle(Settings())
            // Toujours sombre, comme l'écran d'appel téléphonique : lisible partout et économe sur OLED.
            FindayTheme(accent = s.accent, textScale = s.textScale, forceDark = true) {
                EcranAppel(onFinish = { if (!isFinishing) finish() })
            }
        }
    }
}
