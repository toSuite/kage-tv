package com.tosuite.kagetv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@Serializable
data class AiReviewResult(
    val text: String,
    val sources: List<String> = emptyList(),
    val generatedAtMs: Long = System.currentTimeMillis(),
    val fromCache: Boolean = false
)

/**
 * Fetches concise, spoiler-free movie/series review digests using the official
 * Gemini API with built-in Google Search Grounding, cached locally for 30 days
 * under cacheDir/api_cache/ai_review/.
 */
class AiReviewService(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .build()

    private val cacheDir: File
        get() = File(File(context.cacheDir, "api_cache"), "ai_review").apply { mkdirs() }

    private val cacheTtlMs = 30L * 24 * 3600 * 1000

    private fun sha256(s: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun cacheFile(itemId: String, lang: String): File =
        File(cacheDir, "${sha256("$itemId|$lang")}.json")

    fun getCached(itemId: String, lang: String): AiReviewResult? {
        val f = cacheFile(itemId, lang)
        if (!f.exists()) return null
        if (System.currentTimeMillis() - f.lastModified() > cacheTtlMs) return null
        return runCatching {
            json.decodeFromString<AiReviewResult>(f.readText()).copy(fromCache = true)
        }.getOrNull()
    }

    private fun saveCache(itemId: String, lang: String, result: AiReviewResult) {
        runCatching {
            cacheFile(itemId, lang).writeText(json.encodeToString(result.copy(fromCache = false)))
        }
    }

    suspend fun fetchReview(
        apiKey: String,
        item: EmbyItem,
        lang: String,
        forceRefresh: Boolean = false
    ): AiReviewResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) { "Gemini API Key is empty" }

        if (!forceRefresh) {
            getCached(item.id, lang)?.let { return@withContext it }
        }

        val prompt = buildPrompt(item, lang)
        val bodyObj = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put("text", JsonPrimitive(prompt))
                        })
                    })
                })
            })
            put("tools", buildJsonArray {
                add(buildJsonObject {
                    put("google_search", buildJsonObject {})
                })
            })
            put("generationConfig", buildJsonObject {
                put("temperature", JsonPrimitive(0.4))
                put("maxOutputTokens", JsonPrimitive(1024))
            })
        }

        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$cleanKey"
        val req = Request.Builder()
            .url(url)
            .post(bodyObj.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val errMsg = runCatching {
                    json.parseToJsonElement(raw).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                throw RuntimeException(errMsg ?: "Gemini HTTP ${resp.code}")
            }

            val root = json.parseToJsonElement(raw).jsonObject
            val candidate = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: throw RuntimeException("No review returned")

            val parts = candidate["content"]?.jsonObject?.get("parts")?.jsonArray.orEmpty()
            val text = parts.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                .joinToString("\n")
                .replace("**", "")
                .trim()
            if (text.isBlank()) {
                throw RuntimeException("Empty review content")
            }

            val sources = extractSourceTitles(candidate)
            val result = AiReviewResult(
                text = text,
                sources = sources,
                generatedAtMs = System.currentTimeMillis(),
                fromCache = false
            )
            saveCache(item.id, lang, result)
            result
        }
    }

    private fun extractSourceTitles(candidate: JsonObject): List<String> {
        val gm = candidate["groundingMetadata"] as? JsonObject ?: return emptyList()
        val chunks = gm["groundingChunks"] as? JsonArray ?: return emptyList()
        return chunks.mapNotNull { el ->
            val web = (el as? JsonObject)?.get("web") as? JsonObject
            web?.get("title")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        }.distinct().take(4)
    }

    private fun buildPrompt(item: EmbyItem, lang: String): String {
        val kind = if (item.type == "Series") "TV Series" else "Movie"
        val y = item.year()
        val ids = buildList {
            if (item.imdbId().isNotBlank()) add("IMDb: ${item.imdbId()}")
            if (item.doubanId().isNotBlank()) add("Douban: ${item.doubanId()}")
            if (item.tmdbId().isNotBlank()) add("TMDB: ${item.tmdbId()}")
        }.joinToString(", ")

        val metaLine = buildString {
            append("Title: ${item.name}")
            if (item.originalTitle.isNotBlank() && item.originalTitle != item.name) {
                append(" (Original: ${item.originalTitle})")
            }
            if (y > 0) append(", Year: $y")
            append(", Type: $kind")
            if (ids.isNotBlank()) append(", IDs: [$ids]")
        }

        val langInstruction = when (lang) {
            "zh" -> "请用简体中文回答，严格控制在220字以内，不要剧透，不要使用Markdown星号加粗，严格按以下4行分段输出：\n看点：<一句话核心看点>\n口碑：<豆瓣/IMDb/烂番茄大致评分与共识>\n好评：<2-3条简短观众好评点，用分号分隔>\n槽点：<1-2条常见槽点或避雷，用分号分隔>"
            "zh-TW" -> "請用繁體中文回答，嚴格控制在220字以內，不要劇透，不要使用Markdown星號粗體，嚴格按以下4行分段輸出：\n看點：<一句話核心看點>\n口碑：<豆瓣/IMDb/爛番茄大致評分與共識>\n好評：<2-3條簡短觀眾好評點，用分號分隔>\n槽點：<1-2條常見槽點或避雷，用分號分隔>"
            "ja" -> "日本語で簡潔に220文字以内で回答してください。ネタバレ禁止、Markdownの太字記号(**)禁止。次の4行形式で出力してください：\n見どころ：<一言ポイント>\n評価：<IMDb/Filmarks/Rotten Tomatoes等の評価概要>\n高評価：<2〜3点、読点区切り>\n注意点：<1〜2点、読点区切り>"
            "es" -> "Responde en español de forma concisa (máx. 110 palabras), sin spoilers ni negritas Markdown (**). Usa exactamente 4 líneas:\nClave: <resumen en una frase>\nRecepción: <consenso IMDb/Rotten Tomatoes>\nLo mejor: <2-3 puntos breves>\nA mejorar: <1-2 críticas comunes>"
            "de" -> "Antworte knapp auf Deutsch (max. 110 Wörter), spoilerfrei, ohne Markdown-Fettung (**). Nutze genau 4 Zeilen:\nHighlight: <ein Satz>\nWertung: <IMDb/Rotten Tomatoes Konsens>\nPluspunkte: <2-3 kurze Punkte>\nKritik: <1-2 häufige Kritikpunkte>"
            else -> "Reply concisely in English (max 110 words), spoiler-free, no Markdown bold (**). Use exactly 4 lines:\nHook: <one-sentence pitch>\nReception: <IMDb/Rotten Tomatoes/audience consensus>\nPraised for: <2-3 brief highlights>\nCritiques: <1-2 common drawbacks>"
        }

        return "Search for real audience reviews and ratings for this $kind and summarize them.\n$metaLine\n\n$langInstruction"
    }
}
