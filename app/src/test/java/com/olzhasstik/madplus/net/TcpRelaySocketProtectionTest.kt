package com.olzhasstik.madplus.net

import java.net.Socket
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TcpRelaySocketProtectionTest {
    @Test
    fun bindsSocketBeforeProtectingIt() {
        val socket = Socket()
        try {
            var protectedBoundSocket = false
            prepareTcpRelaySocket(socket, { candidate ->
                protectedBoundSocket = candidate.isBound && candidate.localPort > 0
                true
            }, "127.0.0.1:443")

            assertTrue(protectedBoundSocket)
        } finally {
            socket.close()
        }
    }

    @Test
    fun rejectsSocketProtectionFailure() {
        val socket = Socket()
        try {
            assertFailsWith<RelayProtectionException> {
                prepareTcpRelaySocket(socket, { false }, "127.0.0.1:443")
            }
        } finally {
            socket.close()
        }
    }
}
