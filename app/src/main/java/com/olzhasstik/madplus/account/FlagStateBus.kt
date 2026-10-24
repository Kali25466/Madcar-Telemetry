package com.olzhasstik.madplus.account

object FlagStateBus {
    private val listeners = LinkedHashSet<(FlagState) -> Unit>()
    private var current = FlagState.NONE

    @Synchronized
    fun current(): FlagState = current

    fun subscribe(listener: (FlagState) -> Unit) {
        val value: FlagState
        synchronized(this) {
            listeners += listener
            value = current
        }
        listener(value)
    }

    @Synchronized
    fun unsubscribe(listener: (FlagState) -> Unit) {
        listeners -= listener
    }

    fun publish(state: FlagState) {
        val snapshot: List<(FlagState) -> Unit>
        synchronized(this) {
            current = state
            snapshot = listeners.toList()
        }
        snapshot.forEach { it(state) }
    }
}
