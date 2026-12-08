package com.finday.app.ui.messages

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.agent.ActionAgent
import com.finday.app.core.agent.AgentFinday
import com.finday.app.core.agent.MessageAgent
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.util.Category
import com.finday.app.core.util.Dates
import com.finday.app.data.sms.Conversation
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.ui.navigation.SettingsSections

/** Nom affiché de l'agent : une marque, identique dans toutes les langues. */
internal const val NOM_AGENT = "Finday"

/** Ligne de l'agent dans la liste des conversations ; mêmes traits qu'une conversation. */
internal fun conversationAgent(messages: List<MessageAgent>): Conversation? {
    val dernier = messages.lastOrNull() ?: return null
    return Conversation(
        threadId = AgentFinday.FIL,
        addresses = listOf(NOM_AGENT),
        title = NOM_AGENT,
        contactId = null,
        photoUri = null,
        snippet = dernier.texte.lineSequence().first(),
        date = dernier.date,
        unread = messages.count { !it.lu },
        messageCount = messages.size,
        pinned = false,
        archived = false,
        spam = false,
        category = Category.PERSONAL,
        isUnknown = false,
        hasError = false,
        hasAttachment = false,
        draft = null,
    )
}

/**
 * Messages officiels de Finday. Comme ceux d'un opérateur, on ne peut pas y
 * répondre : pas de champ de saisie, une mention le dit à sa place.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentScreen() {
    val context = LocalContext.current
    val agent = context.app.agent
    val nav = LocalNavigator.current
    val messages by remember { agent.visibles }.collectAsStateWithLifecycle(agent.messages.value)
    val liste = rememberLazyListState()

    // Ouvrir la conversation vaut lecture, comme pour un SMS.
    LaunchedEffect(messages.size) {
        agent.marquerLus()
        if (messages.isNotEmpty()) liste.scrollToItem(messages.lastIndex)
    }

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
                navigationIcon = {
                    IconButton(onClick = { nav.back() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back))
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(name = NOM_AGENT, key = NOM_AGENT, size = 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(NOM_AGENT, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    Icons.Outlined.Verified,
                                    contentDescription = stringResource(R.string.agent_official),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Text(
                                stringResource(R.string.agent_subtitle),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Outlined.Info, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.agent_no_reply),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    ) { padding ->
        SheetBox(Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                state = liste,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(messages, key = { it.id }) { m ->
                    BulleAgent(
                        m = m,
                        onAction = {
                            when (m.action) {
                                ActionAgent.MISE_A_JOUR -> nav.settings(SettingsSections.ABOUT)
                                ActionAgent.NOUVEAUTES -> nav.settings(SettingsSections.CHANGELOG)
                                ActionAgent.LIEN -> m.lien?.let { lien ->
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(lien))) }
                                }
                                ActionAgent.AUCUNE -> Unit
                            }
                        },
                        modifier = Modifier.animateItem().revealOnScroll(),
                    )
                }
            }
        }
    }
}

@Composable
private fun BulleAgent(m: MessageAgent, onAction: () -> Unit, modifier: Modifier = Modifier) {
    val couleurs = FindayTheme.colors
    // On ne répond pas à l'agent : ses messages prennent toute la largeur, en carte
    // encadrée, comme les messages de service des opérateurs (MessageItem, asCard).
    val forme = RoundedCornerShape(14.dp)
    Column(modifier.fillMaxWidth()) {
        Surface(
            color = couleurs.serviceCard,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = forme,
            border = androidx.compose.foundation.BorderStroke(0.8.dp, couleurs.serviceCardBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text(m.texte, style = MaterialTheme.typography.bodyLarge)
                val (libelle, icone) = when (m.action) {
                    ActionAgent.MISE_A_JOUR -> stringResource(R.string.agent_action_update) to Icons.Outlined.SystemUpdate
                    ActionAgent.NOUVEAUTES -> stringResource(R.string.agent_action_changelog) to Icons.Outlined.NewReleases
                    ActionAgent.LIEN -> stringResource(R.string.agent_action_link) to Icons.AutoMirrored.Outlined.OpenInNew
                    ActionAgent.AUCUNE -> null to null
                }
                if (libelle != null && icone != null) {
                    TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)) {
                        Icon(icone, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(libelle)
                    }
                }
                // Heure dans la carte, comme pour un message d'opérateur.
                Text(
                    Dates.short(m.date, yesterday = stringResource(R.string.common_yesterday)),
                    style = MaterialTheme.typography.labelSmall,
                    color = couleurs.bubbleMeta,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}
