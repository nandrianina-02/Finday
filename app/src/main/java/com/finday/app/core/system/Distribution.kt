package com.finday.app.core.system

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.finday.app.BuildConfig
import com.finday.app.core.ui.Actions

/**
 * Où l'on se procure Finday, selon la variante construite. La version Google
 * Play ne doit jamais renvoyer vers un APK à installer hors du magasin : la
 * règle de Google Play sur les applications qui se mettent à jour elles-mêmes
 * l'interdit, et un correspondant qui installerait l'APK ne recevrait plus les
 * mises à jour du Play Store. [BuildConfig.MISE_A_JOUR_INTEGREE] distingue les
 * deux variantes (vrai pour « direct », faux pour « play »).
 */
object Distribution {

    /** Identifiant publié sur Google Play ; la version de test (.test) n'y est pas. */
    private const val IDENTIFIANT_PLAY = "com.finday.app"

    /** Fiche du Play Store, lisible aussi dans un navigateur. */
    const val FICHE_PLAY = "https://play.google.com/store/apps/details?id=$IDENTIFIANT_PLAY"

    /** Dernière version validée de la variante « direct ». */
    private const val APK_DIRECT = "https://github.com/nandrianina-02/Finday/releases/download/stable/finday.apk"

    /** Politique de confidentialité publiée (docs/ du dépôt, GitHub Pages). */
    const val POLITIQUE = "https://nandrianina-02.github.io/Finday/politique-de-confidentialite.html"

    /** Vrai pour la variante distribuée par Google Play. */
    val viaPlay: Boolean get() = !BuildConfig.MISE_A_JOUR_INTEGREE

    /** Lien d'installation à partager avec une autre personne. */
    val lienTelechargement: String get() = if (viaPlay) FICHE_PLAY else APK_DIRECT

    /**
     * Ouvre la fiche de Finday dans l'application Play Store, ou dans le
     * navigateur si le Play Store est absent ou désactivé.
     */
    fun ouvrirFichePlay(context: Context) {
        val magasin = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$IDENTIFIANT_PLAY"))
            .setPackage("com.android.vending")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(magasin)
        } catch (_: ActivityNotFoundException) {
            Actions.openUrl(context, FICHE_PLAY)
        }
    }
}
