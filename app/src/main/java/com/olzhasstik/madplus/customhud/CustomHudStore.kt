package com.olzhasstik.madplus.customhud

import android.content.Context
import com.olzhasstik.madplus.hub.data.MadPlusPrefs
import java.io.File

/**
 * Saved custom HUD layouts (one JSON file each) and which one is active for every category.
 * The HUD category keeps the original preference key so earlier selections survive.
 */
object CustomHudStore {
    /** The layout the HUD editor and the block editor are working on (not persisted). */
    @Volatile var editingId: String? = null

    private val ID_REGEX = Regex("^[A-Za-z0-9_-]{1,40}$")

    private fun prefKey(category: HudCategory): String =
        if (category == HudCategory.HUD) "custom_hud_active_id" else "custom_hud_active_${category.key}"

    private fun dir(context: Context): File =
        File(context.filesDir, "customhud/layouts").also { it.mkdirs() }

    private fun fileFor(context: Context, id: String): File? =
        if (ID_REGEX.matches(id)) File(dir(context), "$id.json") else null

    fun load(context: Context, id: String): HudLayout? {
        val file = fileFor(context, id)?.takeIf { it.isFile } ?: return null
        return try {
            HudLayout.fromJson(file.readText())?.copy(id = id)
        } catch (_: Exception) {
            null
        }
    }

    fun list(context: Context, category: HudCategory? = null): List<HudLayout> =
        dir(context).listFiles { f -> f.isFile && f.extension == "json" }
            ?.sortedByDescending { it.lastModified() }
            ?.mapNotNull { load(context, it.nameWithoutExtension) }
            ?.filter { category == null || it.category == category }
            ?: emptyList()

    fun save(context: Context, layout: HudLayout): Boolean {
        val target = fileFor(context, layout.id) ?: return false
        return try {
            val temp = File(target.parentFile, "${layout.id}.json.tmp")
            temp.writeText(layout.toJson().toString())
            if (target.exists()) target.delete()
            temp.renameTo(target)
        } catch (_: Exception) {
            false
        }
    }

    fun delete(context: Context, id: String) {
        fileFor(context, id)?.delete()
        val editor = MadPlusPrefs.of(context).edit()
        for (category in HudCategory.entries) {
            if (activeId(context, category) == id) editor.remove(prefKey(category))
        }
        editor.apply()
    }

    fun activeId(context: Context, category: HudCategory = HudCategory.HUD): String? =
        MadPlusPrefs.of(context).getString(prefKey(category), null)?.takeIf { ID_REGEX.matches(it) }

    /** Makes [layout] the active one for its own category. */
    fun setActive(context: Context, layout: HudLayout) {
        if (ID_REGEX.matches(layout.id)) {
            MadPlusPrefs.of(context).edit().putString(prefKey(layout.category), layout.id).apply()
        }
    }

    /** Goes back to the built-in overlay for [category]. */
    fun clearActive(context: Context, category: HudCategory) {
        MadPlusPrefs.of(context).edit().remove(prefKey(category)).apply()
    }

    fun loadActive(context: Context, category: HudCategory = HudCategory.HUD): HudLayout? =
        activeId(context, category)?.let { id -> load(context, id)?.takeIf { it.category == category } }

    /** Changes whenever the active layout is saved, so the overlay knows to rebuild. */
    fun activeStamp(context: Context, category: HudCategory = HudCategory.HUD): String? {
        val id = activeId(context, category) ?: return null
        val file = fileFor(context, id)?.takeIf { it.isFile } ?: return null
        return "$id:${file.lastModified()}:${file.length()}"
    }

    /** Removes imported images/fonts that no saved layout uses any more (e.g. unsaved previews). */
    fun collectUnusedAssets(context: Context) {
        val used = HashSet<String>()
        list(context).forEach { used += it.assetRefs() }
        CustomHudAssets.dir(context).listFiles()?.forEach { file ->
            if (file.isFile && file.name !in used) file.delete()
        }
    }
}
