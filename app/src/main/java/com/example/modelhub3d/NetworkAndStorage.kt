package com.example.modelhub3d

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class ModelPlatform(val title: String) {
    PRINTABLES("Printables"),
    MAKERWORLD("MakerWorld"),
    THINGIVERSE("Thingiverse"),
    CULTS3D("Cults3D"),
    THANGS("Thangs"),
    GRABCAD("GrabCAD");

    fun buildSearchUrl(englishQuery: String): String {
        val q = URLEncoder.encode(englishQuery.trim(), "UTF-8")
        return when (this) {
            PRINTABLES -> if (q.isEmpty()) "https://www.printables.com/model" else "https://www.printables.com/search/models?q=$q"
            MAKERWORLD -> if (q.isEmpty()) "https://makerworld.com/en" else "https://makerworld.com/en/search/models?keyword=$q"
            THINGIVERSE -> if (q.isEmpty()) "https://www.thingiverse.com/" else "https://www.thingiverse.com/search?q=$q&type=things&sort=relevant"
            CULTS3D -> if (q.isEmpty()) "https://cults3d.com/en" else "https://cults3d.com/en/search?q=$q"
            THANGS -> if (q.isEmpty()) "https://thangs.com/" else "https://thangs.com/search/$q?scope=all"
            GRABCAD -> if (q.isEmpty()) "https://grabcad.com/library" else "https://grabcad.com/library?page=1&time=all_time&sort=recent&query=$q"
        }
    }
}

data class ThingModel(
    val id: Long,
    val name: String,
    val thumbnail: String,
    val creator: String,
    val likeCount: Int,
    val publicUrl: String
)

data class ThingFile(
    val id: Long,
    val name: String,
    val sizeFormatted: String,
    val downloadUrl: String
)

data class FavoriteItem(
    val url: String,
    val title: String,
    val platform: String
)

object AppPrefs {
    private const val PREFS_NAME = "model_hub_3d_prefs"
    private const val KEY_TOKEN = "thingiverse_token"
    private const val KEY_FAVORITES = "favorites_list"

    fun getThingiverseToken(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_TOKEN, "") ?: ""
    }

    fun setThingiverseToken(context: Context, token: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TOKEN, token.trim())
            .apply()
    }

    fun getFavorites(context: Context): List<FavoriteItem> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_FAVORITES, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<FavoriteItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    FavoriteItem(
                        url = obj.getString("url"),
                        title = obj.getString("title"),
                        platform = obj.optString("platform", "3D")
                    )
                )
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun toggleFavorite(context: Context, item: FavoriteItem): List<FavoriteItem> {
        val current = getFavorites(context).toMutableList()
        val existingIdx = current.indexOfFirst { it.url == item.url }
        if (existingIdx >= 0) {
            current.removeAt(existingIdx)
        } else {
            current.add(0, item)
        }
        saveFavorites(context, current)
        return current
    }

    fun removeFavorite(context: Context, url: String): List<FavoriteItem> {
        val current = getFavorites(context).filterNot { it.url == url }
        saveFavorites(context, current)
        return current
    }

    private fun saveFavorites(context: Context, list: List<FavoriteItem>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().apply {
                put("url", it.url)
                put("title", it.title)
                put("platform", it.platform)
            })
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_FAVORITES, arr.toString())
            .apply()
    }
}

object TranslatorRepository {
    private val cyrillicRegex = Regex("[а-яА-ЯёЁ]")

    fun containsCyrillic(text: String): Boolean = cyrillicRegex.containsMatchIn(text)

    suspend fun translateRuToEn(query: String): String = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || !containsCyrillic(trimmed)) return@withContext trimmed

        try {
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            val url = URL("https://api.mymemory.translated.net/get?q=$encoded&langpair=ru|en")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 7000
            }
            val response = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(response)
            val translated = json.getJSONObject("responseData").getString("translatedText")
            translated.ifBlank { trimmed }
        } catch (e: Exception) {
            trimmed
        }
    }
}

object ThingiverseRepository {
    suspend fun searchModels(token: String, englishQuery: String): Result<List<ThingModel>> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = token.trim()
            val encoded = URLEncoder.encode(englishQuery.trim(), "UTF-8")
            val endpoint = if (encoded.isEmpty()) {
                "https://api.thingiverse.com/popular?per_page=24"
            } else {
                "https://api.thingiverse.com/search/$encoded?type=things&sort=relevant&per_page=24"
            }

            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $cleanToken")
                setRequestProperty("Accept", "application/json")
                connectTimeout = 10000
                readTimeout = 10000
            }

            if (conn.responseCode !in 200..299) {
                return@withContext Result.failure(Exception("Ошибка API Thingiverse: HTTP ${conn.responseCode}"))
            }

            val raw = conn.inputStream.bufferedReader().use { it.readText() }
            val itemsArray: JSONArray = if (raw.trimStart().startsWith("[")) {
                JSONArray(raw)
            } else {
                JSONObject(raw).optJSONArray("hits") ?: JSONArray()
            }

            val models = mutableListOf<ThingModel>()
            for (i in 0 until itemsArray.length()) {
                val obj = itemsArray.getJSONObject(i)
                val creatorObj = obj.optJSONObject("creator")
                val creatorName = creatorObj?.optString("name")?.takeIf { it.isNotBlank() }
                    ?: creatorObj?.optString("first_name")
                    ?: "Maker"

                models.add(
                    ThingModel(
                        id = obj.getLong("id"),
                        name = obj.optString("name", "Без названия"),
                        thumbnail = obj.optString("thumbnail", ""),
                        creator = creatorName,
                        likeCount = obj.optInt("like_count", 0),
                        publicUrl = obj.optString("public_url", "https://www.thingiverse.com/thing:${obj.getLong("id")}")
                    )
                )
            }
            Result.success(models)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getModelFiles(token: String, thingId: Long): Result<List<ThingFile>> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = token.trim()
            val url = URL("https://api.thingiverse.com/things/$thingId/files")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $cleanToken")
                setRequestProperty("Accept", "application/json")
                connectTimeout = 10000
                readTimeout = 10000
            }

            if (conn.responseCode !in 200..299) {
                return@withContext Result.failure(Exception("Не удалось загрузить файлы: HTTP ${conn.responseCode}"))
            }

            val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            val files = mutableListOf<ThingFile>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val rawUrl = obj.optString("public_url").ifBlank { obj.optString("download_url") }
                val finalUrl = if (rawUrl.contains("api.thingiverse.com")) {
                    val separator = if (rawUrl.contains("?")) "&" else "?"
                    "$rawUrl${separator}access_token=$cleanToken"
                } else {
                    rawUrl
                }
                val bytes = obj.optLong("size", 0L)
                files.add(
                    ThingFile(
                        id = obj.optLong("id", i.toLong()),
                        name = obj.optString("name", "model_$i.stl"),
                        sizeFormatted = formatBytes(bytes),
                        downloadUrl = finalUrl
                    )
                )
            }
            Result.success(files)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return ""
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return if (mb >= 1.0) String.format("%.1f МБ", mb) else String.format("%.0f КБ", kb)
    }
}

class BlobDownloadBridge(private val context: Context) {
    @JavascriptInterface
    fun saveBlobBase64(base64Data: String, mimeType: String?, fileName: String?) {
        try {
            val cleanBase64 = base64Data.substringAfter("base64,", base64Data)
            val bytes = Base64.decode(cleanBase64, Base64.DEFAULT)
            val ext = when {
                mimeType?.contains("zip") == true -> "zip"
                mimeType?.contains("stl") == true -> "stl"
                mimeType?.contains("3mf") == true -> "3mf"
                else -> "zip"
            }
            val safeName = fileName?.takeIf { it.isNotBlank() && it != "null" }
                ?: "model_${System.currentTimeMillis()}.$ext"
            val mime = mimeType?.takeIf { it.isNotBlank() } ?: "application/octet-stream"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/3DModels")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "3DModels"
                )
                if (!dir.exists()) dir.mkdirs()
                FileOutputStream(File(dir, safeName)).use { it.write(bytes) }
            }

            Handler(Looper.getMainLooper()).post {
                Toast.makeText(context, "Сохранено: Download/3DModels/$safeName", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(context, "Ошибка сохранения файла: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
}

object DownloadHelper {
    fun enqueueDownload(
        context: Context,
        url: String,
        suggestedFileName: String? = null,
        contentDisposition: String? = null,
        mimeType: String? = null,
        userAgent: String? = null
    ) {
        try {
            val fileName = suggestedFileName?.takeIf { it.isNotBlank() }
                ?: URLUtil.guessFileName(url, contentDisposition, mimeType)

            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(fileName)
                setDescription("Скачивание 3D-модели")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    "3DModels/$fileName"
                )
                val cookies = CookieManager.getInstance().getCookie(url)
                if (!cookies.isNullOrBlank()) {
                    addRequestHeader("Cookie", cookies)
                }
                if (!userAgent.isNullOrBlank()) {
                    addRequestHeader("User-Agent", userAgent)
                }
            }

            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            Toast.makeText(context, "Загрузка: Download/3DModels/$fileName", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, "Ошибка скачивания: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
