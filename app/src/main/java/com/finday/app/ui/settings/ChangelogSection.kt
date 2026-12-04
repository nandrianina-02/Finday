package com.finday.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.finday.app.BuildConfig
import com.finday.app.R
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.update.Changelog
import com.finday.app.core.update.ChangelogEntry
import com.finday.app.core.update.ChangelogText

/** Historique des versions (CDC 25) : intégré à l'application, lisible sans réseau. */
@Composable
internal fun ChangelogSection() {
    SectionScaffold(stringResource(R.string.chg_title)) {
        item { NoteText(stringResource(R.string.chg_intro, BuildConfig.VERSION_NAME)) }
        Changelog.entries.forEach { entree ->
            item(key = entree.date) { EntreeHistorique(entree) }
        }
    }
}

/** Une étape : titre, date, puis ses changements. Dans une Column : une ligne de liste n'a qu'un enfant. */
@Composable
private fun EntreeHistorique(entree: ChangelogEntry) {
    val lignes = ChangelogText.lines(stringResource(entree.items))
    Column(Modifier.fillMaxWidth()) {
        SectionHeader(stringResource(entree.title))
        Text(
            ChangelogText.date(entree.date),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(6.dp))
        lignes.forEach { ligne ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 3.dp)) {
                // Puce décorative : TalkBack lit seulement le texte du changement.
                Text(
                    "\u2022",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(16.dp).clearAndSetSemantics { },
                )
                Text(ligne, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(12.dp))
        ListDivider()
    }
}
