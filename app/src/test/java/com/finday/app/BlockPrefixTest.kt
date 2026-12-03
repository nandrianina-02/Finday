package com.finday.app

import com.finday.app.data.block.BlockRepository
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockPrefixTest {
    @Test
    fun prefixeInternational() {
        assertTrue(BlockRepository.matchesPrefix("+2250102030405", "+225"))
        assertTrue(BlockRepository.matchesPrefix("002250102030405", "+225"))
        assertFalse(BlockRepository.matchesPrefix("+261341234567", "+225"))
    }

    @Test
    fun ecrituresNationaleEtInternationale() {
        // « 034 » bloque aussi les numéros écrits en +261 34…
        assertTrue(BlockRepository.matchesPrefix("+261 34 12 345 67", "034"))
        assertTrue(BlockRepository.matchesPrefix("0341234567", "+26134"))
        assertFalse(BlockRepository.matchesPrefix("0331234567", "034"))
    }

    @Test
    fun prefixeVide() {
        assertFalse(BlockRepository.matchesPrefix("0341234567", ""))
        assertFalse(BlockRepository.matchesPrefix("0341234567", "abc"))
    }
}
