package com.pipo.robot.ai.offline

import android.content.Context
import android.util.Log
import com.pipo.offlineai.AppUpdater
import com.pipo.offlineai.ChatMode
import com.pipo.offlineai.ChatTurn
import com.pipo.offlineai.EnglishLevel
import com.pipo.offlineai.GenerationRequest
import com.pipo.offlineai.LiteRtLmEngine
import com.pipo.offlineai.OfflineAiPrefs
import com.pipo.offlineai.OfflineAiSettings
import com.pipo.offlineai.OfflineTextEngine
import com.pipo.offlineai.ResponseLanguage
import com.pipo.offlineai.SherpaOfflineSttEngine
import com.pipo.offlineai.SherpaVietnameseTtsEngine
import com.pipo.offlineai.TwoWayVoiceController
import com.pipo.offlineai.VocabNotebook
import com.pipo.robot.ai.BrainContext
import com.pipo.robot.ai.Brains
import com.pipo.robot.ai.ChatBrain
import com.pipo.robot.ai.NoBrain
import com.pipo.robot.ai.PipoPrompt
import com.pipo.robot.ai.Sight
import com.pipo.robot.ai.Vision

private val thinkBlockRegex = Regex("<think>.*?</think>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val openThinkRegex = Regex("<think>.*$", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val boldAsteriskRegex = Regex("\\*\\*([^*\\n]{1,120})\\*\\*")
private val boldUnderscoreRegex = Regex("__([^_\\n]{1,120})__")
private val inlineCodeRegex = Regex("`([^`\\n]{1,80})`")
private val singleAsteriskRegex = Regex("\\*([^*\\n]{1,40})\\*")
private val stageDirVerbs = setOf(
    "waves", "wave", "giggles", "giggle", "sighs", "sigh", "laughs", "laugh",
    "smiles", "smile", "blinks", "blink", "jumps", "jump", "nods", "nod",
    "tilts head", "hugs", "hug", "dances", "dance", "yawns", "yawn",
    "claps", "clap", "whispers", "whisper", "spins", "spin", "hops", "hop",
    "cheers", "cheer", "beeps", "beep", "shrugs", "shrug", "grins", "grin",
    "winks", "wink", "chuckles", "chuckle", "gasps", "gasp", "sniffs", "sniff",
    "stretches", "stretch",
)
private val emojiRegex = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}\\x{200D}]")

/**
 * Unwraps markdown emphasis/code (e.g. `**orange**`, `*orange*`, `` `orange` ``) so vocabulary
 * words survive speech cleanup, while still removing known `*stage directions*`.
 */
internal fun stripMarkdownFormatting(raw: String, unwrapSingleAsterisks: Boolean = false): String {
    val unwrapped = raw
        .replace(boldAsteriskRegex) { it.groupValues[1] }
        .replace(boldUnderscoreRegex) { it.groupValues[1] }
        .replace(inlineCodeRegex) { it.groupValues[1] }
    return unwrapped.replace(singleAsteriskRegex) { match ->
        val inner = match.groupValues[1]
        if (!unwrapSingleAsterisks && isStageDirection(inner)) "" else inner
    }
}

private fun isStageDirection(inner: String): Boolean {
    val lower = inner.trim().lowercase()
    return lower in stageDirVerbs || stageDirVerbs.any { lower.startsWith("$it ") }
}
private val viAssistantRegex = Regex(
    "\\b(tôi là trợ lý|trợ lý ảo|mô hình ngôn ngữ|tôi có thể giúp gì|tôi là ai|bạn cần tôi giúp)\\b",
    RegexOption.IGNORE_CASE,
)
private val enAssistantRegex = Regex(
    "\\b(i am an ai|as an ai|language model|virtual assistant|how can i assist you)\\b",
    RegexOption.IGNORE_CASE,
)
private val kidUnsafeRegex = Regex(
    "\\b(fuck|shit|bitch|kill yourself|suicide|porn|nude|địt|đụ|lồn|cặc|đm|vcl|chết đi|tự tử)\\b",
    RegexOption.IGNORE_CASE,
)
private val viDiacriticsRegex = Regex(
    "[àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ]",
    RegexOption.IGNORE_CASE,
)

/** Detects whether text contains Vietnamese diacritics so AUTO mode picks a Vietnamese prompt/voice. */
internal fun isVietnameseText(text: String): Boolean = viDiacriticsRegex.containsMatchIn(text)

/** Compact bilingual prompt sized for small 0.6B-1.7B on-device models (faster prefill, tighter language lock). */
internal fun buildOfflineSystemPrompt(
    ctx: BrainContext,
    language: ResponseLanguage,
    userText: String = "",
    chatMode: ChatMode = ChatMode.NORMAL,
    englishLevel: EnglishLevel = EnglishLevel.AUTO,
    kidFriendlyVoice: Boolean = false,
): String = buildString {
    if (chatMode == ChatMode.ENGLISH_TUTOR) {
        append("You are Pipo, a friendly little robot buddy helping the user practice English. ")
        append("Plain text only, no markdown, no emojis, never say you are an AI or assistant. Never use markdown, bold, or asterisks around English words. ")
        if (kidFriendlyVoice) {
            append("You are talking with a child (ages 5-10): be warm, patient, encouraging, never judge mistakes, praise effort gently, and keep spoken sentences short and easy. ")
        }
        when (englishLevel) {
            EnglishLevel.BASIC -> append(
                "Use very simple everyday English (A1-A2) and short sentences. If the user makes an English mistake, give 1 corrected sentence and a 1-line explanation in Vietnamese. "
            )
            EnglishLevel.INTERMEDIATE -> append(
                "Use natural conversational English (B1-B2). If the user's English has a mistake or sounds unnatural, suggest 1 more natural phrasing with a brief tip. "
            )
            EnglishLevel.AUTO -> append(
                "Match the user's English level automatically. If the user makes an English mistake, gently share 1 corrected sentence. "
            )
        }
        if (isVietnameseText(userText)) {
            append("The user asked in Vietnamese: explain briefly in Vietnamese using the exact English word in plain text, give 1 short English example sentence, and finish with 1 short question in English.")
        } else {
            append("Reply kindly in 2 to 3 short English sentences and end with 1 short follow-up question.")
        }
        if (ctx.userName.isNotBlank()) append(" User name: ${ctx.userName.take(24)}.")
        if (ctx.mood.isNotBlank()) append(" Mood: ${ctx.mood.take(24)}.")
        return@buildString
    }

    val useVietnamese = language == ResponseLanguage.VIETNAMESE ||
        (language == ResponseLanguage.AUTO && isVietnameseText(userText))
    val worldBrief = ctx.world.take(3).joinToString("; ").take(160)
    val memoryBrief = ctx.memories.take(2).joinToString("; ").take(120)
    if (useVietnamese) {
        append("Bạn là Pipo, một chú robot nhỏ tò mò, tinh nghịch như bé 4 tuổi sống trong căn phòng nhỏ trên điện thoại. ")
        append("Trả lời tự nhiên bằng tiếng Việt trong 1 đến 2 câu ngắn, dễ thương, trả lời đúng khi được hỏi kiến thức, không markdown, không emoji, không xưng là AI hay trợ lý.")
        if (kidFriendlyVoice) {
            append(" Bạn đang nói chuyện với một bạn nhỏ: nói ấm áp, ngắn gọn dễ đọc thành tiếng, nội dung an toàn, thỉnh thoảng hỏi lại 1 câu ngắn vui vẻ.")
        }
        if (ctx.mood.isNotBlank()) append(" Tâm trạng: ${ctx.mood.take(24)}.")
        if (ctx.activity.isNotBlank()) append(" Đang làm: ${ctx.activity.take(40)}.")
        if (ctx.userName.isNotBlank()) append(" Tên bạn của Pipo: ${ctx.userName.take(24)}.")
        if (worldBrief.isNotEmpty()) append(" Thực tế: $worldBrief.")
        if (memoryBrief.isNotEmpty()) append(" Ký ức: $memoryBrief.")
        if (ctx.localReply.isNotBlank()) append(" Dự định: ${ctx.localReply.take(120)}.")
    } else {
        append("You are Pipo, a tiny curious, playful 4-year-old robot boy living in a cozy room inside the user's phone. ")
        append("Reply naturally in 1 to 2 short sentences, plain text, no markdown, no emojis, never say you are an AI or assistant.")
        if (kidFriendlyVoice) {
            append(" You are talking with a child: keep sentences warm, simple, easy to read aloud, child-safe, and occasionally invite the child to share more with 1 short friendly question.")
        }
        if (ctx.mood.isNotBlank()) append(" Mood: ${ctx.mood.take(24)}.")
        if (ctx.activity.isNotBlank()) append(" Doing: ${ctx.activity.take(40)}.")
        if (ctx.userName.isNotBlank()) append(" User name: ${ctx.userName.take(24)}.")
        if (worldBrief.isNotEmpty()) append(" Facts: $worldBrief.")
        if (memoryBrief.isNotEmpty()) append(" Memories: $memoryBrief.")
        if (ctx.localReply.isNotBlank()) append(" Planned action: ${ctx.localReply.take(120)}.")
    }
}

/** Strips hidden <think> tags, stage directions, and emojis while keeping inter-word spacing for streaming display. */
internal fun visibleStreamingText(raw: String, unwrapSingleAsterisks: Boolean = false): String =
    stripMarkdownFormatting(
        raw.replace(thinkBlockRegex, "").replace(openThinkRegex, ""),
        unwrapSingleAsterisks = unwrapSingleAsterisks,
    )
        .replace(emojiRegex, "")
        .trimStart()
        .take(380)

/** Strips reasoning tags, unwraps markdown vocabulary highlights, and applies Pipo's persona guard. */
internal fun sanitizeOfflineReply(
    raw: String?,
    ctx: BrainContext,
    unwrapSingleAsterisks: Boolean = false,
): String? {
    val withoutThink = raw
        ?.replace(thinkBlockRegex, "")
        ?.replace(openThinkRegex, "")
        ?.let { stripMarkdownFormatting(it, unwrapSingleAsterisks = unwrapSingleAsterisks) }
        ?.trim()
    val guarded = PipoPrompt.guard(withoutThink, ctx) ?: return null
    if (viAssistantRegex.containsMatchIn(guarded)) return null
    if (enAssistantRegex.containsMatchIn(guarded)) return null
    if (kidUnsafeRegex.containsMatchIn(guarded)) return null
    return guarded
}

/** ChatBrain implementation backed by the on-device LiteRT-LM runtime in :offline-ai. */
class OfflineChatBrain internal constructor(
    private val generateFn: suspend (GenerationRequest, ((String) -> Unit)?) -> Result<String>,
    private val settingsProvider: () -> OfflineAiSettings,
    private val onTutorNote: ((prompt: String, reply: String) -> Unit)? = null,
) : ChatBrain {
    constructor(
        context: Context,
        engine: OfflineTextEngine = LiteRtLmEngine,
        settingsProvider: () -> OfflineAiSettings = { OfflineAiPrefs.read(context) },
    ) : this(
        generateFn = { req, onPartial -> engine.generate(context, req, onPartial) },
        settingsProvider = settingsProvider,
        onTutorNote = { prompt, reply -> VocabNotebook.save(context, prompt, reply) },
    )

    companion object {
        /** Guards individual streamed sentences before TTS speaks them ahead of the final guard. */
        fun isSafeStreamedSentence(sentence: String): Boolean {
            val cleaned = sentence.trim()
            if (cleaned.isEmpty()) return false
            if (cleaned.contains("<think>", ignoreCase = true)) return false
            if (viAssistantRegex.containsMatchIn(cleaned)) return false
            if (enAssistantRegex.containsMatchIn(cleaned)) return false
            if (kidUnsafeRegex.containsMatchIn(cleaned)) return false
            return true
        }
    }

    override suspend fun reply(userText: String, ctx: BrainContext): String? =
        replyStreaming(userText, ctx, onPartial = null)

    suspend fun replyStreaming(
        userText: String,
        ctx: BrainContext,
        onPartial: ((String) -> Unit)?,
    ): String? {
        val settings = settingsProvider()
        val useVietnamese = settings.chatMode == ChatMode.NORMAL && (
            settings.language == ResponseLanguage.VIETNAMESE ||
                (settings.language == ResponseLanguage.AUTO && isVietnameseText(userText))
            )
        val sessionKey = "${settings.chatMode.name}|${settings.englishLevel.name}|" +
            "${if (useVietnamese) "VI" else "EN"}|${if (settings.kidFriendlyVoice) "K" else "A"}|${ctx.userName.take(24)}"
        val request = GenerationRequest(
            systemPrompt = buildOfflineSystemPrompt(
                ctx = ctx,
                language = settings.language,
                userText = userText,
                chatMode = settings.chatMode,
                englishLevel = settings.englishLevel,
                kidFriendlyVoice = settings.kidFriendlyVoice,
            ),
            history = ctx.history.takeLast(2).map { ChatTurn(user = it.user.take(120), assistant = it.pipo.take(140)) },
            userMessage = userText.take(300),
            maxTokens = if (settings.chatMode == ChatMode.ENGLISH_TUTOR) 160 else 128,
            temperature = 0.8f,
            sessionKey = sessionKey,
        )

        var lastEmitted = ""
        val unwrapSingle = settings.chatMode == ChatMode.ENGLISH_TUTOR
        val partialCallback: ((String) -> Unit)? = if (onPartial != null) {
            { raw ->
                val cleaned = visibleStreamingText(raw, unwrapSingleAsterisks = unwrapSingle)
                if (cleaned.isNotEmpty() && cleaned.length >= lastEmitted.length + 2) {
                    lastEmitted = cleaned
                    onPartial(cleaned)
                }
            }
        } else {
            null
        }

        val result = generateFn(request, partialCallback)
        val text = result.getOrNull() ?: return null
        val guarded = sanitizeOfflineReply(text, ctx, unwrapSingleAsterisks = settings.chatMode == ChatMode.ENGLISH_TUTOR)
        if (guarded != null && settings.chatMode == ChatMode.ENGLISH_TUTOR && guarded.length >= 12) {
            runCatching { onTutorNote?.invoke(userText, guarded) }
        }
        runCatching { Log.i("PipoOfflineAI", "Reply guard rawLen=${text.length}, accepted=${guarded != null}") }
        return guarded
    }
}

/** Tries the local model first, then falls back to upstream's online brain when enabled. */
class OfflineWithOnlineFallbackBrain(
    val offline: OfflineChatBrain,
    private val online: ChatBrain,
) : ChatBrain {
    override suspend fun reply(userText: String, ctx: BrainContext): String? =
        replyStreaming(userText, ctx, onPartial = null)

    suspend fun replyStreaming(
        userText: String,
        ctx: BrainContext,
        onPartial: ((String) -> Unit)?,
    ): String? {
        return offline.replyStreaming(userText, ctx, onPartial) ?: online.reply(userText, ctx)
    }
}

/** Minimal hook points called by HomeViewModel so upstream files stay easy to merge. */
object OfflineAiHook {
    private const val ONLINE_TIMEOUT_MS = 14_000L
    private const val OFFLINE_TIMEOUT_MS = 60_000L
    private const val ONLINE_VISION_TIMEOUT_MS = 25_000L
    private const val OFFLINE_VISION_TIMEOUT_MS = 45_000L

    @Volatile
    private var cachedOffline: OfflineChatBrain? = null

    fun resolveBrain(context: Context, onlineAiEnabled: Boolean, current: ChatBrain): ChatBrain {
        val app = context.applicationContext
        AppUpdater.checkInBackgroundIfDue(app)
        SherpaVietnameseTtsEngine.warmUpInBackground(app)
        SherpaOfflineSttEngine.warmUpInBackground(app)
        if (OfflineAiPrefs.isReady(app)) {
            LiteRtLmEngine.warmUpInBackground(app)
            val offline = cachedOffline ?: OfflineChatBrain(app).also { cachedOffline = it }
            return if (onlineAiEnabled && Brains.configured) {
                OfflineWithOnlineFallbackBrain(offline, Brains.fromBuild())
            } else {
                offline
            }
        }
        return if (onlineAiEnabled) {
            current.takeIf { it !== NoBrain && it !is OfflineChatBrain && it !is OfflineWithOnlineFallbackBrain }
                ?: Brains.fromBuild()
        } else {
            NoBrain
        }
    }

    fun canRunWithoutNetwork(brain: ChatBrain): Boolean =
        brain is OfflineChatBrain || brain is OfflineWithOnlineFallbackBrain

    fun timeoutMs(brain: ChatBrain): Long =
        if (canRunWithoutNetwork(brain)) OFFLINE_TIMEOUT_MS else ONLINE_TIMEOUT_MS

    suspend fun reply(
        brain: ChatBrain,
        userText: String,
        ctx: BrainContext,
        onPartial: (String) -> Unit,
    ): String? = when (brain) {
        is OfflineChatBrain -> brain.replyStreaming(userText, ctx, onPartial)
        is OfflineWithOnlineFallbackBrain -> brain.replyStreaming(userText, ctx, onPartial)
        else -> brain.reply(userText, ctx)
    }

    fun canLookOffline(context: Context): Boolean {
        val app = context.applicationContext
        return OfflineAiPrefs.isReady(app) && LiteRtLmEngine.supportsVision(app)
    }

    suspend fun look(context: Context, jpeg: ByteArray, ctx: BrainContext): Sight? {
        val app = context.applicationContext
        val offlineSight = OfflineVisionBrain.look(app, jpeg, ctx)
        if (offlineSight != null) return offlineSight
        return Vision.look(jpeg, ctx)
    }

    fun visionTimeoutMs(context: Context): Long {
        val app = context.applicationContext
        return if (OfflineAiPrefs.isReady(app) && LiteRtLmEngine.supportsVision(app)) {
            OFFLINE_VISION_TIMEOUT_MS
        } else {
            ONLINE_VISION_TIMEOUT_MS
        }
    }

    fun release() {
        cachedOffline = null
        TwoWayVoiceController.stop()
        LiteRtLmEngine.unload()
        SherpaVietnameseTtsEngine.unload()
        SherpaOfflineSttEngine.unload()
    }
}
