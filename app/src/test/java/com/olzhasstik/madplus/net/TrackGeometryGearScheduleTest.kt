package com.olzhasstik.madplus.net

import com.olzhasstik.madplus.hub.data.CarCatalog
import com.olzhasstik.madplus.hub.telemetry.TrackGeometryGearSchedule
import com.olzhasstik.madplus.hub.telemetry.trackTimingRefs
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TrackGeometryGearScheduleTest {
    @Test
    fun createsValidSchedulesForEveryMappedTrackAndBothFormulaClasses() {
        assertTrue(trackTimingRefs.isNotEmpty())
        for (trackId in trackTimingRefs.keys) {
            for (carClass in listOf(
                    CarCatalog.CarClass.F1_1991,
                    CarCatalog.CarClass.F1_2004,
                )
            ) {
                for (fraction in listOf(0f, 0.25f, 0.5f, 0.75f, 0.999f)) {
                    val gear = TrackGeometryGearSchedule.preferredGear(
                        trackId,
                        fraction,
                        carClass,
                    )
                    assertNotNull(gear, "$trackId at $fraction for $carClass")
                    val maximumGear =
                        if (carClass == CarCatalog.CarClass.F1_1991) 5 else 6
                    assertTrue(gear >= 0 && gear <= maximumGear)
                }
            }
        }
    }
}
