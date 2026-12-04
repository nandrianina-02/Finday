package com.finday.app.core.theme

/** Fond de l'espace de discussion. */
enum class ChatBackground(val key: String) {
    UNI("uni"), TEINTE("teinte"), DEGRADE("degrade"), POINTS("points"), LIGNES("lignes"), PHOTO("photo");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: UNI
    }
}

/**
 * Personnalisation d'une discussion (CDC 14.3). [bubble] nul = couleur
 * d'accent de l'application ; [received] nul = bulles reçues neutres ;
 * [textScale] nul = taille commune réglée en pinçant l'écran.
 */
data class ChatStyle(
    val bubble: Accent? = null,
    val background: ChatBackground = ChatBackground.UNI,
    val received: Accent? = null,
    /** Nom du fichier de la photo de fond, dans le dossier privé de Finday. */
    val photo: String = "",
    /** Voile posé sur la photo pour garder le texte lisible. */
    val dim: Float = DIM_DEFAULT,
    val strongPattern: Boolean = false,
    val textScale: Float? = null,
) {
    // Les deux premiers champs gardent la place du premier format enregistré.
    fun encode(): String = listOf(
        bubble?.key.orEmpty(), background.key, received?.key.orEmpty(), photo,
        dim.toString(), if (strongPattern) "1" else "0", textScale?.toString().orEmpty(),
    ).joinToString("|")

    companion object {
        const val DIM_DEFAULT = 0.4f
        val DIM_RANGE = 0.2f..0.8f
        val TEXT_RANGE = 0.8f..1.8f

        private fun accent(key: String?) = Accent.entries.firstOrNull { it.key == key }

        fun decode(value: String?): ChatStyle {
            val p = value?.split('|') ?: return ChatStyle()
            return ChatStyle(
                bubble = accent(p.getOrNull(0)),
                background = ChatBackground.of(p.getOrNull(1)),
                received = accent(p.getOrNull(2)),
                photo = p.getOrNull(3).orEmpty(),
                dim = p.getOrNull(4)?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(DIM_RANGE) ?: DIM_DEFAULT,
                strongPattern = p.getOrNull(5) == "1",
                textScale = p.getOrNull(6)?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(TEXT_RANGE),
            )
        }
    }
}
