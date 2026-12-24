package com.finday.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.finday.app.data.mms.Attachments
import com.finday.app.data.mms.PendingShare
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.finday.app.core.prefs.Settings
import com.finday.app.core.security.Verrouillage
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
        // Restauré avant toute lecture des réglages : une activité recréée (rotation, multi-fenêtre,
        // thème) pendant que Finday est verrouillée ne doit jamais montrer les conversations.
        val etaitVerrouillee = savedInstanceState?.getBoolean(CLE_VERROUILLEE, false) == true
        if (etaitVerrouillee) verrouille.value = true
        lifecycleScope.launch {
            val premiers = container.prefs.settings.first()
            val verrouiller = Verrouillage.aLaCreation(
                active = premiers.appLock,
                nouvelleActivite = savedInstanceState == null,
                etaitVerrouillee = etaitVerrouillee,
                sessionOuverte = sessionOuverte,
            )
            if (verrouiller) {
                verrouille.value = true
            } else if (!premiers.appLock) {
                // Sans verrouillage au lancement, la session est ouverte : l'activer ensuite dans les
                // réglages ne doit pas verrouiller Finday à la prochaine rotation.
                sessionOuverte = true
            }
            // Finday déjà au premier plan : le retour a eu lieu avant cette lecture, il est compté ici.
            if (ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) verifierRetour(premiers)
            reglages.value = premiers
            masquerApercu(premiers.appLock)
            container.prefs.settings.collect {
                reglages.value = it
                masquerApercu(it.appLock)
            }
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
            // Icônes de la barre d'état et de navigation d'après le thème choisi dans Finday.
            // enableEdgeToEdge() seul suit le thème du système : thème sombre choisi sur un
            // téléphone en clair, les icônes sombres disparaissaient sur le fond nuit.
            val sombre = when (settings.theme) {
                com.finday.app.core.theme.ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
                com.finday.app.core.theme.ThemeMode.LIGHT -> false
                com.finday.app.core.theme.ThemeMode.DARK -> true
            }
            androidx.compose.runtime.LaunchedEffect(sombre) { appliquerBarres(sombre) }
            FindayTheme(mode = settings.theme, accent = settings.accent, textScale = settings.textScale, pureBlack = settings.pureBlack) {
              androidx.compose.runtime.CompositionLocalProvider(com.finday.app.core.ui.LocalHapticsEnabled provides settings.haptics) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    FindayNavHost(
                        startOnboarding = accueil,
                        deepLinks = deepLinks,
                        onDeepLinkHandled = { deepLinks.value = null },
                    )
                    com.finday.app.core.ui.RoleHelpHost()
                    com.finday.app.core.system.ArrierePlanHost(actif = !locked && settings.onboardingDone)
                    androidx.compose.animation.AnimatedVisibility(
                        locked,
                        enter = fadeIn(com.finday.app.core.ui.Mouvement.entree(com.finday.app.core.ui.Mouvement.BREF)),
                        exit = fadeOut(com.finday.app.core.ui.Mouvement.sortie(com.finday.app.core.ui.Mouvement.COURT)),
                    ) {
                        LockScreen(onUnlocked = {
                            sessionOuverte = true
                            verrouille.value = false
                        })
                    }
                }
              }
            }
        }
    }

    private fun appliquerBarres(sombre: Boolean) {
        // Barre d'état transparente ; barre de navigation à trois boutons voilée comme le fait
        // enableEdgeToEdge() par défaut (mêmes voiles), pour rester lisible sur le contenu.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { sombre },
            navigationBarStyle = SystemBarStyle.auto(VOILE_NAVIGATION_CLAIR, VOILE_NAVIGATION_SOMBRE) { sombre },
        )
    }

    /**
     * Finday verrouillée ne doit pas laisser lire ses conversations dans l'aperçu des
     * applications récentes (CDC 17). Depuis Android 13, seul l'aperçu est retiré et les
     * captures d'écran restent possibles ; avant, il n'existe que FLAG_SECURE, qui interdit
     * aussi les captures : réservé à qui a choisi le verrouillage.
     */
    private fun masquerApercu(verrouillageActif: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(!verrouillageActif)
        } else if (verrouillageActif) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(CLE_VERROUILLEE, verrouille.value)
    }

    override fun onResume() {
        super.onResume()
        app.sims.refresh()
        com.finday.app.core.system.Foreground.resumed()
        // Une boîte de dialogue (permission, biométrie) ou une rotation fait repasser par onResume
        // sans que la messagerie ait été arrêtée : la redémarrer relirait le coffre et relancerait
        // la connexion pour rien. Seul un vrai retour de l'arrière-plan la démarre.
        if (!app.internet.auPremierPlan) app.internet.demarrer()
        app.agent.surReprise()
        app.commandes.surReprise()
    }

    override fun onStop() {
        super.onStop()
        // Rotation ou changement de thème : l'activité est recréée aussitôt ; arrêter fermerait
        // la WebSocket pour la rouvrir une seconde plus tard.
        if (!isChangingConfigurations) app.internet.arreter()
    }

    override fun onDestroy() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(verrouillage)
        super.onDestroy()
    }

    /**
     * Reverrouillage après un passage en arrière-plan plus long que le délai choisi (CDC 17).
     * L'heure du départ est celle du processus, pas de l'activité : recréée en arrière-plan
     * (changement de thème la nuit), une nouvelle instance l'aurait sinon oubliée.
     */
    private val verrouillage = object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) {
            departArrierePlan = SystemClock.elapsedRealtime()
        }

        override fun onStart(owner: LifecycleOwner) {
            // Réglages pas encore lus (activité recréée au retour) : la lecture fera la vérification.
            reglages.value?.let(::verifierRetour)
        }
    }

    private fun verifierRetour(s: Settings) {
        if (Verrouillage.auRetour(s.appLock, departArrierePlan, SystemClock.elapsedRealtime(), s.appLockDelaySeconds)) {
            sessionOuverte = false
            verrouille.value = true
        }
        // Remis à zéro une fois compté : l'observateur d'une activité recréée reçoit aussitôt un
        // onStart de rattrapage, qui ne doit pas compter de nouveau le même passage en arrière-plan.
        departArrierePlan = 0L
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        if (estPartageDeMedias(intent)) {
            partagerMedias(intent)
            return
        }
        val data: Uri? = intent.data
        val lien: DeepLink? = when (intent.action) {
            ACTION_COMPOSE -> DeepLink.ComposeTo(null, null)
            ACTION_DIALPAD -> DeepLink.Dial(null)
            ACTION_NEW_CONTACT -> DeepLink.NewContact
            ACTION_OPEN_THREAD -> intent.getLongExtra(EXTRA_THREAD_ID, 0L).takeIf { it > 0 }?.let { DeepLink.Conversation(it) }
            // Notification d'un groupe Internet : la conversation s'ouvre par son adresse interne.
            ACTION_OPEN_GROUP -> intent.getStringExtra(EXTRA_ADDRESS)?.takeIf { it.isNotBlank() }?.let { DeepLink.ComposeTo(it, null) }
            ACTION_OPEN_CALLS -> DeepLink.Tab(Routes.CALLS)
            ACTION_OPEN_MESSAGES -> DeepLink.Tab(Routes.MESSAGES)
            ACTION_OPEN_CONTACTS -> DeepLink.Tab(Routes.CONTACTS)
            ACTION_OPEN_AGENT -> DeepLink.Agent
            ACTION_OPEN_INTERNET -> DeepLink.Section(com.finday.app.ui.navigation.SettingsSections.INTERNET)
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

    private fun estPartageDeMedias(intent: Intent): Boolean {
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return false
        val type = intent.type.orEmpty()
        return type.startsWith("image/") || type.startsWith("video/")
    }

    /**
     * Photos ou vidéos partagées depuis une autre application (CDC 7) : elles
     * sont copiées tout de suite, puis l'écran de rédaction les reçoit pour
     * un envoi en MMS une fois le destinataire choisi.
     */
    private fun partagerMedias(intent: Intent) {
        val recus: List<Uri> = if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        }
        val uris = recus.filter { fichierExterne(it) }
        val texte = intent.getStringExtra(Intent.EXTRA_TEXT)
        val type = intent.type
        lifecycleScope.launch {
            // Cinq pièces au plus : au-delà, le MMS dépasserait la taille permise.
            val pieces = uris.take(5).mapNotNull { Attachments.importer(this@MainActivity, it, type) }
            PendingShare.set(pieces)
            deepLinks.value = DeepLink.ComposeTo(null, texte)
        }
    }

    /**
     * Seuls les fichiers servis par un fournisseur de contenu sont acceptés. L'activité est
     * exportée : une application quelconque pourrait « partager » un lien file:// ou un lien
     * vers un fournisseur interne de Finday, et Finday, qui peut lire ses propres fichiers,
     * joindrait au message sa base ou ses réglages (CDC 17). Le FileProvider de Finday reste
     * admis : il n'expose que des dossiers de partage (photo repartagée vers Finday).
     */
    private fun fichierExterne(uri: Uri): Boolean {
        if (uri.scheme != android.content.ContentResolver.SCHEME_CONTENT) return false
        val autorite = uri.authority ?: return false
        return !autorite.startsWith(packageName) || autorite == "$packageName.fichiers"
    }

    /** Contact partagé par une autre application : transmis en texte lisible dans le SMS. */
    private fun vcardText(intent: Intent): String? {
        @Suppress("DEPRECATION")
        val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return intent.getStringExtra(Intent.EXTRA_TEXT)
        if (!fichierExterne(uri)) return null
        val brut = runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull() ?: return null
        return com.finday.app.core.util.VCard.parse(brut).firstOrNull()?.toShareText()
    }

    companion object {
        private const val CLE_VERROUILLEE = "finday_verrouillee"

        // Voiles de la barre de navigation à trois boutons, ceux d'enableEdgeToEdge() par défaut.
        private val VOILE_NAVIGATION_CLAIR = android.graphics.Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        private val VOILE_NAVIGATION_SOMBRE = android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)

        // Propres au processus : un processus neuf (Finday tuée puis rouverte depuis les récents)
        // repart verrouillé même si l'activité restaurée se croyait ouverte. Lus et écrits sur le
        // fil principal seulement (création, cycle de vie, écran de verrouillage).
        private var sessionOuverte = false
        private var departArrierePlan = 0L

        const val ACTION_COMPOSE = "com.finday.app.action.COMPOSE"
        const val ACTION_DIALPAD = "com.finday.app.action.DIALPAD"
        const val ACTION_NEW_CONTACT = "com.finday.app.action.NEW_CONTACT"
        const val ACTION_OPEN_THREAD = "com.finday.app.action.OPEN_THREAD"
        const val ACTION_OPEN_CALLS = "com.finday.app.action.OPEN_CALLS"
        const val ACTION_OPEN_MESSAGES = "com.finday.app.action.OPEN_MESSAGES"
        const val ACTION_OPEN_CONTACTS = "com.finday.app.action.OPEN_CONTACTS"
        const val ACTION_OPEN_AGENT = "com.finday.app.action.OPEN_AGENT"
        const val ACTION_OPEN_INTERNET = "com.finday.app.action.OPEN_INTERNET"
        const val ACTION_OPEN_GROUP = "com.finday.app.action.OPEN_GROUP"
        const val EXTRA_THREAD_ID = "thread_id"
        const val EXTRA_ADDRESS = "address"

        /** Ouvre une conversation Internet par son adresse : numéro (fil SMS fusionné) ou adresse interne (compte sans numéro, groupe). */
        fun groupIntent(context: android.content.Context, adresse: String): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_GROUP)
                .putExtra(EXTRA_ADDRESS, adresse)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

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
