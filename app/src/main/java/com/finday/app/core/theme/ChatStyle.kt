package com.finday.app.core.theme

/** Fond de l'espace de discussion. */
enum class ChatBackground(val key: String) {
    UNI("uni"), TEINTE("teinte"), DEGRADE("degrade"), POINTS("points"), LIGNES("lignes");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: UNI
    }
}

/**
 * Personnalisation d'une discussion (CDC 14.3) : couleur des bulles envoyées et
 * fond. [bubble] nul = couleur d'accent de l'application.
 */
data class ChatStyle(
    val bubble: Accent? = null,
    val background: ChatBackground = ChatBackground.UNI,
) {
    fun encode(): String = "${bubble?.key.orEmpty()}|${background.key}"

    companion object {
        fun decode(value: String?): ChatStyle {
            val parts = value?.split('|') ?: return ChatStyle()
            return ChatStyle(
                bubble = Accent.entries.firstOrNull { it.key == parts.getOrNull(0) },
                background = ChatBackground.of(parts.getOrNull(1)),
            )
        }
    }
}
