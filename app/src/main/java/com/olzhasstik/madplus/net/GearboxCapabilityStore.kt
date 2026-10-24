package com.olzhasstik.madplus.net

import android.content.Context
import android.content.SharedPreferences
import com.olzhasstik.madplus.hub.data.CarCatalog

class GearboxCapabilityStore private constructor(context: Context) {
    companion object {
        @Volatile private var instance: GearboxCapabilityStore? = null

        fun get(context: Context): GearboxCapabilityStore =
            instance ?: synchronized(this) {
                instance ?: GearboxCapabilityStore(context.applicationContext)
                    .also { instance = it }
            }
    }

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences("madplus_gearbox_capabilities", Context.MODE_PRIVATE)

    fun maximumGearForCar(carId: Int?): Int {
        val defaultLimit = when (CarCatalog.find(carId)?.carClass) {
            CarCatalog.CarClass.F1_1991 -> 5
            else -> 6
        }
        return carId?.let { prefs.getInt(key(it), defaultLimit).coerceIn(1, defaultLimit) }
            ?: defaultLimit
    }

    @Synchronized
    fun recordUnsupportedGear(carId: Int?, actualGear: Int) {
        if (carId == null || actualGear !in 1..6) return
        val currentLimit = maximumGearForCar(carId)
        if (actualGear < currentLimit) {
            prefs.edit().putInt(key(carId), actualGear).apply()
        }
    }

    private fun key(carId: Int) = "maximum-raw-gear:$carId"
}
