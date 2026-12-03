package com.finday.app.data.contacts

/**
 * Fiche en attente pour l'éditeur de contact, transmise en mémoire plutôt
 * que par l'adresse de navigation (un QR code lu peut porter plusieurs
 * numéros, e-mails et une adresse). L'éditeur la prend une seule fois.
 */
object PendingContact {
    @Volatile
    private var brouillon: ContactDraft? = null

    fun put(draft: ContactDraft) {
        brouillon = draft
    }

    fun take(): ContactDraft? = brouillon.also { brouillon = null }
}
