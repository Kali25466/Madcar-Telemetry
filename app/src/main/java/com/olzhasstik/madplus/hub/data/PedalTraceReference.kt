package com.olzhasstik.madplus.hub.data

fun bestPedalTraceAtOrSlowerThanRecord(
    traces: List<LapTrace>,
    trackId: String,
    carClass: CarCatalog.CarClass,
    worldRecordMs: Long,
): LapTrace? {
    if (worldRecordMs <= 0L) return null
    return traces.asSequence()
        .filter { it.trackId == trackId && it.lapTimeMs >= worldRecordMs }
        .filter { CarCatalog.find(it.carId)?.carClass == carClass }
        .minByOrNull { it.lapTimeMs }
}
