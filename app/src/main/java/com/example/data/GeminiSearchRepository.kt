package com.example.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

private const val AI_TAG = "GeminiSearchRepo"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class GroundingWebSource(
    val title: String,
    val uri: String
)

data class GroundedAiResult(
    val text: String,
    val sources: List<GroundingWebSource>,
    val searchEntryPointHtml: String?
)

sealed interface GroundedStreamEvent {
    data class Chunk(val accumulatedText: String) : GroundedStreamEvent
    data class Completed(val result: GroundedAiResult) : GroundedStreamEvent
}

class GeminiSearchRepository {

    private fun createGroundedModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "You are the XMARKETS AI Research & Safaricom Daraja Desk (Molo, Kenya). " +
                        "Always use Google Search grounding when answering questions about live USD/KES exchange rates, " +
                        "Kenya CBK financial news, Forex market conditions, or Safaricom Daraja / M-Pesa API specifications. " +
                        "Be concise, factual, and cite verifiable figures cleanly."
                )
            },
            tools = listOf(Tool.googleSearch())
        )

    // Lazy initialization ensures FirebaseApp & App Check are ready before first inference.
    private val primaryModel by lazy {
        createGroundedModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        createGroundedModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(AI_TAG, "Primary gemini-4-hydrogen timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(AI_TAG, "Primary gemini-4-hydrogen hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    private fun extractGroundingData(
        response: GenerateContentResponse?
    ): Pair<List<GroundingWebSource>, String?> {
        val groundingMetadata = response?.candidates?.firstOrNull()?.groundingMetadata
        val searchEntryPointHtml = groundingMetadata?.searchEntryPoint?.renderedContent
        val sources = groundingMetadata?.groundingChunks
            ?.mapNotNull { chunk ->
                val web = chunk.web
                val title = web?.title?.trim().orEmpty()
                val uri = web?.uri?.trim().orEmpty()
                if (uri.isNotBlank()) {
                    GroundingWebSource(
                        title = title.ifBlank { uri },
                        uri = uri
                    )
                } else {
                    null
                }
            }
            ?.distinctBy { it.uri }
            .orEmpty()
        return sources to searchEntryPointHtml
    }

    fun streamGroundedQuery(prompt: String): Flow<GroundedStreamEvent> = flow {
        val result = runWithFallback { model ->
            val accumulated = StringBuilder()
            var lastSources: List<GroundingWebSource> = emptyList()
            var lastEntryPointHtml: String? = null

            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    emit(GroundedStreamEvent.Chunk(accumulated.toString()))
                }
                val (chunkSources, chunkHtml) = extractGroundingData(chunk)
                if (chunkSources.isNotEmpty()) {
                    lastSources = (lastSources + chunkSources).distinctBy { it.uri }
                }
                if (!chunkHtml.isNullOrBlank()) {
                    lastEntryPointHtml = chunkHtml
                }
            }
            GroundedAiResult(
                text = accumulated.toString(),
                sources = lastSources,
                searchEntryPointHtml = lastEntryPointHtml
            )
        }
        emit(GroundedStreamEvent.Completed(result))
    }

    suspend fun fetchLiveUsdKesRate(): Result<Pair<Double, GroundedAiResult>> {
        return try {
            val response = runWithFallback { model ->
                model.generateContent(
                    "Search Google for today's live USD to KES (US Dollar to Kenyan Shilling) exchange rate. " +
                        "Start your reply with `RATE: <number>` (e.g. `RATE: 129.50`) on the first line, " +
                        "followed by one brief sentence citing today's market context."
                )
            }
            val text = response.text.orEmpty()
            val (sources, html) = extractGroundingData(response)
            val rateMatch = Regex("""RATE:\s*([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE)
                .find(text)
                ?: Regex("""\b(1[0-9]{2}(?:\.[0-9]{1,4})?)\b""").find(text)
            val parsedRate = rateMatch?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                ?: throw IllegalStateException("Could not parse live USD/KES rate from response: $text")
            Result.success(
                parsedRate to GroundedAiResult(
                    text = text,
                    sources = sources,
                    searchEntryPointHtml = html
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(AI_TAG, "Failed to fetch live USD/KES rate", e)
            Result.failure(e)
        }
    }
}
