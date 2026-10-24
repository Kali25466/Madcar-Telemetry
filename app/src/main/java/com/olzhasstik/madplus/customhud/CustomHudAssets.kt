package com.olzhasstik.madplus.customhud

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import kotlin.math.max

/**
 * Custom images and fonts a user imports into a HUD.
 *
 * Everything that enters the app here is validated and normalised: images are decoded and
 * re-encoded as plain PNG (so no trailing payload or odd container survives), fonts must have a
 * real TrueType/OpenType header and must load, and file names are content hashes only so a HUD
 * can never point outside its own asset folder.
 */
object CustomHudAssets {
    const val MAX_IMAGE_BYTES = 512 * 1024
    const val MAX_FONT_BYTES = 1024 * 1024
    const val MAX_IMAGE_DIM = 1600
    private const val MAX_STORED_IMAGE_BYTES = 2 * 1024 * 1024
    private const val MAX_DECODE_DIM = 1024

    const val DEFAULT_FONT = "builtin:edgar"

    data class BuiltinFont(val ref: String, val label: String, val path: String)

    val builtinFonts = listOf(
        BuiltinFont("builtin:edgar", "Edgar Extended", "fonts/OPTIEdgarBold-Extended.ttf"),
        BuiltinFont("builtin:archivo-black", "Archivo Black", "fonts/Archivo-SemiExpanded-Black.ttf"),
        BuiltinFont("builtin:archivo-bold", "Archivo Bold", "fonts/Archivo-SemiExpanded-Bold.ttf"),
        BuiltinFont("builtin:archivo-medium", "Archivo Medium", "fonts/Archivo-SemiExpanded-Medium.ttf"),
        BuiltinFont("builtin:formula1", "Formula1", "fonts/Formula1-Regular.ttf"),
        BuiltinFont("builtin:benton", "Benton Sans", "fonts/Benton_Sans_Medium.otf"),
        BuiltinFont("builtin:francker", "Francker Condensed", "fonts/FranckerW1G-CondensedReg.otf"),
    )

    private val CUSTOM_REF = Regex("^[a-f0-9]{16}\\.(png|ttf|otf)$")

    fun sanitizeFontRef(ref: String?): String = when {
        ref == null -> DEFAULT_FONT
        builtinFonts.any { it.ref == ref } -> ref
        CUSTOM_REF.matches(ref) && !ref.endsWith(".png") -> ref
        else -> DEFAULT_FONT
    }

    fun sanitizeImageRef(ref: String?): String? = when {
        ref == null -> null
        ref == DEFAULT_STEERING_IMAGE -> ref
        CUSTOM_REF.matches(ref) && ref.endsWith(".png") -> ref
        else -> null
    }

    fun dir(context: Context): File = File(context.filesDir, "customhud/assets").also { it.mkdirs() }

    fun fileFor(context: Context, ref: String): File? =
        if (CUSTOM_REF.matches(ref)) File(dir(context), ref).takeIf { it.isFile } else null

    fun importImage(context: Context, uri: Uri): Result<String> = runCatching {
        val bytes = readLimited(context, uri, MAX_IMAGE_BYTES)
            ?: error("Image must be 512 KB or smaller")
        importImageBytes(context, bytes).getOrThrow()
    }

    /** Validates and re-encodes image bytes (picked or downloaded); returns the stored file name. */
    fun importImageBytes(context: Context, bytes: ByteArray): Result<String> = runCatching {
        require(bytes.size <= MAX_STORED_IMAGE_BYTES) { "Image is too large" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outMimeType != null) {
            "This file is not a valid image"
        }
        require(bounds.outMimeType in setOf("image/png", "image/jpeg", "image/webp")) {
            "Only PNG, JPG or WebP images are supported"
        }
        require(bounds.outWidth <= 8192 && bounds.outHeight <= 8192) { "Image dimensions are too large" }

        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_IMAGE_DIM) sample *= 2
        var png: ByteArray? = null
        for (attempt in 0 until 4) {
            val bitmap = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: error("Image could not be decoded")
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            val encoded = out.toByteArray()
            if (encoded.size <= MAX_STORED_IMAGE_BYTES) {
                png = encoded
                break
            }
            sample *= 2
        }
        val finalPng = png ?: error("Image is too detailed, use a simpler one")
        val name = hash(finalPng) + ".png"
        File(dir(context), name).writeBytes(finalPng)
        name
    }

    fun importFont(context: Context, uri: Uri): Result<String> = runCatching {
        val bytes = readLimited(context, uri, MAX_FONT_BYTES)
            ?: error("Font must be 1 MB or smaller")
        importFontBytes(context, bytes).getOrThrow()
    }

    /** Validates font bytes (picked or downloaded); returns the stored file name. */
    fun importFontBytes(context: Context, bytes: ByteArray): Result<String> = runCatching {
        require(bytes.size <= MAX_FONT_BYTES) { "Font is too large" }
        require(bytes.size > 12) { "This file is not a font" }
        val magic = String(bytes.copyOfRange(0, 4), Charsets.ISO_8859_1)
        val ext = when {
            magic == "OTTO" -> "otf"
            magic == "true" || magic == "\u0000\u0001\u0000\u0000" -> "ttf"
            else -> error("Only TrueType/OpenType fonts (.ttf, .otf) are supported")
        }
        val name = hash(bytes) + "." + ext
        val target = File(dir(context), name)
        target.writeBytes(bytes)
        val loaded = try {
            Typeface.Builder(target).build()
        } catch (_: Exception) {
            null
        }
        if (loaded == null) {
            target.delete()
            error("This font could not be loaded")
        }
        name
    }

    private fun readLimited(context: Context, uri: Uri, limit: Int): ByteArray? {
        val input = context.contentResolver.openInputStream(uri) ?: error("File could not be opened")
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                if (out.size() > limit) return null
            }
            return out.toByteArray()
        }
    }

    private fun hash(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
            .take(16)

    /** Decodes a stored image, downsampled so a single bitmap never exceeds ~1024 px. */
    fun decodeStored(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_DECODE_DIM) sample *= 2
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        )
    }
}
