package com.auralis.music.data.network

import android.util.Log
import com.auralis.music.domain.model.AiTranslationSettings
import com.auralis.music.domain.model.LyricLine
import com.auralis.music.domain.model.LyricsData
import com.auralis.music.domain.lyrics.LyricsRomanizer
import com.auralis.music.domain.model.RomanizationScript
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object AiLyricsTranslator {

    private const val TAG = "AiLyricsTranslator"
    private val client = OkHttpClient.Builder().proxyAuthenticator(com.auralis.music.data.network.ContentProxy.authenticator)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    // In-memory cache keyed by "trackKey::targetLang::mode::provider"
    private val translationCache = ConcurrentHashMap<String, LyricsData>()

    /**
     * Translates a [LyricsData] track into target language while strictly preserving 1:1 line synchronization.
     */
    suspend fun translateLyrics(
        trackId: String,
        lyrics: LyricsData,
        settings: AiTranslationSettings
    ): LyricsData? = withContext(Dispatchers.IO) {
        val source = if (lyrics.lines.isNotEmpty()) lyrics else lyrics.copy(
            lines = lyrics.plainLyrics?.lines().orEmpty().map { LyricLine(time = 0L, text = it) }
        )
        if (source.lines.isEmpty()) return@withContext null

        val cacheKey = "${trackId}::${settings.targetLanguage}::${settings.translationMode}::${settings.provider}"
        // A track's lyrics can change within a session (cached copy first, then a network
        // upgrade). Reuse the cached translation only for the same line texts, and always put
        // it onto the lyrics being translated now, never return the earlier lyrics themselves.
        translationCache[cacheKey]?.let { cached ->
            applyTranslation(source, cached)?.let { return@withContext it }
        }

        try {
            val originalLines = source.lines
            val vocalIndices = originalLines.indices.filter {
                !originalLines[it].isInstrumental && originalLines[it].text.isNotBlank()
            }
            if (vocalIndices.isEmpty()) return@withContext null
            val linesText = vocalIndices.joinToString("\n") { originalLines[it].text.replace(Regex("[\\r\\n]+"), " ") }

            val transcription = isTranscriptionMode(settings.translationMode)
            val effectivePrompt = if (transcription) "You are an expert music phonetic transcription and romanization engine. Transliterate and transcribe the following song lyrics line-by-line into clean, natural Latin phonetic script (e.g. Hinglish for Hindi/Bhojpuri/Punjabi, Romaji for Japanese, Pinyin for Chinese, Revised Romanization for Korean). DO NOT translate the meaning into English words. Output ONLY the phonetic singing lyrics written in English letters so users can easily sing along. Maintain the exact same line count and line-by-line correspondence. Do not include markdown, explanations, or notes." else {
                val prompt = settings.systemPrompt.takeUnless {
                    it.isBlank() || it == AiTranslationSettings.DEFAULT_SYSTEM_PROMPT
                } ?: AiTranslationSettings.STANDARD_SYSTEM_PROMPT
                "$prompt\nTarget language: ${settings.targetLanguage}"
            }

            var translatedText: String? = null

            if (settings.provider == "Google Translate") {
                if (!transcription) translatedText =
                    translateWithGoogle(originalLines, settings.targetLanguage)?.joinToString("\n")
            } else if (settings.apiKey.isNotBlank()) {
                translatedText = try { when (settings.provider) {
                    "OpenRouter" -> callOpenAiCompatible(
                        baseUrl = if (settings.customBaseUrl.isNotBlank()) settings.customBaseUrl.trimEnd('/') else "https://openrouter.ai/api/v1",
                        model = settings.model.ifBlank { "google/gemini-2.5-flash-lite" },
                        linesText = linesText,
                        systemPrompt = effectivePrompt,
                        apiKey = settings.apiKey,
                        extraHeaders = mapOf(
                            "HTTP-Referer" to "https://github.com/Shreyanshh071/Auralis",
                            "X-Title" to "Auralis Music"
                        )
                    )
                    "OpenAI" -> callOpenAiCompatible(
                        baseUrl = "https://api.openai.com/v1",
                        model = settings.model.ifBlank { "gpt-4o-mini" },
                        linesText = linesText,
                        systemPrompt = effectivePrompt,
                        apiKey = settings.apiKey
                    )
                    "Perplexity" -> callOpenAiCompatible(
                        baseUrl = "https://api.perplexity.ai",
                        model = settings.model.ifBlank { "sonar" },
                        linesText = linesText,
                        systemPrompt = effectivePrompt,
                        apiKey = settings.apiKey
                    )
                    "Claude" -> callClaudeApi(linesText, effectivePrompt, settings)
                    "Gemini" -> callGeminiApi(linesText, effectivePrompt, settings)
                    "XAi" -> callOpenAiCompatible(
                        baseUrl = "https://api.x.ai/v1",
                        model = settings.model.ifBlank { "grok-2-latest" },
                        linesText = linesText,
                        systemPrompt = effectivePrompt,
                        apiKey = settings.apiKey
                    )
                    "Mistral" -> callOpenAiCompatible(
                        baseUrl = "https://api.mistral.ai/v1",
                        model = settings.model.ifBlank { "mistral-small-latest" },
                        linesText = linesText,
                        systemPrompt = effectivePrompt,
                        apiKey = settings.apiKey
                    )
                    "DeepL" -> if (transcription) null else callDeepLApi(originalLines.map { it.text }, settings)
                    "Custom" -> callOpenAiCompatible(
                        baseUrl = if (settings.customBaseUrl.isNotBlank()) settings.customBaseUrl.trimEnd('/') else "http://localhost:11434/v1",
                        model = settings.model.ifBlank { "default" },
                        linesText = linesText,
                        systemPrompt = effectivePrompt,
                        apiKey = settings.apiKey
                    )
                    else -> callOpenAiCompatible(
                        baseUrl = "https://openrouter.ai/api/v1",
                        model = settings.model.ifBlank { "google/gemini-2.5-flash-lite" },
                        linesText = linesText,
                        systemPrompt = effectivePrompt,
                        apiKey = settings.apiKey
                    )
                } } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Lyrics provider unavailable: ${e.message}")
                    null
                }
            }

            // Chat models often omit pauses, add stanza breaks or wrap the answer in Markdown.
            // Only restore the skipped slots when every vocal line has a matching response.
            if (settings.provider != "Google Translate" && settings.provider != "DeepL") {
                val vocals = translatedText?.trim()?.removePrefix("\uFEFF")
                    ?.replaceFirst(Regex("(?is)^<think>.*?</think>"), "")?.trim()
                    ?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                val rows = if (vocals.size >= 2 && vocals.first().startsWith("```") && vocals.last() == "```") {
                    vocals.subList(1, vocals.lastIndex)
                } else vocals
                translatedText = if (rows.size == vocalIndices.size) {
                    val aligned = MutableList(originalLines.size) { "" }
                    vocalIndices.forEachIndexed { i, index -> aligned[index] = rows[i] }
                    aligned.joinToString("\n")
                } else null
            }
            if (translatedText?.lines()?.size != originalLines.size) translatedText = null
            if (translatedText.isNullOrBlank() && transcription) {
                translatedText = withContext(Dispatchers.Default) {
                    val scripts = RomanizationScript.entries.toSet()
                    val japanese = originalLines.any { LyricsRomanizer.hasJapaneseKana(it.text) }
                    originalLines.joinToString("\n") { line ->
                        LyricsRomanizer.romanize(line.text, scripts, japanese) ?: line.text
                    }
                }
            }

            if (translatedText.isNullOrBlank()) return@withContext null

            val translatedLines = translatedText.lines().map { it.trim() }
            if (translatedLines.size != originalLines.size) return@withContext null

            val resultLines = mutableListOf<LyricLine>()
            for (i in originalLines.indices) {
                val orig = originalLines[i]
                val transText = if (i < translatedLines.size) translatedLines[i] else null
                val isDifferent = !transText.isNullOrBlank() && !transText.equals(orig.text, ignoreCase = true)
                // Only the translation is added; every other field (agent, background role,
                // end time) is the provider's and must survive translation untouched.
                resultLines.add(orig.copy(translatedText = if (isDifferent) transText else null))
            }

            if (resultLines.none { it.translatedText != null }) return@withContext null
            val translatedLyrics = source.copy(
                lines = resultLines,
                translatedPlainLyrics = resultLines.joinToString("\n") { it.translatedText.orEmpty() },
                translatedLanguage = if (transcription) "Romanized" else settings.targetLanguage
            )

            translationCache[cacheKey] = translatedLyrics
            translatedLyrics
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Translation error for provider ${settings.provider}: ${e.message}", e)
            null
        }
    }

    internal fun sameTranslationInput(source: LyricsData, other: LyricsData): Boolean =
        source.lines.size == other.lines.size && source.lines.indices.all { i ->
            val line = source.lines[i]
            val candidate = other.lines[i]
            line.text == candidate.text && line.isInstrumental == candidate.isInstrumental
        }

    // Playback can realign the same lyrics while a provider request is in flight.
    internal fun applyTranslation(source: LyricsData, translated: LyricsData): LyricsData? {
        if (!sameTranslationInput(source, translated)) return null
        return source.copy(
            lines = source.lines.mapIndexed { i, line -> line.copy(translatedText = translated.lines[i].translatedText) },
            translatedPlainLyrics = translated.translatedPlainLyrics,
            translatedLanguage = translated.translatedLanguage
        )
    }

    internal fun isTranscriptionMode(mode: String): Boolean =
        mode.equals("Transcription", ignoreCase = true) || mode.contains("romaniz", ignoreCase = true) ||
            mode.contains("romanis", ignoreCase = true) || mode.contains("transliter", ignoreCase = true)

    private suspend fun translateWithGoogle(lines: List<LyricLine>, language: String): List<String>? {
        val separator = " |*| "
        val result = mutableListOf<String>()
        var anyTranslated = false
        for (batch in lines.chunked(8)) {
            val originals = batch.map { if (it.isInstrumental) "" else it.text }
            val indexes = originals.indices.filter { originals[it].isNotBlank() }
            val requestLines = indexes.map(originals::get)
            val joined = requestLines.joinToString(separator)
            val grouped = if (requestLines.isNotEmpty() && joined.length <= 700 && requestLines.none { "|*|" in it }) {
                callFreeGoogleTranslate(joined, language)?.split("|*|")?.map { it.trim() }
                    ?.takeIf { it.size == requestLines.size && it.none { line -> line.isBlank() } }
            } else null
            val translated = grouped ?: coroutineScope {
                requestLines.chunked(3).flatMap { group ->
                    group.map { line -> async { callFreeGoogleTranslate(line, language) } }.awaitAll()
                }
            }
            val output = batch.map { it.text }.toMutableList()
            indexes.forEachIndexed { index, lineIndex ->
                val line = translated[index]?.replace(Regex("[\\r\\n]+"), " ")?.trim()
                if (!line.isNullOrBlank() && line != output[lineIndex]) {
                    output[lineIndex] = line
                    anyTranslated = true
                }
            }
            result += output
            if (!anyTranslated && translated.isNotEmpty() && translated.all { it == null }) break
        }
        return result.takeIf { anyTranslated && it.size == lines.size }
    }

    private fun callFreeGoogleTranslate(linesText: String, targetLanguage: String): String? {
        try {
            val langCode = when (targetLanguage.lowercase().trim()) {
                "english", "english (us)", "english (uk)", "en" -> "en"
                "hindi", "hi" -> "hi"
                "spanish", "es" -> "es"
                "french", "fr" -> "fr"
                "german", "de" -> "de"
                "japanese", "ja" -> "ja"
                "korean", "ko" -> "ko"
                "chinese", "chinese (simplified)", "zh" -> "zh-CN"
                "chinese (traditional)" -> "zh-TW"
                "bhojpuri", "bho" -> "bho"
                "punjabi", "pa" -> "pa"
                "tamil", "ta" -> "ta"
                "telugu", "te" -> "te"
                "russian" -> "ru"
                "italian" -> "it"
                "portuguese" -> "pt"
                "arabic" -> "ar"
                "bengali" -> "bn"
                "marathi" -> "mr"
                "urdu" -> "ur"
                "indonesian" -> "id"
                "turkish" -> "tr"
                "vietnamese" -> "vi"
                else -> return null
            }
            val encoded = java.net.URLEncoder.encode(linesText, "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$langCode&dt=t&q=$encoded"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0")
                .build()
            val call = client.newCall(request)
            call.timeout().timeout(8, TimeUnit.SECONDS)
            call.execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                val rootArray = JSONArray(body)
                val sentencesArray = rootArray.optJSONArray(0) ?: return null
                val sb = StringBuilder()
                for (i in 0 until sentencesArray.length()) {
                    val sentence = sentencesArray.optJSONArray(i)
                    val trans = sentence?.optString(0)
                    if (!trans.isNullOrBlank()) {
                        sb.append(trans)
                    }
                }
                return sb.toString()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Free translate error: ${e.message}")
            return null
        }
    }

    private fun callOpenAiCompatible(
        baseUrl: String,
        model: String,
        linesText: String,
        systemPrompt: String,
        apiKey: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): String? {
        val endpoint = "${baseUrl.trimEnd('/')}/chat/completions"

        val jsonBody = JSONObject().apply {
            put("model", model)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", linesText)
                })
            })
            put("temperature", 0.3)
        }

        val reqBuilder = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer ${apiKey.trim()}")

        extraHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }

        val request = reqBuilder
            .post(jsonBody.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            Log.w(TAG, "Translation HTTP ${response.code}")
            response.close()
            return null
        }

        val respStr = response.body?.string() ?: return null
        val respJson = JSONObject(respStr)
        val choices = respJson.optJSONArray("choices") ?: return null
        if (choices.length() == 0) return null

        val message = choices.getJSONObject(0).optJSONObject("message")
        return when (val content = message?.opt("content")) {
            is String -> content
            is JSONArray -> (0 until content.length()).mapNotNull { i ->
                content.optJSONObject(i)?.optString("text")?.takeIf { it.isNotBlank() }
            }.joinToString("\n")
            else -> null
        }
    }

    private fun callClaudeApi(
        linesText: String,
        systemPrompt: String,
        settings: AiTranslationSettings
    ): String? {
        val endpoint = "https://api.anthropic.com/v1/messages"
        val model = settings.model.ifBlank { "claude-3-5-haiku-20241022" }

        val jsonBody = JSONObject().apply {
            put("model", model)
            put("max_tokens", 4096)
            put("system", systemPrompt)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", linesText)
                })
            })
            put("temperature", 0.3)
        }

        val request = Request.Builder()
            .url(endpoint)
            .header("x-api-key", settings.apiKey.trim())
            .header("anthropic-version", "2023-06-01")
            .post(jsonBody.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            Log.w(TAG, "Claude HTTP ${response.code}: ${response.body?.string()}")
            return null
        }

        val respStr = response.body?.string() ?: return null
        val respJson = JSONObject(respStr)
        val contentArr = respJson.optJSONArray("content") ?: return null
        if (contentArr.length() == 0) return null

        return contentArr.getJSONObject(0).optString("text")
    }

    private fun callGeminiApi(
        linesText: String,
        systemPrompt: String,
        settings: AiTranslationSettings
    ): String? {
        val model = settings.model.ifBlank { "gemini-2.5-flash" }.removePrefix("google/")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=${settings.apiKey.trim()}"

        val jsonBody = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().apply {
                    put(JSONObject().put("text", systemPrompt))
                })
            })
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", linesText))
                    })
                })
            })
        }

        val request = Request.Builder()
            .url(url)
            .post(jsonBody.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val response = client.newCall(request).execute()
        if (!response.isSuccessful) return null

        val respStr = response.body?.string() ?: return null
        val respJson = JSONObject(respStr)
        val candidates = respJson.optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null

        val content = candidates.getJSONObject(0).optJSONObject("content")
        val parts = content?.optJSONArray("parts") ?: return null
        if (parts.length() == 0) return null

        return parts.getJSONObject(0).optString("text")
    }

    private fun callDeepLApi(
        lines: List<String>,
        settings: AiTranslationSettings
    ): String? {
        val isFree = settings.apiKey.trim().endsWith(":fx")
        val endpoint = if (isFree) "https://api-free.deepl.com/v2/translate" else "https://api.deepl.com/v2/translate"

        val langCode = when (settings.targetLanguage.lowercase()) {
            "english (us)" -> "EN-US"
            "english (uk)" -> "EN-GB"
            "spanish" -> "ES"
            "french" -> "FR"
            "german" -> "DE"
            "japanese" -> "JA"
            "korean" -> "KO"
            "chinese (simplified)", "chinese" -> "ZH"
            "russian" -> "RU"
            "italian" -> "IT"
            "portuguese" -> "PT-BR"
            else -> "EN-US"
        }

        val jsonBody = JSONObject().apply {
            put("text", JSONArray(lines))
            put("target_lang", langCode)
        }

        val request = Request.Builder()
            .url(endpoint)
            .header("Authorization", "DeepL-Auth-Key ${settings.apiKey.trim()}")
            .post(jsonBody.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val response = client.newCall(request).execute()
        if (!response.isSuccessful) return null

        val respStr = response.body?.string() ?: return null
        val respJson = JSONObject(respStr)
        val translations = respJson.optJSONArray("translations") ?: return null

        val outLines = mutableListOf<String>()
        for (i in 0 until translations.length()) {
            outLines.add(translations.getJSONObject(i).optString("text"))
        }
        return outLines.joinToString("\n")
    }

    fun clearCache() {
        translationCache.clear()
    }
}
