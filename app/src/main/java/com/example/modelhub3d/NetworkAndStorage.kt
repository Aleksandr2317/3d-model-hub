package com.example.modelhub3d

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object AppConfig {
    // Вставьте ваш App Token с https://www.thingiverse.com/apps/create
    const val THINGIVERSE_TOKEN = "ВСТАВЬТЕ_ВАШ_ТОКЕН_СЮДА"
}

enum class ModelPlatform(val title: String) {
    THINGIVERSE("Thingiverse"),
    PRINTABLES("Printables"),
    MAKERWORLD("MakerWorld"),
    CULTS3D("Cults3D"),
    THANGS("Thangs"),
    GRABCAD("GrabCAD");

    fun buildSearchUrl(englishQuery: String): String {
        val q = URLEncoder.encode(englishQuery.trim(), "UTF-8")
        return when (this) {
            THINGIVERSE -> "https://www.thingiverse.com/search?q=$q&type=things&sort=relevant"
            PRINTABLES -> "https://www.printables.com/search/models?q=$q"
            MAKERWORLD -> "https://makerworld.com/en/search/models?keyword=$q"
            CULTS3D -> "https://cults3d.com/en/search?q=$q"
            THANGS -> "https://thangs.com/search/$q?scope=all"
            GRABCAD -> "https://grabcad.com/library?page=1&time=all_time&sort=recent&query=$q"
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
    suspend fun searchModels(englishQuery: String): Result<List<ThingModel>> = withContext(Dispatchers.IO) {
        try {
            val token = AppConfig.THINGIVERSE_TOKEN.trim()
            if (token.isEmpty() || token.startsWith("ВСТАВЬТЕ")) {
                return@withContext Result.failure(
                    IllegalStateException("Укажите App Token Thingiverse в AppConfig.THINGIVERSE_TOKEN")
                )
            }

            val encoded = URLEncoder.encode(englishQuery.trim(), "UTF-8")
            val endpoint = if (encoded.isEmpty()) {
                "https://api.thingiverse.com/popular?per_page=24"
            } else {
                "https://api.thingiverse.com/search/$encoded?type=things&sort=relevant&per_page=24"
            }

            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $token")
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

    suspend fun getModelFiles(thingId: Long): Result<List<ThingFile>> = withContext(Dispatchers.IO) {
        try {
            val token = AppConfig.THINGIVERSE_TOKEN.trim()
            val url = URL("https://api.thingiverse.com/things/$thingId/files")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/json")
                connectTimeout = 10000
                readTimeout = 10000
            }

            if (conn.responseCode !in 200..299) {
                return@withContext Result.failure(Exception("Не удалось загрузить список файлов: HTTP ${conn.responseCode}"))
            }

            val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            val files = mutableListOf<ThingFile>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val rawUrl = obj.optString("public_url").ifBlank { obj.optString("download_url") }
                val finalUrl = if (rawUrl.contains("api.thingiverse.com")) {
                    val separator = if (rawUrl.contains("?")) "&" else "?"
                    "$rawUrl${separator}access_token=$token"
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
