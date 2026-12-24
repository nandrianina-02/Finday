package com.finday.app.core.theme

import android.content.Context
import android.os.UserManager
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import com.finday.app.R
import com.finday.app.app
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Couleur des notifications : l'accent choisi dans Apparence (CDC 15), pour que
 * l'icône et le nom de Finday dans le volet suivent le reste de l'application.
 * Seule source de cette couleur : aucune notification ne lit plus le bleu en dur.
 *
 * Appelée hors Compose (récepteurs, workers, service Firebase), donc lecture
 * synchrone des préférences. DataStore garde les réglages en mémoire après la
 * première lecture : l'attente est bornée par [DELAI_MS] pour ce premier accès.
 */
object CouleurNotification {

    private const val DELAI_MS = 300L

    fun argb(context: Context): Int {
        val marque = ContextCompat.getColor(context, R.color.finday_bleu)
        // Avant le premier déverrouillage (réception d'un SMS après redémarrage, CDC 19),
        // les préférences sont illisibles : le bleu de marque sert alors.
        val um = context.getSystemService(UserManager::class.java)
        if (um != null && !um.isUserUnlocked) return marque
        val accent = runCatching {
            runBlocking { withTimeoutOrNull(DELAI_MS) { context.app.prefs.settings.first().accent } }
        }.getOrNull() ?: return marque
        // Le bleu par défaut reste celui de l'icône (#1E6FE8) : Android ajuste lui-même le
        // contraste de cette couleur sur le volet clair ou sombre.
        return if (accent == Accent.BLEU) marque else accent.light.toArgb()
    }
}
