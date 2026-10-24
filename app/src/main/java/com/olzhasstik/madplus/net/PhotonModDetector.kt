package com.olzhasstik.madplus.net

/**
 * Oyunun mod editoru odaya girdikten ~9 sn sonra Photon oyuncu ozelligi olarak
 * "modD" anahtarini (fizik JSON'u) sunucuya yollar. Giden UDP verisinde bu anahtari
 * gormek, oyuncunun modlu arabayla yarisdigi anlamina gelir.
 */
object PhotonModDetector {
    // Photon string anahtar: 0x07 (type string) + 0x04 (len) + "modD"
    private val MARKER = byteArrayOf(0x07, 0x04, 0x6d, 0x6f, 0x64, 0x44)

    @Volatile private var joined = false
    @Volatile private var modded = false

    /** Mod ilk kez algilandiginda cagrilir (UDP is parcaciginda). */
    @Volatile var onDetected: (() -> Unit)? = null

    /** Giden JoinGame goruldu: yeni oda, mod durumu sifirlanir. */
    fun onJoin() {
        joined = true
        modded = false
    }

    /** Giden UDP govdesini tara (parcalanmis paketlerde de isaret ilk parcada yer alir). */
    fun scanOutbound(data: ByteArray, offset: Int, length: Int) {
        if (!joined || modded) return
        val end = offset + length - MARKER.size
        var i = offset
        while (i <= end) {
            if (data[i] == MARKER[0] && data[i + 1] == MARKER[1] && data[i + 2] == MARKER[2] &&
                data[i + 3] == MARKER[3] && data[i + 4] == MARKER[4] && data[i + 5] == MARKER[5]
            ) {
                modded = true
                onDetected?.invoke()
                return
            }
            i++
        }
    }

    /** true = modlu, false = orijinal, null = oda girisi gorulmedi (bilinmiyor). */
    fun status(): Boolean? = if (joined) modded else null
}
