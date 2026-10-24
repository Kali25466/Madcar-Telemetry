package com.olzhasstik.madplus.account

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class FlagStateMachineTest {
    @Test
    fun followsConfiguredSafetyCarFlowWithoutVsc() {
        val machine = FlagStateMachine(CoroutineScope(Dispatchers.Unconfined))
        machine.deploy()
        machine.ending()
        machine.control()
        machine.green()
        assertEquals(FlagState.GREEN, machine.state.value)
        assertEquals("prepare_to_resume_racing.png", FlagState.CONTROL.asset().fileName)
    }

    @Test
    fun rejectsInvalidTransitions() {
        val machine = FlagStateMachine(CoroutineScope(Dispatchers.Unconfined))
        assertFailsWith<IllegalArgumentException> { machine.control() }
    }

    @Test
    fun mapsRedFlagToAsset() {
        assertEquals("red_flag.png", FlagState.RED.asset().fileName)
    }
}
