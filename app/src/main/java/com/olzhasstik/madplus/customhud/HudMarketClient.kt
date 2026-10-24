package com.olzhasstik.madplus.customhud

import android.content.Context
import android.util.Base64
import com.olzhasstik.madplus.BuildConfig
import com.olzhasstik.madplus.account.LobbyRealtimeConfig
import com.olzhasstik.madplus.auth.MadPlusSession
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Talks to the community HUD marketplace on the lobby server.
 *
 * Everything coming back from the server is treated as untrusted: layouts go through
 * [HudLayout.fromJson] and every image/font is re-validated by [CustomHudAssets] before it is
 * stored, exactly like a file the user picked themselves.
 *
 * All functions block; call them from Dispatchers.IO.
 */
object HudMarketClient {
    data class Entry(
        val code: String,
        val name: String,
        val author: String,
        val description: String,
        val category: HudCategory,
        val downloads: Int,
        val blocks: Int,
    )

    data class Published(
        val code: String,
        val name: String,
        val downloads: Int,
        val layoutId: String,
        val category: HudCategory,
    )

    /** A HUD fetched for its page: drawn from [layout] without being saved or counted. */
    data class Detail(val code: String, val layout: HudLayout, val downloads: Int)

    private const val MAX_RESPONSE_BYTES = 12L * 1024 * 1024
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    private val REF = Regex("^[a-f0-9]{16}\\.(png|ttf|otf)$")
    private val REF_TOKEN = Regex("[a-f0-9]{16}\\.(?:png|ttf|otf)")

    /** "123456789" -> "123-456-789" */
    fun formatCode(code: String): String =
        if (code.length == 9) "${code.substring(0, 3)}-${code.substring(3, 6)}-${code.substring(6)}" else code

    fun publish(context: Context, session: MadPlusSession, layout: HudLayout): Result<String> = runCatching {
        val author = session.inGameName?.takeIf { it.isNotBlank() } ?: session.displayName
        val assets = JSONObject()
        for (ref in layout.assetRefs()) {
            val file = CustomHudAssets.fileFor(context, ref)
                ?: error("A file used by this HUD is missing. Re-add it in the editor.")
            assets.put(ref, Base64.encodeToString(file.readBytes(), Base64.NO_WRAP))
        }
        val body = JSONObject()
            .put("name", layout.name)
            .put("author", author.take(HudLimits.MAX_NAME))
            .put("description", layout.description.take(HudLimits.MAX_DESCRIPTION))
            .put("category", layout.category.key)
            .put("layout", layout.toJson())
            .put("assets", assets)
            .toString()
        val response = call(context, session, "POST", "/v1/huds", body)
        JSONObject(response).getString("code")
    }

    fun list(
        context: Context,
        session: MadPlusSession,
        sort: String,
        query: String,
        category: HudCategory? = null,
    ): Result<List<Entry>> = runCatching {
        val q = java.net.URLEncoder.encode(query.trim().take(40), "UTF-8")
        val cat = category?.let { "&category=${it.key}" } ?: ""
        val text = call(context, session, "GET", "/v1/huds?sort=$sort&limit=40&q=$q$cat", null)
        val array = JSONObject(text).optJSONArray("huds") ?: JSONArray()
        (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            Entry(
                code = o.optString("code"),
                name = o.optString("name").take(HudLimits.MAX_NAME),
                author = o.optString("author").take(HudLimits.MAX_NAME),
                description = o.optString("description").take(HudLimits.MAX_DESCRIPTION),
                category = HudCategory.fromKey(o.optString("category")),
                downloads = o.optInt("downloads"),
                blocks = o.optInt("blocks"),
            ).takeIf { it.code.length == 9 }
        }
    }

    fun mine(context: Context, session: MadPlusSession): Result<List<Published>> = runCatching {
        val text = call(context, session, "GET", "/v1/huds/mine", null)
        val array = JSONObject(text).optJSONArray("huds") ?: JSONArray()
        (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            Published(
                code = o.optString("code"),
                name = o.optString("name").take(HudLimits.MAX_NAME),
                downloads = o.optInt("downloads"),
                layoutId = o.optString("layoutId"),
                category = HudCategory.fromKey(o.optString("category")),
            ).takeIf { it.code.length == 9 }
        }
    }

    fun unpublish(context: Context, session: MadPlusSession, code: String): Result<Unit> = runCatching {
        call(context, session, "DELETE", "/v1/huds/${code.filter { it.isDigit() }}", null)
        Unit
    }

    /**
     * Fetches a HUD for its page. Nothing is saved to My HUDs and the download counter is not
     * touched. Its images/fonts are imported so the preview can draw them; unused ones are
     * cleaned up by [CustomHudStore.collectUnusedAssets].
     */
    fun preview(context: Context, session: MadPlusSession, rawCode: String): Result<Detail> = runCatching {
        val digits = rawCode.filter { it.isDigit() }
        require(digits.length == 9) { "A share code has 9 digits" }
        val text = call(context, session, "GET", "/v1/huds/$digits?preview=1", null)
        val downloads = JSONObject(text).optInt("downloads")
        Detail(digits, importPackage(context, text), downloads)
    }

    /** Downloads by share code and stores the HUD as a new local layout. */
    fun download(context: Context, session: MadPlusSession, rawCode: String): Result<HudLayout> = runCatching {
        val digits = rawCode.filter { it.isDigit() }
        require(digits.length == 9) { "A share code has 9 digits" }
        val text = call(context, session, "GET", "/v1/huds/$digits", null)
        val layout = importPackage(context, text)
        check(CustomHudStore.save(context, layout)) { "Could not save the downloaded HUD" }
        layout
    }

    private fun importPackage(context: Context, text: String): HudLayout {
        val root = JSONObject(text)
        val author = root.optString("author").take(HudLimits.MAX_NAME)
        val layoutText = (root.optJSONObject("layout") ?: error("This HUD is damaged")).toString()
        val assets = root.optJSONObject("assets") ?: JSONObject()
        require(assets.length() <= HudLimits.MAX_ASSETS) { "This HUD has too many files" }

        // Files are re-validated and re-encoded locally; the stored name is a fresh content hash,
        // so refs in the layout are remapped. That also stops a HUD overwriting one of your files.
        val remap = HashMap<String, String>()
        for (ref in assets.keys()) {
            if (!REF.matches(ref)) error("This HUD contains an invalid file")
            val bytes = Base64.decode(assets.getString(ref), Base64.DEFAULT)
            val stored = when (ref.substringAfterLast('.')) {
                "png" -> CustomHudAssets.importImageBytes(context, bytes)
                else -> CustomHudAssets.importFontBytes(context, bytes)
            }.getOrElse { error("A file in this HUD was rejected: ${it.message}") }
            remap[ref] = stored
        }
        // Single pass so a new name can never be remapped a second time.
        val remapped = REF_TOKEN.replace(layoutText) { match -> remap[match.value] ?: match.value }

        val parsed = HudLayout.fromJson(remapped) ?: error("This HUD could not be read")
        // Description/category can also come from the listing row when an older layout lacks them.
        val description = parsed.description.ifBlank {
            root.optString("description").take(HudLimits.MAX_DESCRIPTION)
        }
        return parsed.copy(id = newId(16), author = author, description = description)
    }

    private fun call(context: Context, session: MadPlusSession, method: String, path: String, body: String?): String {
        val base = baseUrl(context) ?: error("Lobby server URL is not set")
        val builder = Request.Builder()
            .url(base.trimEnd('/') + path)
            .header("Authorization", "Bearer ${session.accessToken}")
        when (method) {
            "POST" -> builder.post((body ?: "").toRequestBody(jsonType))
            "DELETE" -> builder.delete()
            else -> builder.get()
        }
        http.newCall(builder.build()).execute().use { response ->
            val length = response.body?.contentLength() ?: -1L
            if (length > MAX_RESPONSE_BYTES) error("Response is too large")
            val text = response.body?.string().orEmpty()
            if (text.length > MAX_RESPONSE_BYTES) error("Response is too large")
            if (!response.isSuccessful) {
                val message = runCatching { JSONObject(text).optString("error") }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                error(message ?: "Request failed (${response.code})")
            }
            return text
        }
    }

    private fun baseUrl(context: Context): String? =
        (LobbyRealtimeConfig.load(context.applicationContext).websocketBaseUrl
            .trim()
            .takeIf { it.isNotEmpty() }
            ?: BuildConfig.DEFAULT_LOBBY_URL)
            .takeIf { it.isNotBlank() }
            ?.replaceFirst("wss://", "https://", ignoreCase = true)
            ?.replaceFirst("ws://", "http://", ignoreCase = true)
}
