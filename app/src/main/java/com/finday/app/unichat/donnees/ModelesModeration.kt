package com.finday.app.unichat.donnees

import kotlinx.serialization.Serializable

/* Blocage et signalement d'un compte, repris de packages/shared/src/moderation.ts (docs/FINDAY.md §13). */

@Serializable
data class ListeBloques(val bloques: List<CarteProfil>)

/** schemaBlocage (strict) : l'identifiant du compte, rien d'autre. */
@Serializable
data class DemandeBlocage(val id: String)

/** Un message reçu de la personne signalée, joint en clair avec l'accord de qui signale. */
@Serializable
data class MessageSignale(val id: String, val de: String, val texte: String, val le: Long)

/**
 * schemaSignalement (strict). Le motif est toujours envoyé ; les détails
 * vides sont omis (explicitNulls = false dans JsonUniChat).
 */
@Serializable
data class DemandeSignalement(
    val type: String,
    val cible: String,
    val motif: String,
    val messages: List<MessageSignale>,
    val bloquer: Boolean,
    val details: String? = null,
)
