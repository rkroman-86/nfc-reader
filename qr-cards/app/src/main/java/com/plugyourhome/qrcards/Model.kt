package com.plugyourhome.qrcards

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/** One business-card page: a link, its preview image, title and QR layout. */
data class LinkCard(
    val id: Long,
    val url: String,
    val title: String = "",
    val imagePath: String? = null,   // local cached preview image
    val userImage: Boolean = false,  // true = image chosen by the user (don't overwrite on refresh)
    val qrScale: Float = 0.5f,       // QR width as a fraction of the card width (0.25..0.8)
    val qrX: Float = 0.5f,           // QR centre X as a fraction of card width (0..1)
    val qrY: Float = 0.62f,          // QR centre Y as a fraction of card height (0..1)
)

/** Persistent list of cards + the URL currently emitted over NFC. */
class CardStore(context: Context) {
    private val ctx = context.applicationContext
    private val prefs = ctx.getSharedPreferences("qrcards", Context.MODE_PRIVATE)

    fun load(): List<LinkCard> {
        val arr = JSONArray(prefs.getString(KEY_LIST, "[]"))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            LinkCard(
                id = o.getLong("id"),
                url = o.getString("url"),
                title = o.optString("title", ""),
                imagePath = o.optString("imagePath", "").ifBlank { null },
                userImage = o.optBoolean("userImage", false),
                qrScale = o.optDouble("qrScale", 0.5).toFloat(),
                qrX = o.optDouble("qrX", 0.5).toFloat(),
                qrY = o.optDouble("qrY", 0.62).toFloat(),
            )
        }
    }

    fun save(list: List<LinkCard>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("url", it.url)
                    .put("title", it.title)
                    .put("imagePath", it.imagePath ?: "")
                    .put("userImage", it.userImage)
                    .put("qrScale", it.qrScale.toDouble())
                    .put("qrX", it.qrX.toDouble())
                    .put("qrY", it.qrY.toDouble())
            )
        }
        prefs.edit().putString(KEY_LIST, arr.toString()).apply()
    }

    /** Read by NdefHceService on every tap — the card currently on screen. */
    var activeUrl: String
        get() = prefs.getString(KEY_ACTIVE, "") ?: ""
        set(v) = prefs.edit().putString(KEY_ACTIVE, v).apply()

    // Diagnostic: the HCE service records when it was last queried by a reader.
    var lastEmitTime: Long
        get() = prefs.getLong("last_emit_time", 0L)
        set(v) = prefs.edit().putLong("last_emit_time", v).apply()
    var lastEmitUrl: String
        get() = prefs.getString("last_emit_url", "") ?: ""
        set(v) = prefs.edit().putString("last_emit_url", v).apply()

    companion object {
        private const val KEY_LIST = "list"
        private const val KEY_ACTIVE = "active_url"
    }
}

data class OgResult(val title: String, val imageUrl: String?)

/** Fetches Open Graph preview (title + image) the way WhatsApp/social previews do. */
object OgFetcher {

    suspend fun fetch(rawUrl: String): OgResult = withContext(Dispatchers.IO) {
        val url = normalize(rawUrl)
        try {
            val html = get(url) ?: return@withContext OgResult(hostOf(url), null)
            val title = meta(html, "og:title") ?: titleTag(html) ?: hostOf(url)
            val img = meta(html, "og:image")
                ?: meta(html, "og:image:url")
                ?: meta(html, "twitter:image")
            val absImg = img?.let { resolve(url, it) }
            OgResult(title.trim(), absImg)
        } catch (e: Exception) {
            OgResult(hostOf(url), null)
        }
    }

    /** Downloads the preview image to internal storage and returns its path, or null. */
    suspend fun downloadImage(ctx: Context, id: Long, imageUrl: String): String? =
        withContext(Dispatchers.IO) {
            try {
                val conn = open(imageUrl)
                conn.connect()
                if (conn.responseCode !in 200..299) return@withContext null
                val bytes = conn.inputStream.use { it.readBytes() }
                if (bytes.size > 8 * 1024 * 1024) return@withContext null
                val dir = File(ctx.filesDir, "cards").apply { mkdirs() }
                val f = File(dir, "card_${id}.img")
                f.writeBytes(bytes)
                f.absolutePath
            } catch (e: Exception) {
                null
            }
        }

    /** Copies a user-picked image (content Uri) into internal storage. */
    suspend fun copyUserImage(ctx: Context, id: Long, uri: Uri): String? =
        withContext(Dispatchers.IO) {
            try {
                val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: return@withContext null
                if (bytes.size > 16 * 1024 * 1024) return@withContext null
                val dir = File(ctx.filesDir, "cards").apply { mkdirs() }
                val f = File(dir, "card_${id}_user.img")
                f.writeBytes(bytes)
                f.absolutePath
            } catch (e: Exception) {
                null
            }
        }

    private fun get(url: String): String? {
        val conn = open(url)
        conn.connect()
        if (conn.responseCode !in 200..299) return null
        val raw = conn.inputStream.use { it.readNBytes(400_000) }
        return String(raw, Charsets.UTF_8)
    }

    private fun open(u: String): HttpURLConnection {
        val conn = URL(u).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) QrCards/1.0")
        conn.setRequestProperty("Accept", "text/html,*/*")
        return conn
    }

    private fun meta(html: String, prop: String): String? {
        val a = Regex(
            """<meta[^>]+(?:property|name)=["']${Regex.escape(prop)}["'][^>]*?content=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.get(1)
        if (a != null) return decode(a)
        val b = Regex(
            """<meta[^>]+content=["']([^"']+)["'][^>]*?(?:property|name)=["']${Regex.escape(prop)}["']""",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.get(1)
        return b?.let { decode(it) }
    }

    private fun titleTag(html: String): String? =
        Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.let { decode(it) }

    private fun decode(s: String) = s
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").trim()

    private fun normalize(u: String): String {
        val t = u.trim()
        return if (t.startsWith("http://") || t.startsWith("https://")) t else "https://$t"
    }

    private fun resolve(base: String, ref: String): String =
        try { URI(base).resolve(ref).toString() } catch (e: Exception) { ref }

    private fun hostOf(u: String): String =
        try { URI(normalize(u)).host ?: u } catch (e: Exception) { u }
}
