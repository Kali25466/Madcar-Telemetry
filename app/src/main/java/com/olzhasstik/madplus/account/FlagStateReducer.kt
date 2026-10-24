package com.olzhasstik.madplus.account

object FlagStateReducer {
    fun canTransition(from: FlagState, to: FlagState): Boolean =
        to == FlagState.RED ||
            (from == FlagState.NONE && to == FlagState.DEPLOYED) ||
            (from == FlagState.DEPLOYED && to == FlagState.ENDING) ||
            (from == FlagState.ENDING && to == FlagState.CONTROL) ||
            (from == FlagState.CONTROL && to == FlagState.GREEN) ||
            (from == FlagState.DEPLOYED && to == FlagState.CONTROL)

    fun requireTransition(from: FlagState, to: FlagState) {
        require(canTransition(from, to)) {
            "Invalid safety-car transition $from -> $to"
        }
    }
}
