package com.olzhasstik.madplus.hub.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TrackCatalogTest {
    @Test
    fun onlyNurembergReverseIsListedAsAPlaceholder() {
        val reverseTracks = madcarTracks.filter { it.id.endsWith("-reverse") }
        val nurembergReverse = assertNotNull(findTrack("nuremberg-reverse"))

        assertEquals(listOf("nuremberg-reverse"), reverseTracks.map { it.id })
        assertEquals("Nuremberg Reverse", nurembergReverse.name)
        assertEquals(true, nurembergReverse.isPlaceholder)
        assertNull(findTrack("monza-reverse"))
    }
}
