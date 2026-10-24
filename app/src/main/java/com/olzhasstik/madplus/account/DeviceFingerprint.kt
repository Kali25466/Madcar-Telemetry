package com.olzhasstik.madplus.account

import android.content.Context
import android.provider.Settings
import java.security.MessageDigest

class DeviceFingerprint(private val context: Context) {
    private val prefs by lazy {
        context.getSharedPreferences("madcar_account_security", Context.MODE_PRIVATE)
    }

    fun value(): String {
        prefs.getString("device_fingerprint", null)?.let { return it }
        val androidId = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID,
        ).orEmpty()
        val input = "${context.packageName}:$androidId"
        return MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .also { prefs.edit().putString("device_fingerprint", it).apply() }
    }
}
