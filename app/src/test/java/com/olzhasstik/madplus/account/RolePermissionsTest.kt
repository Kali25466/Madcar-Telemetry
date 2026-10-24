package com.olzhasstik.madplus.account

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RolePermissionsTest {
    private val fia = CurrentAccount(
        id = "fia",
        name = "FIA",
        ingameName = "RaceControl",
        role = AccountRole.FIA,
        nationality = "hash",
        number = 1,
    )
    private val driver = fia.copy(id = "driver", role = AccountRole.DRIVER)

    @Test
    fun fiaCanCreateAndViewButCannotDriveOrJoin() {
        assertTrue(RolePermissions.canCreateLobby(fia))
        assertTrue(RolePermissions.canViewTelemetry(fia))
        assertFalse(RolePermissions.canJoinLobby(fia))
        assertFalse(RolePermissions.canDrive(fia))
        assertFailsWith<PermissionException> {
            RolePermissions.requireDriverRole(fia)
        }
    }

    @Test
    fun driverCanJoinAndDriveButCannotControlRace() {
        assertTrue(RolePermissions.canJoinLobby(driver))
        assertTrue(RolePermissions.canDrive(driver))
        assertFalse(RolePermissions.canCreateLobby(driver))
        assertFalse(RolePermissions.canViewTelemetry(driver))
        assertFailsWith<PermissionException> {
            RolePermissions.requireFiaRole(driver)
        }
    }

    @Test
    fun safetyCarRequiresFiaAndActiveLobby() {
        assertFailsWith<ActiveLobbyRequiredException> {
            RolePermissions.requireFiaLobbyAction(fia, false)
        }
        RolePermissions.requireFiaLobbyAction(fia, true)
    }
}
