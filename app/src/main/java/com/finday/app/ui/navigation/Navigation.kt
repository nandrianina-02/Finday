package com.finday.app.ui.navigation

import com.finday.app.ui.calls.RechargeScreen
import com.finday.app.ui.money.MoneyScreen
import com.finday.app.ui.stats.StatsScreen
import com.finday.app.ui.messages.StarredScreen
import com.finday.app.ui.messages.PrivateScreen
import com.finday.app.ui.qr.QrScreen
import com.finday.app.ui.messages.ScheduledScreen
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.theme.FindayTheme
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import android.net.Uri
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.finday.app.R
import com.finday.app.app
import com.finday.app.ui.calls.BlockedScreen
import com.finday.app.ui.calls.CallDetailsScreen
import com.finday.app.ui.calls.CallsScreen
import com.finday.app.ui.calls.DialerScreen
import com.finday.app.ui.contacts.ContactDetailScreen
import com.finday.app.ui.contacts.ContactEditScreen
import com.finday.app.ui.contacts.ContactsScreen
import com.finday.app.ui.contacts.DuplicatesScreen
import com.finday.app.ui.messages.ArchivedScreen
import com.finday.app.ui.messages.ComposeScreen
import com.finday.app.ui.messages.ConversationScreen
import com.finday.app.ui.messages.ConversationsScreen
import com.finday.app.ui.onboarding.OnboardingScreen
import com.finday.app.ui.settings.LanceurConsentementSms
import com.finday.app.ui.search.SearchScreen
import com.finday.app.ui.settings.SettingsScreen
import com.finday.app.ui.settings.SettingsSectionScreen
import kotlinx.coroutines.flow.StateFlow

object Routes {
    const val MESSAGES = "messages"
    const val CALLS = "calls"
    const val CONTACTS = "contacts"
    const val SETTINGS = "settings"
    const val ONBOARDING = "onboarding"
    const val SEARCH = "search"
    const val ARCHIVED = "archived"
    const val CONVERSATION = "conversation/{threadId}?address={address}&body={body}&q={q}&m={m}"
    const val COMPOSE = "compose?to={to}&body={body}"
    const val DIALER = "dialer?number={number}"
    const val CALL_DETAILS = "call_details/{number}"
    const val BLOCKED = "blocked"
    /** Comptes Internet bloqués (UniChat), distincts des numéros bloqués. */
    const val COMPTES_BLOQUES = "comptes_bloques"
    const val CONTACT = "contact/{id}"
    const val CONTACT_EDIT = "contact_edit?id={id}&number={number}"
    const val DUPLICATES = "duplicates"
    const val SETTINGS_SECTION = "settings/{section}"
    const val SCHEDULED = "scheduled"
    const val MONEY = "money"
    const val RECHARGE = "recharge"
    const val RECHARGES_HISTORIQUE = "recharges_historique"
    const val STATS = "stats"
    const val STARRED = "starred"
    const val ENREGISTREMENTS = "enregistrements?numero={numero}"
    const val PRIVATE = "private"
    const val QR = "qr?scan={scan}"
    const val AGENT = "agent"
    const val GROUP_INFO = "group_info/{id}"
    const val JOIGNABLES = "joignables"
    const val APPELS_INTERNET = "appels_internet/{id}?nom={nom}"
    const val PHOTO_APPEL = "photo_appel?cle={cle}&nom={nom}"

    val tabs = listOf(MESSAGES, CALLS, CONTACTS, SETTINGS)
}

/** Sections des paramètres, ouvertes par [Navigator.settings]. */
object SettingsSections {
    const val APPEARANCE = "appearance"
    const val NOTIFICATIONS = "notifications"
    const val MESSAGES = "messages"
    const val CALLS = "calls"
    const val SIMS = "sims"
    const val PRIVACY = "privacy"
    const val PERMISSIONS = "permissions"
    const val BACKUP = "backup"
    const val SPAM = "spam"
    const val QUICK_REPLIES = "quick_replies"
    const val STORAGE = "storage"
    const val ABOUT = "about"
    const val INTERNET = "internet"
    const val CHANGELOG = "changelog"
}

private fun enc(s: String?): String = Uri.encode(s.orEmpty())

/** Navigation partagée par tous les écrans, sans passer le contrôleur partout. */
class Navigator(val controller: NavHostController) {
    fun back() {
        if (!controller.popBackStack()) tab(Routes.MESSAGES)
    }

    fun tab(route: String) = controller.navigate(route) {
        popUpTo(controller.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    /**
     * [recherche] et [message] viennent de la recherche générale : la discussion s'ouvre
     * avec sa recherche interne remplie, positionnée sur le message touché.
     */
    fun conversation(threadId: Long, address: String? = null, body: String? = null, recherche: String? = null, message: String? = null) =
        controller.navigate(
            "conversation/$threadId?address=${enc(address)}&body=${enc(body)}&q=${enc(recherche)}&m=${enc(message)}",
        ) { launchSingleTop = true }

    /** Conversation avec un numéro, existante ou non (créée au premier envoi). */
    fun conversationWith(address: String, body: String? = null, recherche: String? = null, message: String? = null) =
        conversation(0L, address, body, recherche, message)

    fun compose(to: String? = null, body: String? = null) = controller.navigate("compose?to=${enc(to)}&body=${enc(body)}")
    fun search() = controller.navigate(Routes.SEARCH) { launchSingleTop = true }
    fun archived() = controller.navigate(Routes.ARCHIVED) { launchSingleTop = true }
    fun dialer(number: String? = null) = controller.navigate("dialer?number=${enc(number)}") { launchSingleTop = true }
    fun callDetails(number: String) = controller.navigate("call_details/${enc(number)}")
    fun blocked() = controller.navigate(Routes.BLOCKED) { launchSingleTop = true }
    fun comptesBloques() = controller.navigate(Routes.COMPTES_BLOQUES) { launchSingleTop = true }
    // Un double appui sur une ligne empilait deux fois la même fiche : il fallait
    // revenir deux fois en arrière. Aucune de ces pages n'en ouvre une autre du
    // même type, le remplacement au sommet ne fait donc rien perdre.
    fun contact(id: Long) = controller.navigate("contact/$id") { launchSingleTop = true }
    fun editContact(id: Long? = null, number: String? = null) =
        controller.navigate("contact_edit?id=${id ?: -1L}&number=${enc(number)}") { launchSingleTop = true }
    fun duplicates() = controller.navigate(Routes.DUPLICATES) { launchSingleTop = true }
    fun scheduled() = controller.navigate(Routes.SCHEDULED) { launchSingleTop = true }
    fun money() = controller.navigate(Routes.MONEY) { launchSingleTop = true }
    fun recharge() = controller.navigate(Routes.RECHARGE) { launchSingleTop = true }
    fun historiqueRecharges() = controller.navigate(Routes.RECHARGES_HISTORIQUE) { launchSingleTop = true }
    fun stats() = controller.navigate(Routes.STATS) { launchSingleTop = true }
    fun starred() = controller.navigate(Routes.STARRED) { launchSingleTop = true }
    fun joignables() = controller.navigate(Routes.JOIGNABLES) { launchSingleTop = true }
    /** Historique des appels Internet avec un compte : date, durée, données échangées. */
    fun appelsInternet(utilisateurId: String, nom: String) = controller.navigate("appels_internet/${enc(utilisateurId)}?nom=${enc(nom)}")
    /** Photo d'appel en plein écran : réglage général sans clé, ou celui d'un correspondant (tel:… ou net:…). */
    fun photoAppel(cle: String? = null, nom: String? = null) = controller.navigate("photo_appel?cle=${enc(cle)}&nom=${enc(nom)}")
    /** Enregistrements d'appel ; avec un numéro, seulement ceux de ce correspondant. */
    fun enregistrements(numero: String? = null) = controller.navigate("enregistrements?numero=${enc(numero)}") { launchSingleTop = true }
    fun agent() = controller.navigate(Routes.AGENT) { launchSingleTop = true }
    fun groupInfo(id: String) = controller.navigate("group_info/${enc(id)}") { launchSingleTop = true }
    fun privateConversations() = controller.navigate(Routes.PRIVATE) { launchSingleTop = true }
    fun qr(scan: Boolean) = controller.navigate("qr?scan=$scan")
    fun settings(section: String) = controller.navigate("settings/$section")
}

val LocalNavigator = staticCompositionLocalOf<Navigator> { error("Navigator absent") }

/** Destination demandée de l'extérieur : notification, partage, raccourci, intention tel:/sms:. */
sealed interface DeepLink {
    data class Conversation(val threadId: Long) : DeepLink
    data class ComposeTo(val to: String?, val body: String?) : DeepLink
    data class Dial(val number: String?) : DeepLink
    data class Tab(val route: String) : DeepLink
    data object NewContact : DeepLink
    data object Agent : DeepLink
    data class Section(val section: String) : DeepLink
}

/*
 * Animations d'entrée et de sortie des pages, choisies selon la nature de
 * chaque page (CDC 14.2 : animations discrètes). Toutes restent entre 150 et
 * 400 ms, sans rebond : un mouvement qui traîne fait paraître l'application
 * lente sur les téléphones d'entrée de gamme.
 *
 * - Onglets : fondu enchaîné, avec une légère dérive dans le sens de
 *   l'onglet choisi (gauche ou droite).
 * - Pages de détail (discussion, fiche, réglage) : la page arrive de la
 *   droite, celle d'en dessous recule un peu et s'assombrit ; le retour
 *   rejoue le mouvement à l'envers.
 * - Formulaires de création (nouveau message, contact) : montée depuis le
 *   bas, comme une feuille posée sur la page, qui reste visible en retrait.
 * - Recherche : descend légèrement du haut, là où se trouvait le champ.
 * - Clavier téléphonique : monte depuis le bas, plus franchement.
 * - Fin de l'accueil : fondu avec un léger zoom arrière vers les messages.
 */
private enum class Motion { TAB, PUSH, MODAL, SEARCH, KEYPAD, ROOT }

private fun motionOf(route: String?): Motion = when {
    route == null -> Motion.PUSH
    route in Routes.tabs -> Motion.TAB
    route == Routes.SEARCH -> Motion.SEARCH
    route.startsWith("dialer") -> Motion.KEYPAD
    route.startsWith("compose") || route.startsWith("contact_edit") -> Motion.MODAL
    route == Routes.ONBOARDING -> Motion.ROOT
    else -> Motion.PUSH
}

// Décélération marquée à l'arrivée, accélération franche au départ.
private val arrivee = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val depart = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

private fun <T> douce(ms: Int, delay: Int = 0): FiniteAnimationSpec<T> = tween(ms, delay, arrivee)
private fun <T> vive(ms: Int, delay: Int = 0): FiniteAnimationSpec<T> = tween(ms, delay, depart)

private val AnimatedContentTransitionScope<NavBackStackEntry>.cible: Motion get() = motionOf(targetState.destination.route)
private val AnimatedContentTransitionScope<NavBackStackEntry>.source: Motion get() = motionOf(initialState.destination.route)

/** Sens de déplacement entre deux onglets : 1 vers la droite, -1 vers la gauche. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.sens(): Int {
    val a = Routes.tabs.indexOf(initialState.destination.route)
    val b = Routes.tabs.indexOf(targetState.destination.route)
    return if (a < 0 || b < 0) 0 else b.compareTo(a)
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.ongletEntre(): EnterTransition {
    val s = sens()
    return fadeIn(douce(260, 60)) + slideInHorizontally(douce(340)) { s * it / 8 }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.ongletSort(): ExitTransition {
    val s = sens()
    return fadeOut(vive(140)) + slideOutHorizontally(vive(220)) { -s * it / 8 }
}

/** Page qui arrive (navigation vers l'avant). */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.entree(): EnterTransition = when (cible) {
    Motion.TAB -> if (source == Motion.ROOT) {
        fadeIn(douce(380)) + scaleIn(douce(380), initialScale = 1.05f)
    } else {
        ongletEntre()
    }
    Motion.PUSH -> slideInHorizontally(douce(380)) { it } + fadeIn(douce(200))
    Motion.MODAL -> slideInVertically(douce(400)) { it / 3 } + fadeIn(douce(260))
    Motion.SEARCH -> slideInVertically(douce(320)) { -it / 10 } + fadeIn(douce(240))
    Motion.KEYPAD -> slideInVertically(douce(380)) { it / 2 } + fadeIn(douce(260))
    Motion.ROOT -> fadeIn(douce(300))
}

/** Page qui s'efface sous la nouvelle (navigation vers l'avant). */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.sortie(): ExitTransition = when (cible) {
    Motion.TAB -> if (source == Motion.ROOT) fadeOut(vive(200)) else ongletSort()
    Motion.PUSH -> slideOutHorizontally(douce(380)) { -it / 4 } + fadeOut(douce(380), targetAlpha = 0.3f)
    Motion.MODAL -> scaleOut(douce(400), targetScale = 0.92f) + fadeOut(douce(340), targetAlpha = 0.4f)
    Motion.SEARCH -> fadeOut(vive(160))
    Motion.KEYPAD -> fadeOut(douce(300), targetAlpha = 0.5f)
    Motion.ROOT -> fadeOut(vive(200))
}

/** Page qui réapparaît quand on revient en arrière. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.retourEntree(): EnterTransition = when (source) {
    Motion.TAB -> ongletEntre()
    Motion.PUSH -> slideInHorizontally(douce(360)) { -it / 4 } + fadeIn(douce(320), initialAlpha = 0.3f)
    Motion.MODAL -> scaleIn(douce(360), initialScale = 0.92f) + fadeIn(douce(300), initialAlpha = 0.4f)
    Motion.SEARCH -> fadeIn(douce(220, 60))
    Motion.KEYPAD -> fadeIn(douce(260), initialAlpha = 0.5f)
    Motion.ROOT -> fadeIn(douce(300))
}

/** Page qu'on quitte en revenant en arrière : elle repart par où elle est venue. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.retourSortie(): ExitTransition = when (source) {
    Motion.TAB -> ongletSort()
    Motion.PUSH -> slideOutHorizontally(vive(300)) { it }
    Motion.MODAL -> slideOutVertically(vive(300)) { it / 3 } + fadeOut(vive(260, 40))
    Motion.SEARCH -> slideOutVertically(vive(240)) { -it / 10 } + fadeOut(vive(200))
    Motion.KEYPAD -> slideOutVertically(vive(300)) { it / 2 } + fadeOut(vive(260, 40))
    Motion.ROOT -> fadeOut(vive(200))
}

private data class Tab(val route: String, val label: Int, val icon: ImageVector, val iconSelected: ImageVector)

private val onglets = listOf(
    Tab(Routes.MESSAGES, R.string.nav_messages, Icons.Outlined.ChatBubbleOutline, Icons.Rounded.ChatBubble),
    Tab(Routes.CALLS, R.string.nav_calls, Icons.Outlined.Call, Icons.Rounded.Call),
    Tab(Routes.CONTACTS, R.string.nav_contacts, Icons.Outlined.Contacts, Icons.Rounded.Contacts),
    Tab(Routes.SETTINGS, R.string.nav_settings, Icons.Outlined.Settings, Icons.Rounded.Settings),
)

@Composable
fun FindayNavHost(
    startOnboarding: Boolean,
    deepLinks: StateFlow<DeepLink?>,
    onDeepLinkHandled: () -> Unit,
) {
    val controller = rememberNavController()
    val navigator = remember(controller) { Navigator(controller) }
    val container = LocalContext.current.app
    val entry by controller.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val barreVisible = route in Routes.tabs
    val nonLus by container.sms.unreadTotal.collectAsStateWithLifecycle(0)
    val manquesGsm by remember { container.calls.observeNewMissed() }.collectAsStateWithLifecycle(0)
    // Les appels Internet manqués s'ajoutent à la pastille de l'onglet Appels.
    val manquesInternet by remember { container.db.appelsInternet().observeNouveaux() }.collectAsStateWithLifecycle(0)
    val manques = manquesGsm + manquesInternet
    val lien by deepLinks.collectAsStateWithLifecycle()

    // L'accueil terminé fait partie des clés : un lien arrivé pendant l'accueil
    // (notification, partage) attendait sinon un nouveau lien pour être suivi.
    LaunchedEffect(lien, entry != null, route == Routes.ONBOARDING) {
        val l = lien ?: return@LaunchedEffect
        if (entry == null || route == Routes.ONBOARDING) return@LaunchedEffect
        when (l) {
            is DeepLink.Conversation -> navigator.conversation(l.threadId)
            is DeepLink.ComposeTo -> if (!l.to.isNullOrBlank()) navigator.conversationWith(l.to, l.body) else navigator.compose(null, l.body)
            is DeepLink.Dial -> navigator.dialer(l.number)
            is DeepLink.Tab -> navigator.tab(l.route)
            DeepLink.NewContact -> navigator.editContact()
            DeepLink.Agent -> navigator.agent()
            is DeepLink.Section -> navigator.settings(l.section)
        }
        onDeepLinkHandled()
    }

    val haptics = rememberHaptics()
    // Fenêtre d'accord pour le SMS de vérification, quand Finday n'est pas l'application SMS.
    LanceurConsentementSms()
    // Grand écran (tablette, pliable ouvert) : rail latéral au lieu de la barre du bas (CDC 14.2).
    val large = LocalConfiguration.current.screenWidthDp >= 600

    CompositionLocalProvider(LocalNavigator provides navigator) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = FindayTheme.colors.frame,
            bottomBar = {
                androidx.compose.animation.AnimatedVisibility(
                    visible = barreVisible && !large,
                    enter = slideInVertically(tween(220)) { it } + fadeIn(tween(220)),
                    exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(180)),
                ) {
                    NavigationBar(containerColor = FindayTheme.colors.frame) {
                        onglets.forEach { t ->
                            val selected = route == t.route
                            val compteur = when (t.route) {
                                Routes.MESSAGES -> nonLus
                                Routes.CALLS -> manques
                                else -> 0
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { if (!selected) { haptics.tap(); navigator.tab(t.route) } },
                                icon = {
                                    BadgedBox(badge = {
                                        if (compteur > 0) Badge(
                                            containerColor = if (t.route == Routes.CALLS) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                        ) { Text(if (compteur > 99) "99+" else compteur.toString()) }
                                    }) {
                                        Icon(if (selected) t.iconSelected else t.icon, contentDescription = null)
                                    }
                                },
                                label = { Text(stringResource(t.label)) },
                                colors = NavigationBarItemDefaults.colors(
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                ),
                            )
                        }
                    }
                }
            },
        ) { padding ->
          Row(Modifier.fillMaxSize().padding(padding)) {
            androidx.compose.animation.AnimatedVisibility(
                visible = barreVisible && large,
                enter = slideInHorizontally(tween(220)) { -it } + fadeIn(tween(220)),
                exit = slideOutHorizontally(tween(180)) { -it } + fadeOut(tween(180)),
            ) {
                NavigationRail(containerColor = FindayTheme.colors.frame) {
                    Spacer(Modifier.weight(1f))
                    onglets.forEach { t ->
                        val selected = route == t.route
                        val compteur = when (t.route) {
                            Routes.MESSAGES -> nonLus
                            Routes.CALLS -> manques
                            else -> 0
                        }
                        NavigationRailItem(
                            selected = selected,
                            onClick = { if (!selected) { haptics.tap(); navigator.tab(t.route) } },
                            icon = {
                                BadgedBox(badge = {
                                    if (compteur > 0) Badge(
                                        containerColor = if (t.route == Routes.CALLS) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    ) { Text(if (compteur > 99) "99+" else compteur.toString()) }
                                }) {
                                    Icon(if (selected) t.iconSelected else t.icon, contentDescription = null)
                                }
                            },
                            label = { Text(stringResource(t.label)) },
                            colors = NavigationRailItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                            ),
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
            NavHost(
                navController = controller,
                startDestination = if (startOnboarding) Routes.ONBOARDING else Routes.MESSAGES,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                enterTransition = { entree() },
                exitTransition = { sortie() },
                popEnterTransition = { retourEntree() },
                popExitTransition = { retourSortie() },
            ) {
                composable(Routes.ONBOARDING) {
                    OnboardingScreen(onDone = {
                        controller.navigate(Routes.MESSAGES) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
                    })
                }
                composable(Routes.MESSAGES) { ConversationsScreen() }
                composable(Routes.CALLS) { CallsScreen() }
                composable(Routes.CONTACTS) { ContactsScreen() }
                composable(Routes.SETTINGS) { SettingsScreen() }
                composable(Routes.SEARCH) { SearchScreen() }
                composable(Routes.ARCHIVED) { ArchivedScreen() }
                composable(
                    Routes.CONVERSATION,
                    arguments = listOf(
                        navArgument("threadId") { type = NavType.LongType },
                        navArgument("address") { type = NavType.StringType; defaultValue = "" },
                        navArgument("body") { type = NavType.StringType; defaultValue = "" },
                        navArgument("q") { type = NavType.StringType; defaultValue = "" },
                        navArgument("m") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { e ->
                    val a = e.arguments
                    ConversationScreen(
                        threadId = a?.getLong("threadId") ?: 0L,
                        address = a?.getString("address")?.takeIf { it.isNotEmpty() },
                        body = a?.getString("body")?.takeIf { it.isNotEmpty() },
                        rechercheInitiale = a?.getString("q")?.takeIf { it.isNotBlank() },
                        messageCible = a?.getString("m")?.takeIf { it.isNotEmpty() },
                    )
                }
                composable(
                    Routes.COMPOSE,
                    arguments = listOf(
                        navArgument("to") { type = NavType.StringType; defaultValue = "" },
                        navArgument("body") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { e ->
                    ComposeScreen(
                        to = e.arguments?.getString("to")?.takeIf { it.isNotEmpty() },
                        body = e.arguments?.getString("body")?.takeIf { it.isNotEmpty() },
                    )
                }
                composable(
                    Routes.DIALER,
                    arguments = listOf(navArgument("number") { type = NavType.StringType; defaultValue = "" }),
                ) { e ->
                    DialerScreen(number = e.arguments?.getString("number")?.takeIf { it.isNotEmpty() })
                }
                composable(
                    Routes.CALL_DETAILS,
                    arguments = listOf(navArgument("number") { type = NavType.StringType }),
                ) { e -> CallDetailsScreen(number = e.arguments?.getString("number").orEmpty()) }
                composable(Routes.BLOCKED) { BlockedScreen() }
                composable(Routes.COMPTES_BLOQUES) { com.finday.app.ui.settings.ComptesBloquesScreen() }
                composable(
                    Routes.CONTACT,
                    arguments = listOf(navArgument("id") { type = NavType.LongType }),
                ) { e -> ContactDetailScreen(id = e.arguments?.getLong("id") ?: 0L) }
                composable(
                    Routes.CONTACT_EDIT,
                    arguments = listOf(
                        navArgument("id") { type = NavType.LongType; defaultValue = -1L },
                        navArgument("number") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { e ->
                    ContactEditScreen(
                        id = e.arguments?.getLong("id")?.takeIf { it > 0 },
                        number = e.arguments?.getString("number")?.takeIf { it.isNotEmpty() },
                    )
                }
                composable(Routes.DUPLICATES) { DuplicatesScreen() }
                composable(Routes.SCHEDULED) { ScheduledScreen() }
                composable(Routes.MONEY) { MoneyScreen() }
                composable(Routes.RECHARGE) { RechargeScreen() }
                composable(Routes.RECHARGES_HISTORIQUE) { com.finday.app.ui.calls.HistoriqueRechargesScreen() }
                composable(Routes.STATS) { StatsScreen() }
                composable(Routes.STARRED) { StarredScreen() }
                composable(Routes.JOIGNABLES) { com.finday.app.ui.contacts.JoignablesScreen() }
                composable(
                    Routes.APPELS_INTERNET,
                    arguments = listOf(
                        navArgument("id") { type = NavType.StringType },
                        navArgument("nom") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { e ->
                    com.finday.app.ui.calls.AppelsInternetScreen(
                        utilisateurId = e.arguments?.getString("id").orEmpty(),
                        nom = e.arguments?.getString("nom").orEmpty(),
                    )
                }
                composable(
                    Routes.PHOTO_APPEL,
                    arguments = listOf(
                        navArgument("cle") { type = NavType.StringType; defaultValue = "" },
                        navArgument("nom") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { e ->
                    com.finday.app.ui.calls.PhotoAppelScreen(
                        cle = e.arguments?.getString("cle")?.takeIf { it.isNotEmpty() },
                        nom = e.arguments?.getString("nom")?.takeIf { it.isNotEmpty() },
                    )
                }
                composable(
                    Routes.ENREGISTREMENTS,
                    arguments = listOf(navArgument("numero") { type = NavType.StringType; defaultValue = "" }),
                ) { e -> com.finday.app.ui.enregistrements.EnregistrementsScreen(numero = e.arguments?.getString("numero")?.takeIf { it.isNotEmpty() }) }
                composable(Routes.AGENT) { com.finday.app.ui.messages.AgentScreen() }
                composable(Routes.PRIVATE) { PrivateScreen() }
                composable(
                    Routes.GROUP_INFO,
                    arguments = listOf(navArgument("id") { type = NavType.StringType }),
                ) { e -> com.finday.app.ui.messages.GroupeInfosScreen(groupeId = e.arguments?.getString("id").orEmpty()) }
                composable(
                    Routes.QR,
                    arguments = listOf(navArgument("scan") { type = NavType.BoolType; defaultValue = false }),
                ) { e -> QrScreen(scan = e.arguments?.getBoolean("scan") ?: false) }
                composable(
                    Routes.SETTINGS_SECTION,
                    arguments = listOf(navArgument("section") { type = NavType.StringType }),
                ) { e -> SettingsSectionScreen(section = e.arguments?.getString("section").orEmpty()) }
            }
          }
        }
    }
}
