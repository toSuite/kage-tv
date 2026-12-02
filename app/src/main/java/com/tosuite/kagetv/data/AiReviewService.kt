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
        File(cacheDir, "${sha256("v3|$itemId|$lang")}.json")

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
            "zh" -> "请像一位懂电影的朋友在客厅聊天一样，用自然、轻松、有温度的简体中文口语风格来聊这部作品，不要使用「看点：」「口碑：」「好评：」「槽点：」这类机械标签，也不要用Markdown加粗(**)或列表符号。总字数约420~500字，分成4个自然段（每段约100~130字，段与段之间换行）：第一段聊它最吸引人的地方和整体氛围，第二段顺带提一下豆瓣/IMDb/烂番茄的真实口碑与分数，第三段讲大家最夸赞的亮点（不剧透关键反转），第四段坦诚聊聊常见的槽点或不太适合哪类观众。"
            "zh-TW" -> "請像一位懂電影的朋友在客廳聊天一樣，用自然、輕鬆、有溫度的繁體中文口語風格來聊這部作品，不要使用「看點：」「口碑：」「好評：」「槽點：」這類機械標籤，也不要用Markdown粗體(**)或清單符號。總字數約420~500字，分成4個自然段（段與段之間換行）：第一段聊最吸引人的氛圍與魅力，第二段帶到豆瓣/IMDb/爛番茄的真實口碑與評分，第三段聊大家最稱讚的亮點（不劇透關鍵反轉），第四段坦誠聊聊常見槽點或避雷提醒。"
            "ja" -> "映画好きの友人がリビングで語りかけるような自然で親しみやすい日本語で書いてください。「見どころ：」「評価：」のような硬い見出しやMarkdown太字(**)・箇条書き記号は使わず、合計420〜500文字の4つの自然な段落に分けてください（1段落目：作品の魅力と雰囲気、2段落目：IMDbやFilmarksなどのリアルな評判とスコア、3段落目：ネタバレなしで高く評価されている点、4段落目：好みが分かれる点や注意点）。"
            "es" -> "Escribe como un amigo cinéfilo charlando en el sofá: tono natural, cercano y fluido en español, sin etiquetas rígidas ni negritas Markdown (**). Unas 200-240 palabras en 4 párrafos naturales (1: ambiente y gancho; 2: recepción real y notas en IMDb/Rotten Tomatoes; 3: lo que más disfruta la gente sin spoilers; 4: pequeños peros o para quién puede no encajar)."
            "de" -> "Schreibe wie ein filmbegeisterter Freund auf dem Sofa: locker, natürlich und persönlich auf Deutsch, ohne starre Überschriften, Aufzählungszeichen oder Markdown-Fettung (**). Ca. 200-240 Wörter in 4 natürlichen Absätzen (1: Stimmung und Reiz; 2: echte Bewertungen auf IMDb/Rotten Tomatoes; 3: was Zuschauer besonders loben, spoilerfrei; 4: häufige Kritikpunkte oder für wen es weniger passt)."
            else -> "Write like a movie-loving friend chatting on the couch—warm, conversational, and natural English. Do NOT use robotic labels like 'Hook:' or 'Reception:', bullet points, or Markdown bold (**). Aim for 200-240 words split into 4 natural paragraphs: (1) the vibe and what pulls you in, (2) how audiences and critics actually received it with IMDb/Rotten Tomatoes context, (3) what people genuinely love without spoiling twists, and (4) honest caveats or who might bounce off it."
        }

        return "Search for real audience reviews and ratings strictly for the exact work identified below (do NOT confuse with remakes, same-name titles, or movie/TV counterparts of different years or formats):\n" +
            buildExactMediaContext(item) +
            "\n\n$langInstruction"
    }
}
