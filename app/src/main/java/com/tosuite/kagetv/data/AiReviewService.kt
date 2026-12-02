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

data class AiFollowUpTurn(
    val question: String,
    val answer: String,
    val sources: List<String> = emptyList()
)

/**
 * Fetches rich, spoiler-free movie/series review digests and interactive follow-up Q&A
 * using the official Gemini API with built-in Google Search Grounding.
 * Initial reviews are cached locally for 30 days under cacheDir/api_cache/ai_review/.
 */
class AiReviewService(private val context: Context) {
    private val modelName = "gemini-3.5-flash-lite"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val cacheDir: File
        get() = File(File(context.cacheDir, "api_cache"), "ai_review").apply { mkdirs() }

    private val cacheTtlMs = 30L * 24 * 3600 * 1000

    private fun sha256(s: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun cacheFile(itemId: String, lang: String): File =
        File(cacheDir, "${sha256("v2|$itemId|$lang")}.json")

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

        val contents = buildJsonArray {
            add(buildJsonObject {
                put("role", JsonPrimitive("user"))
                put("parts", buildJsonArray {
                    add(buildJsonObject {
                        put("text", JsonPrimitive(buildReviewPrompt(item, lang)))
                    })
                })
            })
        }

        val (text, sources) = callGemini(cleanKey, contents)
        val result = AiReviewResult(
            text = text,
            sources = sources,
            generatedAtMs = System.currentTimeMillis(),
            fromCache = false
        )
        saveCache(item.id, lang, result)
        result
    }

    suspend fun askFollowUp(
        apiKey: String,
        item: EmbyItem,
        lang: String,
        initialReview: String,
        history: List<AiFollowUpTurn>,
        question: String
    ): AiFollowUpTurn = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) { "Gemini API Key is empty" }
        val cleanQ = question.trim()
        require(cleanQ.isNotBlank()) { "Question is empty" }

        val langName = when (lang) {
            "zh" -> "Simplified Chinese (简体中文)"
            "zh-TW" -> "Traditional Chinese (繁體中文)"
            "ja" -> "Japanese (日本語)"
            "es" -> "Spanish"
            "de" -> "German"
            else -> "English"
        }

        val contents = buildJsonArray {
            add(buildJsonObject {
                put("role", JsonPrimitive("user"))
                put("parts", buildJsonArray {
                    add(buildJsonObject {
                        put(
                            "text",
                            JsonPrimitive(
                                "You are answering follow-up questions about this specific work ONLY:\n" +
                                    buildExactMediaContext(item) +
                                    "\nReply concisely in $langName without Markdown bold (**)."
                            )
                        )
                    })
                })
            })
            if (initialReview.isNotBlank()) {
                add(buildJsonObject {
                    put("role", JsonPrimitive("model"))
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put("text", JsonPrimitive(initialReview))
                        })
                    })
                })
            }
            history.takeLast(4).forEach { turn ->
                add(buildJsonObject {
                    put("role", JsonPrimitive("user"))
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", JsonPrimitive(turn.question)) })
                    })
                })
                add(buildJsonObject {
                    put("role", JsonPrimitive("model"))
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", JsonPrimitive(turn.answer)) })
                    })
                })
            }
            add(buildJsonObject {
                put("role", JsonPrimitive("user"))
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", JsonPrimitive(cleanQ)) })
                })
            })
        }

        val (answer, sources) = callGemini(cleanKey, contents)
        AiFollowUpTurn(question = cleanQ, answer = answer, sources = sources)
    }

    private fun callGemini(cleanKey: String, contents: JsonArray): Pair<String, List<String>> {
        val bodyObj = buildJsonObject {
            put("contents", contents)
            put("tools", buildJsonArray {
                add(buildJsonObject {
                    put("google_search", buildJsonObject {})
                })
            })
            put("generationConfig", buildJsonObject {
                put("temperature", JsonPrimitive(0.4))
                put("maxOutputTokens", JsonPrimitive(2048))
            })
        }

        val url = "https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent?key=$cleanKey"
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
            return text to extractSourceTitles(candidate)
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

    /**
     * Builds an unambiguous disambiguation block combining Title, OriginalTitle, Year,
     * Media Type (Movie vs TV Series), External IDs (IMDb/Douban/TMDB/TVDB),
     * Director, Top Cast, Genres, and a short overview snippet.
     */
    private fun buildExactMediaContext(item: EmbyItem): String {
        val kind = when (item.type) {
            "Series" -> "TV Series"
            "BoxSet" -> "Collection / Franchise"
            else -> "Feature Film (Movie)"
        }
        val y = item.year()
        val ids = buildList {
            if (item.imdbId().isNotBlank()) add("IMDb=${item.imdbId()}")
            if (item.doubanId().isNotBlank()) add("Douban=${item.doubanId()}")
            if (item.tmdbId().isNotBlank()) add("TMDB=${item.tmdbId()}")
            val tvdb = item.providerId("Tvdb")
            if (tvdb.isNotBlank()) add("TVDB=$tvdb")
        }.joinToString(", ")

        val directors = item.people
            .filter { it.type.equals("Director", ignoreCase = true) && it.name.isNotBlank() }
            .map { it.name }.distinct().take(2)
        val actors = item.people
            .filter { !it.type.equals("Director", ignoreCase = true) && it.name.isNotBlank() }
            .map { it.name }.distinct().take(4)

        return buildString {
            appendLine("- Title: ${item.name}")
            if (item.originalTitle.isNotBlank() && item.originalTitle != item.name) {
                appendLine("- Original Title: ${item.originalTitle}")
            }
            appendLine("- Format: $kind")
            if (y > 0) appendLine("- Release Year: $y")
            if (ids.isNotBlank()) appendLine("- External IDs: $ids")
            if (directors.isNotEmpty()) appendLine("- Director: ${directors.joinToString(", ")}")
            if (actors.isNotEmpty()) appendLine("- Top Cast: ${actors.joinToString(", ")}")
            if (item.genres.isNotEmpty()) appendLine("- Genres: ${item.genres.take(4).joinToString(", ")}")
            val snippet = item.overview.replace('\n', ' ').trim().take(120)
            if (snippet.isNotBlank()) appendLine("- Plot Hint: $snippet")
        }.trimEnd()
    }

    private fun buildReviewPrompt(item: EmbyItem, lang: String): String {
        val langInstruction = when (lang) {
            "zh" -> "请用简体中文回答，总字数控制在420~500字左右（每段比简短版更充实具体，约100~130字），不要剧透关键反转，不要使用Markdown星号加粗(**)，严格按以下4段输出（每段以标签开头并换行）：\n看点：<2-3句具体核心看点、风格氛围与适合人群>\n口碑：<豆瓣/IMDb/烂番茄具体评分参考与整体观众口碑趋势>\n好评：<3-4条具体的观众好评亮点，展开说明好在哪里>\n槽点：<2-3条常见槽点、争议点或观影避雷提示>"
            "zh-TW" -> "請用繁體中文回答，總字數控制在420~500字左右（每段約100~130字，內容充實具體），不要劇透關鍵反轉，不要使用Markdown星號粗體(**)，嚴格按以下4段輸出：\n看點：<2-3句具體核心看點、風格氛圍與適合族群>\n口碑：<豆瓣/IMDb/爛番茄具體評分參考與整體觀眾口碑趨勢>\n好評：<3-4條具體的觀眾好評亮點>\n槽點：<2-3條常見槽點、爭議點或觀影提醒>"
            "ja" -> "日本語で合計420〜500文字程度で詳しく回答してください。重大なネタバレ禁止、Markdownの太字記号(**)禁止。次の4段落形式で出力してください：\n見どころ：<2〜3文で作品の魅力・雰囲気・おすすめ層>\n評価：<IMDb/Filmarks/Rotten Tomatoes等の評価と全体傾向>\n高評価：<3〜4点の具体的な高評価ポイント>\n注意点：<2〜3点のよくある不満点や注意点>"
            "es" -> "Responde en español con buen detalle (unos 200-240 palabras), sin spoilers ni negritas Markdown (**). Usa exactamente 4 párrafos:\nClave: <2-3 frases sobre tono, gancho y público ideal>\nRecepción: <puntuaciones y consenso en IMDb/Rotten Tomatoes>\nLo mejor: <3-4 puntos concretos elogiados>\nA mejorar: <2-3 críticas o advertencias frecuentes>"
            "de" -> "Antworte auf Deutsch ausführlich aber kompakt (ca. 200-240 Wörter), spoilerfrei, ohne Markdown-Fettung (**). Nutze genau 4 Absätze:\nHighlight: <2-3 Sätze zu Stil, Kernreiz und Zielgruppe>\nWertung: <IMDb/Rotten Tomatoes Bewertungen und Konsens>\nPluspunkte: <3-4 konkrete Stärken>\nKritik: <2-3 häufige Kritikpunkte>"
            else -> "Reply in English with rich detail (around 200-240 words), spoiler-free, no Markdown bold (**). Use exactly 4 paragraphs:\nHook: <2-3 sentences on tone, appeal, and ideal audience>\nReception: <IMDb/Rotten Tomatoes scores and audience consensus>\nPraised for: <3-4 concrete highlights explaining what works well>\nCritiques: <2-3 common drawbacks or caveats>"
        }

        return "Search for real audience reviews and ratings strictly for the exact work identified below (do NOT confuse with remakes, same-name titles, or movie/TV counterparts of different years or formats):\n" +
            buildExactMediaContext(item) +
            "\n\n$langInstruction"
    }
}
