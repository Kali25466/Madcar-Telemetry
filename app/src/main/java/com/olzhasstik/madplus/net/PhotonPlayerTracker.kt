package com.olzhasstik.madplus.net

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow















class PhotonPlayerTracker {

    companion object {
        



        val shared = PhotonPlayerTracker()
    }

    
    val localCarId: Int?
        get() = localActorNr?.let { _state.value.drivers[it]?.carId }

    data class Driver(
        val actorNr: Int,
        val carId: Int? = null,
        val nick: String? = null,
        val playerId: String? = null,
        val controlMethod: String? = null,
        
        val nickFromShared: Boolean = false,
    ) {
        
        val label: String get() = nick ?: "Driver $actorNr"
        val identified: Boolean get() = nick != null
    }

    data class RoomState(
        val roomCode: String? = null,
        val drivers: Map<Int, Driver> = emptyMap(),
        val results: List<PhotonLobbyParser.RaceEntry> = emptyList(),
    )

    private val _state = MutableStateFlow(RoomState())
    val state: StateFlow<RoomState> = _state.asStateFlow()

    
    @Volatile
    var localActorNr: Int? = null
        private set

    fun onRoomCode(code: String) {
        _state.value = _state.value.copy(roomCode = code)
    }

    



    fun reset(roomCode: String? = null) {
        localActorNr = null
        _state.value = RoomState(roomCode = roomCode)
    }

    fun onSpawn(spawn: PhotonLobbyParser.Spawn, isLocal: Boolean = false) {
        if (isLocal) localActorNr = spawn.actorNr
        
        update(spawn.actorNr) { it.copy(carId = spawn.carId) }
    }

    fun onPlayerProperties(info: PhotonLobbyParser.PlayerInfo) {
        update(info.actorNr) {
            it.copy(
                nick = info.nick ?: it.nick,
                playerId = info.playerId ?: it.playerId,
                controlMethod = info.controlMethod ?: it.controlMethod,
                nickFromShared = if (info.nick != null) false else it.nickFromShared,
            )
        }
    }

    



    fun applyRaceResult(entries: List<PhotonLobbyParser.RaceEntry>) {
        entries.forEach { entry ->
            update(entry.actorNr) {
                if (it.nick == null) it.copy(nick = entry.nick) else it
            }
        }
        _state.value = _state.value.copy(results = entries)
        onRaceResult?.invoke(_state.value)
    }

    



    @Volatile
    var onRaceResult: ((RoomState) -> Unit)? = null

    
    fun exportForSharing(): List<Driver> =
        _state.value.drivers.values.filter { it.nick != null && !it.nickFromShared }

    




    fun mergeShared(shared: List<Driver>) {
        shared.forEach { incoming ->
            update(incoming.actorNr) { current ->
                if (current.nick != null) current
                else current.copy(
                    nick = incoming.nick,
                    playerId = incoming.playerId ?: current.playerId,
                    controlMethod = incoming.controlMethod ?: current.controlMethod,
                    nickFromShared = true,
                )
            }
        }
    }

    private inline fun update(actorNr: Int, transform: (Driver) -> Driver) {
        val current = _state.value
        val existing = current.drivers[actorNr] ?: Driver(actorNr)
        val updated = transform(existing)
        if (updated == existing) return
        _state.value = current.copy(drivers = current.drivers + (actorNr to updated))
    }
}
