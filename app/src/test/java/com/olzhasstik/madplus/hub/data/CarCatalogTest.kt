package com.olzhasstik.madplus.hub.data

import kotlin.test.Test
import kotlin.test.assertEquals

class CarCatalogTest {
    @Test
    fun displayRpmAppliesTheUniversalThreeTimesMultiplier() {
        assertEquals(22_527, CarCatalog.displayRpm(7_509))
        assertEquals(0, CarCatalog.displayRpm(-100))
    }

    @Test
    fun redlineAndRpmUseTheSameFixedScaleForEveryCar() {
        assertEquals(22_527, CarCatalog.displayRedline(7_509))
        assertEquals(30_000, CarCatalog.displayRpm(10_000))
        assertEquals(30_000, CarCatalog.displayRedline(10_000))
    }
}
