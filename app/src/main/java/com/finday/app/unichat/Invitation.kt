package com.finday.app.unichat

import android.content.Context
import com.finday.app.R
import com.finday.app.core.system.Distribution
import com.finday.app.core.ui.Actions

/**
 * Invitation à rejoindre Finday : ouvre la feuille de partage d'Android.
 * Aucun SMS n'est envoyé automatiquement : la personne n'a peut-être plus de
 * forfait, c'est l'utilisateur qui choisit l'application (messagerie,
 * réseau social, courriel) par laquelle le lien part.
 */
object Invitation {
    /** Fiche du Play Store pour la variante Google Play, APK validé pour la variante directe. */
    val LIEN: String get() = Distribution.lienTelechargement

    fun partager(context: Context) {
        Actions.shareText(context, context.getString(R.string.internet_invite_texte, LIEN))
    }
}
