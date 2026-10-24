package com.olzhasstik.madplus.hub.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File







class ProfileAppearanceStore(context: Context) {

    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("madplus_profile_appearance", Context.MODE_PRIVATE)
    private val avatarFile = File(app.filesDir, "profile_avatar.jpg")

    fun customName(): String? = prefs.getString(KEY_NAME, null)?.takeIf { it.isNotBlank() }

    fun setCustomName(name: String?) {
        val clean = name?.trim()?.take(MAX_NAME)
        prefs.edit().apply {
            if (clean.isNullOrBlank()) remove(KEY_NAME) else putString(KEY_NAME, clean)
        }.apply()
    }

    fun customAvatar(): File? = avatarFile.takeIf { it.exists() && it.length() > 0 }

    
    fun avatarVersion(): Long = prefs.getLong(KEY_AVATAR_VERSION, 0L)

    
    fun saveAvatar(uri: Uri): Boolean = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= AVATAR_PX && bounds.outHeight / (sample * 2) >= AVATAR_PX) sample *= 2
        val decoded = app.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return false

        val side = minOf(decoded.width, decoded.height)
        val square = Bitmap.createBitmap(decoded, (decoded.width - side) / 2, (decoded.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(square, AVATAR_PX, AVATAR_PX, true)
        avatarFile.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        prefs.edit().putLong(KEY_AVATAR_VERSION, System.currentTimeMillis()).apply()
        true
    }.getOrDefault(false)

    fun resetToDiscord() {
        prefs.edit().clear().putLong(KEY_AVATAR_VERSION, System.currentTimeMillis()).apply()
        avatarFile.delete()
    }

    private companion object {
        const val KEY_NAME = "custom_name"
        const val KEY_AVATAR_VERSION = "avatar_version"
        const val AVATAR_PX = 256
        const val MAX_NAME = 32
    }
}
