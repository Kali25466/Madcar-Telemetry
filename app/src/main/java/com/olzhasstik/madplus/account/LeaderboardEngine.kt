package com.olzhasstik.madplus.account

data class DriverTelemetryFrame(
    val accountId: String,
    val driverNumber: Int,
    val name: String,
    val lapNumber: Int,
    val trackProgress: Float,
    val speedKph: Float,
    val lapTimeMillis: Long?,
    val timestamp: Long,
)

data class DriverLeaderboardEntry(
    val position: Int,
    val driverNumber: Int,
    val name: String,
    val lapNumber: Int,
    val trackProgress: Float,
    val gapToLeaderMillis: Long,
    val timestamp: Long,
)

object LeaderboardEngine {
    fun calculate(frames: Collection<DriverTelemetryFrame>): List<DriverLeaderboardEntry> {
        val ordered = frames.sortedWith(
            compareByDescending<DriverTelemetryFrame> { it.lapNumber }
                .thenByDescending { it.trackProgress.coerceIn(0f, 1f) }
                .thenBy { it.driverNumber },
        )
        val leader = ordered.firstOrNull()
        return ordered.mapIndexed { index, frame ->
            val gap = if (leader == null || frame == leader) 0L else
                (((leader.lapNumber - frame.lapNumber) * 60_000L) +
                    ((frame.trackProgress - leader.trackProgress) * 60_000L))
                    .coerceAtLeast(0f).toLong()
            DriverLeaderboardEntry(
                index + 1,
                frame.driverNumber,
                frame.name,
                frame.lapNumber,
                frame.trackProgress,
                gap,
                frame.timestamp,
            )
        }
    }
}
