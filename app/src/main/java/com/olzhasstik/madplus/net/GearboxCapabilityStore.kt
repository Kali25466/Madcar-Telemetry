package com.olzhasstik.madplus.net

import com.olzhasstik.madplus.hub.data.CarCatalog

object GearboxCapabilityStore {
    fun maximumGearForCar(carId: Int?): Int =
        if (CarCatalog.find(carId)?.carClass == CarCatalog.CarClass.F1_1991) 5 else 6
}
