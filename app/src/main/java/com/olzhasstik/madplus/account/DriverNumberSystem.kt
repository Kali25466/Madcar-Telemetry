package com.olzhasstik.madplus.account

data class LeaderboardDriver(
    val position: Int,
    val driverNumber: Int,
    val playerName: String,
    val lapTimeMillis: Long?,
    val deltaMillis: Long?,
)

object DriverNumberSystem {
    const val MIN_NUMBER = 1
    const val MAX_NUMBER = 99

    fun validate(number: Int) {
        require(number in MIN_NUMBER..MAX_NUMBER) {
            "Driver number must be between $MIN_NUMBER and $MAX_NUMBER"
        }
    }

    fun badge(number: Int): String {
        validate(number)
        return "#$number"
    }

    fun sortLeaderboard(entries: List<LeaderboardDriver>): List<LeaderboardDriver> =
        entries.sortedWith(compareBy<LeaderboardDriver> { it.position }.thenBy { it.driverNumber })

    fun format(entry: LeaderboardDriver): String =
        "${badge(entry.driverNumber)} | ${entry.playerName} | " +
            "${formatMillis(entry.lapTimeMillis)} | ${formatDelta(entry.deltaMillis)}"

    private fun formatMillis(value: Long?): String {
        if (value == null) return "--:--.---"
        val minutes = value / 60_000
        val seconds = (value % 60_000) / 1_000
        val millis = value % 1_000
        return "%d:%02d.%03d".format(minutes, seconds, millis)
    }

    private fun formatDelta(value: Long?): String {
        if (value == null) return "--"
        val sign = if (value >= 0) "+" else "-"
        val absolute = kotlin.math.abs(value)
        return "$sign${absolute / 1_000}.${(absolute % 1_000).toString().padStart(3, '0')}"
    }
}
