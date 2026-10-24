package com.olzhasstik.madplus.hub.data

import java.security.MessageDigest

/**
 * Surus oturumu icin kisa kod (ornek: 7K2Q-M4XA). Popup'larda gosterilir; moderatorler bu kodla
 * oturumdaki turlari/cizgileri sorgular. Sunucudaki SessionCode ile ayni sonucu vermeli.
 */
object SessionCode {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    fun forSession(sessionId: Long): String = encode("madplus-session:$sessionId")

    /** Oda/yaris bazli kod: ayni yarisin tum suruculeri ayni kodu gorur. */
    fun forRace(raceId: String): String = encode("madplus-race:$raceId")

    private fun encode(seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(seed.toByteArray(Charsets.UTF_8))
        var bits = 0L
        for (i in 0 until 5) bits = (bits shl 8) or (digest[i].toLong() and 0xFF)
        val chars = CharArray(8) { ALPHABET[((bits shr (35 - 5 * it)) and 31).toInt()] }
        return String(chars, 0, 4) + "-" + String(chars, 4, 4)
    }
}
