package com.finday.app.appels

import kotlinx.serialization.Serializable

/** Un serveur STUN ou TURN, tel que la route GET /api/appels/ice le donne. */
@Serializable
data class ServeurIce(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null,
)

@Serializable
data class ReponseIce(val iceServers: List<ServeurIce> = emptyList(), val expireLe: Long? = null)

/**
 * Repli quand la route échoue ou ne renvoie rien : STUN seul. Sans TURN, les
 * appels entre deux abonnés mobiles derrière un NAT d'opérateur échoueront
 * souvent (étude, section 4), mais un appel sur Wi-Fi reste possible.
 */
val SERVEURS_ICE_REPLI = listOf(ServeurIce(listOf("stun:stun.cloudflare.com:3478")))

/** Ne garde que les serveurs utilisables ; sans aucun, le repli prend le relais. */
fun serveursUtilisables(reponse: ReponseIce?): List<ServeurIce> =
    reponse?.iceServers?.filter { s -> s.urls.isNotEmpty() && s.urls.all { it.isNotBlank() } }.orEmpty().ifEmpty { SERVEURS_ICE_REPLI }

/**
 * Réglages Opus pour réseau faible (étude, section 6) ajoutés à la ligne
 * fmtp d'Opus : correction d'erreurs intégrée, silence quasi sans trafic,
 * débit plafonné, mono. Le SDP reste intact s'il n'y a pas d'Opus.
 */
fun reglerOpus(sdp: String): String {
    val saut = if (sdp.contains("\r\n")) "\r\n" else "\n"
    val lignes = sdp.split(saut)
    val charge = lignes.firstNotNullOfOrNull { Regex("""^a=rtpmap:(\d+) opus/48000/2""").find(it)?.groupValues?.get(1) } ?: return sdp
    val prefixe = "a=fmtp:$charge "
    val voulus = linkedMapOf("useinbandfec" to "1", "usedtx" to "1", "maxaveragebitrate" to "24000", "stereo" to "0")
    return lignes.joinToString(saut) { ligne ->
        if (!ligne.startsWith(prefixe)) return@joinToString ligne
        val existants = ligne.removePrefix(prefixe).split(";").filter { it.isNotBlank() }
        val cles = existants.map { it.substringBefore("=") }.toSet()
        val ajouts = voulus.filterKeys { it !in cles }.map { "${it.key}=${it.value}" }
        prefixe + (existants + ajouts).joinToString(";")
    }
}
