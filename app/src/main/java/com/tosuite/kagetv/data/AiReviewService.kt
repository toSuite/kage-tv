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
        File(cacheDir, "${sha256("v4|$itemId|$lang")}.json")

    private fun personCacheFile(personId: String, lang: String): File =
        File(cacheDir, "${sha256("person|v1|$personId|$lang")}.json")

    fun getCachedPersonBio(personId: String, lang: String): AiReviewResult? {
        val f = personCacheFile(personId, lang)
        if (!f.exists()) return null
        if (System.currentTimeMillis() - f.lastModified() > cacheTtlMs) return null
        return runCatching {
            json.decodeFromString<AiReviewResult>(f.readText()).copy(fromCache = true)
        }.getOrNull()
    }

    private fun savePersonCache(personId: String, lang: String, result: AiReviewResult) {
        runCatching {
            personCacheFile(personId, lang).writeText(json.encodeToString(result.copy(fromCache = false)))
        }
    }

    suspend fun fetchPersonBio(
        apiKey: String,
        person: PersonRef,
        sampleWorks: List<EmbyItem>,
        lang: String
    ): AiReviewResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) { "Gemini API Key is empty" }

        getCachedPersonBio(person.id, lang)?.let { return@withContext it }

        val contents = buildJsonArray {
            add(buildJsonObject {
                put("role", JsonPrimitive("user"))
                put("parts", buildJsonArray {
                    add(buildJsonObject {
                        put("text", JsonPrimitive(buildPersonBioPrompt(person, sampleWorks, lang)))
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
        savePersonCache(person.id, lang, result)
        result
    }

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
            "zh" -> "请像一位懂电影的朋友在客厅聊天一样，用自然、轻松、有温度的简体中文口语来聊这部作品，不要使用「看点：」「口碑：」「好评：」「槽点：」这类机械标签，也不要用Markdown加粗(**)或列表符号。总字数精简控制在250~300字左右，分成4个简短自然段（每段约60~75字，段与段之间换行）：第一段聊最吸引人的氛围与看点，第二段带到豆瓣/IMDb/烂番茄的真实口碑与分数，第三段讲大家最夸赞的亮点（不剧透关键反转），第四段坦诚聊聊常见槽点或适合人群。最后再单独加第5行，用五星制（★与☆，满分5星）给这4个维度打分，严格按此格式输出：剧情 ★★★★☆ · 节奏 ★★★★☆ · 视听 ★★★★☆ · 推荐 ★★★★☆"
            "zh-TW" -> "請像一位懂電影的朋友在客廳聊天一樣，用自然、輕鬆、有溫度的繁體中文口語來聊這部作品，不要使用「看點：」「口碑：」「好評：」「槽點：」這類機械標籤，也不要用Markdown粗體(**)或清單符號。總字數精簡控制在250~300字左右，分成4個簡短自然段（段與段之間換行）：第一段聊最吸引人的氛圍，第二段帶到豆瓣/IMDb/爛番茄口碑與評分，第三段講大家最稱讚的亮點（不劇透反轉），第四段聊聊常見槽點。最後單獨加第5行，用五星制（★與☆，滿分5星）嚴格按此格式打分：劇情 ★★★★☆ · 節奏 ★★★★☆ · 視聽 ★★★★☆ · 推薦 ★★★★☆"
            "ja" -> "映画好きの友人が語るような自然な日本語で書いてください。硬い見出しやMarkdown太字(**)・箇条書きは禁止。合計250〜300文字の短い4段落に分けてください（1: 雰囲気と魅力、2: IMDbやFilmarks等の評価、3: ネタバレなしの高評価点、4: 注意点）。最後に5行目として、★と☆の5段階評価を必ず次の形式で1行出力してください：脚本 ★★★★☆ · テンポ ★★★★☆ · 映像音 ★★★★☆ · おすすめ ★★★★☆"
            "es" -> "Escribe como un amigo cinéfilo en el sofá: tono natural y cercano en español, sin etiquetas rígidas ni negritas Markdown (**). Unas 130-160 palabras en 4 párrafos cortos (1: ambiente y gancho; 2: recepción y notas en IMDb/Rotten Tomatoes; 3: lo mejor sin spoilers; 4: pequeños peros). Añade al final una 5.ª línea exacta de valoración sobre 5 estrellas (★/☆): Guion ★★★★☆ · Ritmo ★★★★☆ · Audiovisual ★★★★☆ · Recom. ★★★★☆"
            "de" -> "Schreibe wie ein filmbegeisterter Freund auf dem Sofa: locker und natürlich auf Deutsch, ohne starre Überschriften oder Markdown-Fettung (**). Ca. 130-160 Wörter in 4 kurzen Absätzen (1: Stimmung; 2: IMDb/Rotten Tomatoes Konsens; 3: Stärken spoilerfrei; 4: Kritikpunkte). Füge am Ende eine 5. Zeile mit 5-Sterne-Wertung (★/☆) exakt in diesem Format hinzu: Story ★★★★☆ · Tempo ★★★★☆ · Bild/Ton ★★★★☆ · Fazit ★★★★☆"
            else -> "Write like a movie-loving friend chatting on the couch—warm, conversational English. No robotic labels, bullet points, or Markdown bold (**). Keep it crisp at 130-160 words across 4 short paragraphs: (1) vibe & appeal, (2) IMDb/Rotten Tomatoes reception, (3) what people love without spoiling twists, (4) honest caveats. Then add a 5th final line rating 4 dimensions out of 5 stars (★ and ☆) in this exact format: Story ★★★★☆ · Pacing ★★★★☆ · Visuals ★★★★☆ · Overall ★★★★☆"
        }

        return "Search for real audience reviews and ratings strictly for the exact work identified below (do NOT confuse with remakes, same-name titles, or movie/TV counterparts of different years or formats):\n" +
            buildExactMediaContext(item) +
            "\n\n$langInstruction"
    }

    private fun buildPersonBioPrompt(person: PersonRef, sampleWorks: List<EmbyItem>, lang: String): String {
        val role = person.type.ifBlank { "Actor / Filmmaker" }
        val knownFor = sampleWorks.take(5).mapNotNull { w ->
            val name = w.name.trim()
            if (name.isBlank()) null else {
                val y = w.year()
                if (y > 0) "$name ($y)" else name
            }
        }.joinToString(", ")

        val ctx = buildString {
            appendLine("- Name: ${person.name}")
            appendLine("- Role: $role")
            if (knownFor.isNotBlank()) appendLine("- Known Works in Library: $knownFor")
        }.trimEnd()

        val langInstruction = when (lang) {
            "zh" -> "请用人物志与维基百科人物导语结合的自然口语风格，用简体中文介绍这位演职员，不要使用生硬小标题或Markdown加粗(**)。总字数约280~340字，分为3个流畅自然段 + 末尾2~3条冷知识：\n第1段：出生年代/籍贯、职业定位与最鲜明的银幕气质或行业地位；\n第2段：成名脉络与3~5部高光代表作（附年份或代表性成就）；\n第3段：表演或创作风格的独特魅力；\n最后单独起行写2~3条真正有趣的幕后冷知识/Fun Facts，每条以「✦ 」开头、各占1行。"
            "zh-TW" -> "請用人物誌與維基百科導語結合的自然口語風格，用繁體中文介紹這位演職員，不要使用生硬小標題或Markdown粗體(**)。總字數約280~340字，分為3個自然段 + 末尾2~3條冷知識：\n第1段：出生年代/背景、職業定位與銀幕氣質；\n第2段：成名脈絡與3~5部高光代表作（附年份或成就）；\n第3段：表演或創作風格魅力；\n最後單獨起行寫2~3條有趣的幕後冷知識，每條以「✦ 」開頭、各佔1行。"
            "ja" -> "人物コラムとWikipediaの導入部を合わせたような親しみやすい日本語で、この人物を紹介してください。硬い見出しやMarkdown太字(**)は禁止。合計280〜340文字で、3つの自然な段落（1: 経歴・個性、2: 3〜5本の代表作と転機、3: 演技や演出の魅力）に続けて、最後に面白いトリビアを2〜3個、各行「✦ 」で始めて書いてください。"
            "es" -> "Presenta a esta figura del cine con el estilo cálido de un perfil biográfico y Wikipedia, sin títulos rígidos ni negritas Markdown (**). Unas 150-180 palabras en 3 párrafos fluidos (1: origen y presencia; 2: trayectoria y 3-5 obras clave con años; 3: estilo distintivo), seguidos al final por 2-3 datos curiosos reales, cada uno en su línea empezando por '✦ '."
            "de" -> "Stelle diese Film-Persönlichkeit im warmen Stil eines Porträts kombiniert mit Wikipedia-Einleitung vor, ohne starre Überschriften oder Markdown-Fettung (**). Ca. 150-180 Wörter in 3 flüssigen Absätzen (1: Herkunft & Ausstrahlung; 2: Karriere & 3-5 Schlüsselwerke mit Jahren; 3: charakteristischer Stil), gefolgt von 2-3 interessanten Fakten, jeweils in einer eigenen Zeile beginnend mit '✦ '."
            else -> "Write a warm, engaging profile blending magazine biography style with a crisp Wikipedia lead—no stiff headings or Markdown bold (**). Around 150-180 words in 3 flowing paragraphs: (1) background, persona, and stature; (2) breakthrough and 3-5 standout career works with years; (3) signature craft/style. Finish with 2-3 genuinely fun behind-the-scenes facts, each on its own line starting with '✦ '."
        }

        return "Search for accurate biographical information strictly for the person identified below (use the known works to disambiguate any same-name people):\n$ctx\n\n$langInstruction"
    }
}
