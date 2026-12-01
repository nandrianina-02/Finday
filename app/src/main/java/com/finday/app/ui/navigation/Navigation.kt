package com.finday.app.ui.navigation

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
    const val CONVERSATION = "conversation/{threadId}?address={address}&body={body}"
    const val COMPOSE = "compose?to={to}&body={body}"
    const val DIALER = "dialer?number={number}"
    const val CALL_DETAILS = "call_details/{number}"
    const val BLOCKED = "blocked"
    const val CONTACT = "contact/{id}"
    const val CONTACT_EDIT = "contact_edit?id={id}&number={number}"
    const val DUPLICATES = "duplicates"
    const val SETTINGS_SECTION = "settings/{section}"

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

    fun conversation(threadId: Long, address: String? = null, body: String? = null) =
        controller.navigate("conversation/$threadId?address=${enc(address)}&body=${enc(body)}") { launchSingleTop = true }

    /** Conversation avec un numéro, existante ou non (créée au premier envoi). */
    fun conversationWith(address: String, body: String? = null) = conversation(0L, address, body)

    fun compose(to: String? = null, body: String? = null) = controller.navigate("compose?to=${enc(to)}&body=${enc(body)}")
    fun search() = controller.navigate(Routes.SEARCH) { launchSingleTop = true }
    fun archived() = controller.navigate(Routes.ARCHIVED) { launchSingleTop = true }
    fun dialer(number: String? = null) = controller.navigate("dialer?number=${enc(number)}") { launchSingleTop = true }
    fun callDetails(number: String) = controller.navigate("call_details/${enc(number)}")
    fun blocked() = controller.navigate(Routes.BLOCKED) { launchSingleTop = true }
    fun contact(id: Long) = controller.navigate("contact/$id")
    fun editContact(id: Long? = null, number: String? = null) = controller.navigate("contact_edit?id=${id ?: -1L}&number=${enc(number)}")
    fun duplicates() = controller.navigate(Routes.DUPLICATES)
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
}

// Transitions : un léger glissement et un fondu, courts (220 à 300 ms).
private const val DUREE = 280
private fun entree(): EnterTransition =
    fadeIn(tween(DUREE)) + slideInHorizontally(tween(DUREE, easing = FastOutSlowInEasing)) { it / 8 }
private fun sortie(): ExitTransition = fadeOut(tween(DUREE / 2))
private fun retourEntree(): EnterTransition = fadeIn(tween(DUREE))
private fun retourSortie(): ExitTransition =
    fadeOut(tween(DUREE / 2)) + slideOutHorizontally(tween(DUREE, easing = FastOutSlowInEasing)) { it / 8 }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.entreTabs(): Boolean =
    initialState.destination.route in Routes.tabs && targetState.destination.route in Routes.tabs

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
    val manques by remember { container.calls.observeNewMissed() }.collectAsStateWithLifecycle(0)
    val lien by deepLinks.collectAsStateWithLifecycle()

    LaunchedEffect(lien, entry != null) {
        val l = lien ?: return@LaunchedEffect
        if (entry == null || route == Routes.ONBOARDING) return@LaunchedEffect
        when (l) {
            is DeepLink.Conversation -> navigator.conversation(l.threadId)
            is DeepLink.ComposeTo -> if (!l.to.isNullOrBlank()) navigator.conversationWith(l.to, l.body) else navigator.compose(null, l.body)
            is DeepLink.Dial -> navigator.dialer(l.number)
            is DeepLink.Tab -> navigator.tab(l.route)
            DeepLink.NewContact -> navigator.editContact()
        }
        onDeepLinkHandled()
    }

    CompositionLocalProvider(LocalNavigator provides navigator) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                androidx.compose.animation.AnimatedVisibility(
                    visible = barreVisible,
                    enter = slideInVertically(tween(220)) { it } + fadeIn(tween(220)),
                    exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(180)),
                ) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        onglets.forEach { t ->
                            val selected = route == t.route
                            val compteur = when (t.route) {
                                Routes.MESSAGES -> nonLus
                                Routes.CALLS -> manques
                                else -> 0
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { if (!selected) navigator.tab(t.route) },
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
            NavHost(
                navController = controller,
                startDestination = if (startOnboarding) Routes.ONBOARDING else Routes.MESSAGES,
                modifier = Modifier.fillMaxSize().padding(padding),
                enterTransition = { if (entreTabs()) fadeIn(tween(200)) else entree() },
                exitTransition = { if (entreTabs()) fadeOut(tween(120)) else sortie() },
                popEnterTransition = { if (entreTabs()) fadeIn(tween(200)) else retourEntree() },
                popExitTransition = { if (entreTabs()) fadeOut(tween(120)) else retourSortie() },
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
                    ),
                ) { e ->
                    val a = e.arguments
                    ConversationScreen(
                        threadId = a?.getLong("threadId") ?: 0L,
                        address = a?.getString("address")?.takeIf { it.isNotEmpty() },
                        body = a?.getString("body")?.takeIf { it.isNotEmpty() },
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
                    enterTransition = { slideInVertically(tween(DUREE, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(DUREE)) },
                    popExitTransition = { slideOutVertically(tween(220)) { it / 3 } + fadeOut(tween(200)) },
                ) { e ->
                    DialerScreen(number = e.arguments?.getString("number")?.takeIf { it.isNotEmpty() })
                }
                composable(
                    Routes.CALL_DETAILS,
                    arguments = listOf(navArgument("number") { type = NavType.StringType }),
                ) { e -> CallDetailsScreen(number = e.arguments?.getString("number").orEmpty()) }
                composable(Routes.BLOCKED) { BlockedScreen() }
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
                composable(
                    Routes.SETTINGS_SECTION,
                    arguments = listOf(navArgument("section") { type = NavType.StringType }),
                ) { e -> SettingsSectionScreen(section = e.arguments?.getString("section").orEmpty()) }
            }
        }
    }
}
