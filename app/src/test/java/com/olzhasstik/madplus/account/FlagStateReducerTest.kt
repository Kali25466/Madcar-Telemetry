package com.olzhasstik.madplus.account

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FlagStateReducerTest {
    @Test
    fun acceptsTheProductionSafetyCarSequence() {
        assertTrue(FlagStateReducer.canTransition(FlagState.NONE, FlagState.DEPLOYED))
        assertTrue(FlagStateReducer.canTransition(FlagState.DEPLOYED, FlagState.ENDING))
        assertTrue(FlagStateReducer.canTransition(FlagState.ENDING, FlagState.CONTROL))
        assertTrue(FlagStateReducer.canTransition(FlagState.CONTROL, FlagState.GREEN))
    }

    @Test
    fun rejectsSkippingBackToNormalState() {
        assertFalse(FlagStateReducer.canTransition(FlagState.GREEN, FlagState.DEPLOYED))
        assertFalse(FlagStateReducer.canTransition(FlagState.RED, FlagState.GREEN))
        assertFalse(FlagStateReducer.canTransition(FlagState.NONE, FlagState.GREEN))
    }

    @Test
    fun redFlagCanInterruptAnyState() {
        FlagState.values()
            .filterNot { it == FlagState.RED }
            .forEach { assertTrue(FlagStateReducer.canTransition(it, FlagState.RED)) }
    }
}
