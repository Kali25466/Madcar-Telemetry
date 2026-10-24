package com.olzhasstik.madplus.account

open class PermissionException(message: String) : IllegalStateException(message)

class ActiveLobbyRequiredException :
    PermissionException("An active lobby is required for this FIA action")

object RolePermissions {
    fun requireFiaRole(account: CurrentAccount) {
        if (account.role != AccountRole.FIA && account.role != AccountRole.BOTH) {
            throw PermissionException("FIA role is required")
        }
    }

    fun requireDriverRole(account: CurrentAccount) {
        if (account.role != AccountRole.DRIVER && account.role != AccountRole.BOTH) {
            throw PermissionException("DRIVER role is required")
        }
    }

    fun requireFiaLobbyAction(account: CurrentAccount, hasActiveLobby: Boolean) {
        requireFiaRole(account)
        if (!hasActiveLobby) throw ActiveLobbyRequiredException()
    }

    fun canCreateLobby(account: CurrentAccount): Boolean =
        account.role == AccountRole.FIA || account.role == AccountRole.BOTH

    fun canJoinLobby(account: CurrentAccount): Boolean =
        account.role == AccountRole.DRIVER || account.role == AccountRole.BOTH

    fun canViewTelemetry(account: CurrentAccount): Boolean = canCreateLobby(account)

    fun canDrive(account: CurrentAccount): Boolean = canJoinLobby(account)

    fun canManageSafetyCar(account: CurrentAccount, hasActiveLobby: Boolean): Boolean =
        hasActiveLobby && canCreateLobby(account)
}

class RolePermissionMiddleware {
    fun createLobby(account: CurrentAccount, action: () -> Lobby): Lobby {
        RolePermissions.requireFiaRole(account)
        return action()
    }

    fun joinLobby(account: CurrentAccount, action: () -> Lobby): Lobby {
        RolePermissions.requireDriverRole(account)
        return action()
    }

    fun viewTelemetry(account: CurrentAccount, action: () -> Unit) {
        RolePermissions.requireFiaRole(account)
        action()
    }

    fun deploySafetyCar(account: CurrentAccount, hasActiveLobby: Boolean, action: () -> Unit) {
        RolePermissions.requireFiaLobbyAction(account, hasActiveLobby)
        action()
    }
}
