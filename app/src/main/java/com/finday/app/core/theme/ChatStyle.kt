package com.finday.app.core.theme

/**
 * Fond de l'espace de discussion. [illustration] : dessin plus élaboré, proposé
 * en vignettes plutôt qu'en puce. [motif] : dessin dont l'intensité se règle
 * (« Léger » ou « Moyen »). Tous sont dessinés par l'application, à la teinte
 * des bulles : aucune image embarquée (CDC 19), et ils suivent le thème sombre.
 */
enum class ChatBackground(val key: String, val illustration: Boolean = false, val motif: Boolean = false) {
    UNI("uni"),
    TEINTE("teinte"),
    DEGRADE("degrade"),
    POINTS("points", motif = true),
    LIGNES("lignes", motif = true),
    PHOTO("photo"),
    VAGUES("vagues", illustration = true, motif = true),
    COLLINES("collines", illustration = true, motif = true),
    ONDES("ondes", illustration = true, motif = true),
    CARREAUX("carreaux", illustration = true, motif = true),
    ETOILES("etoiles", illustration = true, motif = true),
    LOSANGES("losanges", illustration = true, motif = true),
    ;

    companion object {
        // Une clé inconnue (style écrit par une version plus récente) retombe sur le fond uni.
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
    /** Flou de la photo de fond, en dp : une photo chargée de détails gêne moins la lecture. */
    val blur: Float = 0f,
) {
    // Les deux premiers champs gardent la place du premier format enregistré ; les nouveaux s'ajoutent à la fin.
    fun encode(): String = listOf(
        bubble?.key.orEmpty(), background.key, received?.key.orEmpty(), photo,
        dim.toString(), if (strongPattern) "1" else "0", textScale?.toString().orEmpty(), blur.toString(),
    ).joinToString("|")

    companion object {
        const val DIM_DEFAULT = 0.4f
        val DIM_RANGE = 0.2f..0.8f
        val TEXT_RANGE = 0.8f..1.8f
        val BLUR_RANGE = 0f..24f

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
                blur = p.getOrNull(7)?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(BLUR_RANGE) ?: 0f,
            )
        }
    }
}
