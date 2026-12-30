package com.pipo.robot.ai.offline

import android.content.Context
import android.util.Log
import com.pipo.offlineai.LiteRtLmEngine
import com.pipo.offlineai.OfflineAiPrefs
import com.pipo.offlineai.OfflineTextEngine
import com.pipo.offlineai.ResponseLanguage
import com.pipo.robot.ai.BrainContext
import com.pipo.robot.ai.Sight
import com.pipo.robot.ai.Vision

/** On-device multimodal vision adapter for "Pipo, look!" backed by LiteRT-LM. */
object OfflineVisionBrain {
    private const val TAG = "PipoOfflineAI"
    private val thinkRegex = Regex("<think>.*?</think>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val openThinkRegex = Regex("<think>.*$", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

    internal fun buildOfflineVisionPrompt(ctx: BrainContext, language: ResponseLanguage): String = buildString {
        if (language == ResponseLanguage.VIETNAMESE) {
            append("Bạn là Pipo, một chú robot nhỏ tò mò như bé 4 tuổi đang xem ảnh người dùng chụp. ")
            append("Không nhận dạng tên tuổi hay bình luận ngoại hình con người. ")
            append("Trả lời ngắn gọn 1-2 câu tiếng Việt, ưu tiên JSON: {\"line\":\"...\",\"summary\":\"...\",\"tags\":[...]} với tag thuộc: ")
            append(Vision.vocabulary.take(18).joinToString(", "))
        } else {
            append("You are Pipo, a curious little 4-year-old robot boy looking at a photo. ")
            append("Never identify people or comment on anyone's looks. ")
            append("React in 1-2 short sentences, preferably compact JSON: {\"line\":\"...\",\"summary\":\"4-6 words\",\"tags\":[...]} using tags from: ")
            append(Vision.vocabulary.take(18).joinToString(", "))
        }
        if (ctx.userName.isNotBlank()) append(". Friend: ${ctx.userName.take(24)}")
    }

    internal fun parseOfflineSight(raw: String?, ctx: BrainContext): Sight? {
        val cleaned = raw
            ?.replace(thinkRegex, "")
            ?.replace(openThinkRegex, "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null

        // Prefer structured JSON when the multimodal model obeys the schema.
        Vision.parse(cleaned, ctx)?.let { return it }

        // Small vision models often answer in plain prose; still salvage a safe line and world tags.
        val line = sanitizeOfflineReply(cleaned, ctx.copy(memories = listOf("seeing a photo"))) ?: return null
        val lower = line.lowercase()
        val matchedTags = Vision.vocabulary
            .filter { tag -> Regex("\\b${Regex.escape(tag)}\\b").containsMatchIn(lower) }
            .take(4)
            .toSet()
        return Sight(line = line, tags = matchedTags, summary = line.take(60))
    }

    suspend fun look(
        context: Context,
        jpeg: ByteArray,
        ctx: BrainContext,
        engine: OfflineTextEngine = LiteRtLmEngine,
    ): Sight? {
        if (!OfflineAiPrefs.isReady(context) || !engine.supportsVision(context)) return null
        val settings = OfflineAiPrefs.read(context)
        val userPrompt = if (settings.language == ResponseLanguage.VIETNAMESE) {
            "Nhìn này! Cậu thấy gì trong ảnh?"
        } else {
            "Look! What do you see in this photo?"
        }
        val raw = engine.generateWithImage(
            context = context,
            systemPrompt = buildOfflineVisionPrompt(ctx, settings.language),
            userPrompt = userPrompt,
            imageBytes = jpeg,
            maxTokens = 160,
        ).getOrNull() ?: return null
        val sight = parseOfflineSight(raw, ctx)
        runCatching {
            Log.i(TAG, "Offline vision parsed=${sight != null}, tags=${sight?.tags?.size ?: 0}")
        }
        return sight
    }
}
