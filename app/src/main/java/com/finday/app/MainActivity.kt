package com.finday.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.finday.app.core.prefs.Settings
import com.finday.app.core.theme.FindayTheme
import com.finday.app.ui.lock.LockScreen
import com.finday.app.ui.navigation.DeepLink
import com.finday.app.ui.navigation.FindayNavHost
import com.finday.app.ui.navigation.Routes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Activité unique. Hérite de FragmentActivity pour le verrouillage
 * biométrique (CDC 17), qui s'appuie sur les fragments.
 */
class MainActivity : FragmentActivity() {

    private val deepLinks = MutableStateFlow<DeepLink?>(null)
    private val reglages = MutableStateFlow<Settings?>(null)
    private val verrouille = MutableStateFlow(false)

    // Langue choisie dans Finday (CDC 15), appliquée avant toute ressource.
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.finday.app.core.system.Language.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = app

        // L'écran de démarrage reste affiché le temps de lire les réglages
        // (quelques millisecondes) : on évite un éclair de mauvais thème.
        splash.setKeepOnScreenCondition { reglages.value == null }
        lifecycleScope.launch {
            val premiers = container.prefs.settings.first()
            if (premiers.appLock && savedInstanceState == null) verrouille.value = true
            reglages.value = premiers
            container.prefs.settings.collect { reglages.value = it }
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(verrouillage)

        if (savedInstanceState == null) handleIntent(intent)

        setContent {
            val s by reglages.collectAsStateWithLifecycle()
            val settings = s ?: return@setContent
            val locked by verrouille.collectAsStateWithLifecycle()
            // Figé à la première lecture : la fin de l'accueil ne doit pas
            // reconstruire le graphe de navigation.
            val accueil = androidx.compose.runtime.remember { !settings.onboardingDone }
            FindayTheme(mode = settings.theme, accent = settings.accent, textScale = settings.textScale) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    FindayNavHost(
                        startOnboarding = accueil,
                        deepLinks = deepLinks,
                        onDeepLinkHandled = { deepLinks.value = null },
                    )
                    androidx.compose.animation.AnimatedVisibility(locked, enter = fadeIn(tween(150)), exit = fadeOut(tween(220))) {
                        LockScreen(onUnlocked = { verrouille.value = false })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        app.sims.refresh()
        com.finday.app.core.system.Foreground.resumed()
    }

    override fun onDestroy() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(verrouillage)
        super.onDestroy()
    }

    /** Reverrouillage après un passage en arrière-plan plus long que le délai choisi (CDC 17). */
    private val verrouillage = object : DefaultLifecycleObserver {
        private var depart = 0L
        override fun onStop(owner: LifecycleOwner) {
            depart = SystemClock.elapsedRealtime()
        }

        override fun onStart(owner: LifecycleOwner) {
            val s = reglages.value ?: return
            if (s.appLock && depart > 0 && SystemClock.elapsedRealtime() - depart > s.appLockDelaySeconds * 1000L) {
                verrouille.value = true
            }
        }
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val data: Uri? = intent.data
        val lien: DeepLink? = when (intent.action) {
            ACTION_COMPOSE -> DeepLink.ComposeTo(null, null)
            ACTION_DIALPAD -> DeepLink.Dial(null)
            ACTION_NEW_CONTACT -> DeepLink.NewContact
            ACTION_OPEN_THREAD -> intent.getLongExtra(EXTRA_THREAD_ID, 0L).takeIf { it > 0 }?.let { DeepLink.Conversation(it) }
            ACTION_OPEN_CALLS -> DeepLink.Tab(Routes.CALLS)
            Intent.ACTION_DIAL, Intent.ACTION_VIEW -> if (data?.scheme == "tel") DeepLink.Dial(data.schemeSpecificPart) else if (intent.action == Intent.ACTION_DIAL) DeepLink.Dial(null) else null
            Intent.ACTION_SENDTO, Intent.ACTION_SEND -> {
                val texte = intent.getStringExtra("sms_body") ?: intent.getStringExtra(Intent.EXTRA_TEXT)
                if (data != null && data.scheme in listOf("sms", "smsto", "mms", "mmsto")) {
                    // Plusieurs destinataires sont séparés par une virgule ou un point-virgule.
                    val dest = data.schemeSpecificPart.substringBefore('?').replace(';', ',')
                    DeepLink.ComposeTo(dest.takeIf { it.isNotBlank() }, texte)
                } else if (intent.type?.contains("vcard") == true) {
                    DeepLink.ComposeTo(null, vcardText(intent))
                } else {
                    DeepLink.ComposeTo(null, texte)
                }
            }
            else -> null
        }
        if (lien != null) deepLinks.value = lien
    }

    /** Contact partagé par une autre application : transmis en texte lisible dans le SMS. */
    private fun vcardText(intent: Intent): String? {
        @Suppress("DEPRECATION")
        val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return intent.getStringExtra(Intent.EXTRA_TEXT)
        val brut = runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull() ?: return null
        return com.finday.app.core.util.VCard.parse(brut).firstOrNull()?.toShareText()
    }

    companion object {
        const val ACTION_COMPOSE = "com.finday.app.action.COMPOSE"
        const val ACTION_DIALPAD = "com.finday.app.action.DIALPAD"
        const val ACTION_NEW_CONTACT = "com.finday.app.action.NEW_CONTACT"
        const val ACTION_OPEN_THREAD = "com.finday.app.action.OPEN_THREAD"
        const val ACTION_OPEN_CALLS = "com.finday.app.action.OPEN_CALLS"
        const val EXTRA_THREAD_ID = "thread_id"

        fun threadIntent(context: android.content.Context, threadId: Long): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_THREAD)
                .putExtra(EXTRA_THREAD_ID, threadId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        fun callsIntent(context: android.content.Context): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_CALLS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
