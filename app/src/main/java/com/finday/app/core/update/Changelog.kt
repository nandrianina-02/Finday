package com.finday.app.core.update

import androidx.annotation.StringRes
import com.finday.app.R

/**
 * Une étape de l'historique : sa date (AAAA-MM-JJ), son titre et la liste de
 * ses changements, un par ligne dans le texte (voir [ChangelogText.lines]).
 */
data class ChangelogEntry(
    val date: String,
    @StringRes val title: Int,
    @StringRes val items: Int,
)

/**
 * Historique des versions affiché dans « À propos et aide ». Il est intégré à
 * l'application : il s'affiche sans réseau (CDC 17) et suit la langue choisie
 * (CDC 15). Du plus récent au plus ancien ; à chaque changement visible par
 * l'utilisateur, ajouter une entrée en tête et ses textes dans
 * `strings_changelog.xml` (français, anglais et malgache).
 */
object Changelog {
    val entries: List<ChangelogEntry> = listOf(
        ChangelogEntry("2026-12-24", R.string.chg_20261224_title, R.string.chg_20261224_items),
        ChangelogEntry("2026-12-16", R.string.chg_20261216_title, R.string.chg_20261216_items),
        ChangelogEntry("2026-12-14", R.string.chg_20261214_title, R.string.chg_20261214_items),
        ChangelogEntry("2026-12-11", R.string.chg_20261211_title, R.string.chg_20261211_items),
        ChangelogEntry("2026-12-09", R.string.chg_20261209_title, R.string.chg_20261209_items),
        ChangelogEntry("2026-12-08", R.string.chg_20261208_title, R.string.chg_20261208_items),
        ChangelogEntry("2026-12-07", R.string.chg_20261207_title, R.string.chg_20261207_items),
        ChangelogEntry("2026-12-04", R.string.chg_20261204_title, R.string.chg_20261204_items),
        ChangelogEntry("2026-12-03", R.string.chg_20261203_title, R.string.chg_20261203_items),
        ChangelogEntry("2026-12-02", R.string.chg_20261202_title, R.string.chg_20261202_items),
        ChangelogEntry("2026-12-01", R.string.chg_20261201_title, R.string.chg_20261201_items),
    )
}
