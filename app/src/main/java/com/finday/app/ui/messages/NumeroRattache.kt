package com.finday.app.ui.messages

import com.finday.app.core.util.PhoneNumbers

/**
 * Parmi les numéros d'un même compte, celui qui porte la conversation : le fil SMS le
 * plus récent ([dateSmsParCle] : clé du numéro vers la date de son dernier SMS). Sans
 * aucun fil SMS, le premier numéro dans l'ordre, pour que le choix reste stable.
 */
internal fun numeroRattache(numeros: List<String>, dateSmsParCle: Map<String, Long>): String {
    val tries = numeros.sorted()
    return tries.maxByOrNull { dateSmsParCle[PhoneNumbers.key(it)] ?: Long.MIN_VALUE } ?: tries.first()
}

