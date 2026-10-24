package com.olzhasstik.madplus.account


object ChatHazardBus {
    private val listeners = LinkedHashSet<(FlagState) -> Unit>()

    @Synchronized
    fun subscribe(listener: (FlagState) -> Unit) {
        listeners += listener
    }

    @Synchronized
    fun unsubscribe(listener: (FlagState) -> Unit) {
        listeners -= listener
    }

    fun publish(state: FlagState) {
        val snapshot: List<(FlagState) -> Unit>
        synchronized(this) { snapshot = listeners.toList() }
        snapshot.forEach { it(state) }
    }
}
