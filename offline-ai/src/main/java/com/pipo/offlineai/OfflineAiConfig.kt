package com.pipo.offlineai

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import kotlin.math.roundToInt

const val MIN_SPEECH_RATE = 0.5f
const val MAX_SPEECH_RATE = 3.0f
const val SPEECH_RATE_STEP = 0.1f
const val DEFAULT_SPEECH_RATE = 1.0f

/** Clamps and snaps speech speed to the supported 0.5x..3.0x range in 0.1 steps. */
fun snapSpeechRate(raw: Float): Float =
    ((raw.coerceIn(MIN_SPEECH_RATE, MAX_SPEECH_RATE) * 10f).roundToInt() / 10f)

enum class Accelerator(val label: String) {
    GPU("GPU"),
    CPU("CPU"),
}

enum class ResponseLanguage(val label: String) {
    AUTO("Auto (EN / VI)"),
    VIETNAMESE("Tiếng Việt"),
    ENGLISH("English"),
}

enum class VoiceInputLanguage(val label: String, val shortLabel: String) {
    AUTO("Tự động", "Auto"),
    VIETNAMESE("Tiếng Việt", "VN"),
    ENGLISH("English", "EN"),
}

enum class ChatMode(val label: String) {
    NORMAL("Pipo thường"),
    ENGLISH_TUTOR("Luyện tiếng Anh"),
}

enum class EnglishLevel(val label: String) {
    AUTO("Tự điều chỉnh"),
    BASIC("Cơ bản"),
    INTERMEDIATE("Trung cấp"),
}

enum class VietnameseTtsEngine(val label: String) {
    AUTO("Tự động"),
    NEURAL_OFFLINE("Neural offline"),
    ANDROID_TTS("Hệ thống"),
}

enum class VietnameseVoiceStyle(val label: String) {
    CUTE_ROBOT("Bé robot dễ thương"),
    PLAYFUL_BOY("Bé trai tinh nghịch"),
    NATURAL("Tự nhiên"),
}

enum class VietnameseSpeechPace(val label: String, val multiplier: Float) {
    SLOW("Chậm rãi", 0.88f),
    NORMAL("Vừa phải", 1.0f),
    BRISK("Nhanh nhẹn", 1.12f),
}

data class ModelPreset(
    val id: String,
    val name: String,
    val fileName: String,
    val downloadUrl: String,
    val approxSizeMb: Int,
    val summary: String,
    val recommended: Boolean = false,
    val supportsVision: Boolean = false,
)

object OfflineModelCatalog {
    val presets: List<ModelPreset> = listOf(
        ModelPreset(
            id = "qwen3-0.6b-q4",
            name = "Qwen 3 0.6B 4-bit (Siêu nhanh, GPU/CPU)",
            fileName = "qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Qwen3-0.6B-int4/resolve/main/qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm",
            approxSizeMb = 331,
            summary = "Siêu nhẹ (~331 MB), nén 4-bit và tắt sẵn thinking — chạy rất nhanh trên cả CPU lẫn GPU ở phòng 2D.",
        ),
        ModelPreset(
            id = "qwen3-1.7b-q4",
            name = "Qwen 3 1.7B 4-bit (Cân bằng, EN/VI)",
            fileName = "Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
            approxSizeMb = 932,
            summary = "Khuyên dùng cho máy 8 GB RAM: bản 4-bit nhẹ gần một nửa bản 8-bit, tốt cho cả tiếng Việt lẫn Luyện tiếng Anh.",
            recommended = true,
        ),
        ModelPreset(
            id = "qwen25-1.5b",
            name = "Qwen 2.5 1.5B 8-bit (Ổn định, EN/VI)",
            fileName = "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
            approxSizeMb = 1524,
            summary = "Bản 8-bit ổn định trên CPU, giao tiếp Anh/Việt tốt.",
        ),
        ModelPreset(
            id = "lfm25-vl-450m",
            name = "LFM 2.5 VL 450M 4-bit (Nhẹ, Xem ảnh)",
            fileName = "LFM2.5-VL-450M_int4.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/LFM2.5-VL-450M/resolve/main/LFM2.5-VL-450M_int4.litertlm",
            approxSizeMb = 388,
            summary = "Model đa phương thức siêu nhẹ (~388 MB), chạy được tính năng xem ảnh offline (Pipo, look!).",
            supportsVision = true,
        ),
        ModelPreset(
            id = "gemma4-e2b",
            name = "Gemma 4 E2B (Đa ngôn ngữ + Xem ảnh)",
            fileName = "gemma-4-E2B-it.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
            approxSizeMb = 2367,
            summary = "Model đa phương thức chính chủ Google, vừa chat đa ngôn ngữ vừa xem ảnh offline.",
            supportsVision = true,
        ),
    )
}

data class OfflineAiSettings(
    val enabled: Boolean = false,
    val activeModelPath: String? = null,
    val activeModelName: String? = null,
    val accelerator: Accelerator = Accelerator.CPU,
    val language: ResponseLanguage = ResponseLanguage.AUTO,
    val chatMode: ChatMode = ChatMode.NORMAL,
    val englishLevel: EnglishLevel = EnglishLevel.AUTO,
    val viTtsEngine: VietnameseTtsEngine = VietnameseTtsEngine.AUTO,
    val viVoiceStyle: VietnameseVoiceStyle = VietnameseVoiceStyle.CUTE_ROBOT,
    val activeViVoiceId: String? = null,
    val activeViVoiceName: String? = null,
    val activeViSpeakerId: Int = 0,
    val viSpeechPace: VietnameseSpeechPace = VietnameseSpeechPace.NORMAL,
    val speechRate: Float = DEFAULT_SPEECH_RATE,
    val offlineSttEnabled: Boolean = true,
    val activeSttModelId: String? = null,
    val activeSttModelName: String? = null,
    val voiceInputLanguage: VoiceInputLanguage = VoiceInputLanguage.AUTO,
    val sentenceStreamingEnabled: Boolean = true,
    val bargeInEnabled: Boolean = true,
    val kidFriendlyVoice: Boolean = true,
)

/** Persistent store for offline AI settings backed by app-private SharedPreferences. */
object OfflineAiPrefs {
    private const val PREFS_NAME = "pipo_offline_ai"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_MODEL_PATH = "active_model_path"
    private const val KEY_MODEL_NAME = "active_model_name"
    private const val KEY_ACCELERATOR = "accelerator"
    private const val KEY_LANGUAGE = "language"
    private const val KEY_CHAT_MODE = "chat_mode"
    private const val KEY_ENGLISH_LEVEL = "english_level"
    private const val KEY_VI_TTS_ENGINE = "vi_tts_engine"
    private const val KEY_VI_VOICE_STYLE = "vi_voice_style"
    private const val KEY_ACTIVE_VI_VOICE_ID = "active_vi_voice_id"
    private const val KEY_ACTIVE_VI_VOICE_NAME = "active_vi_voice_name"
    private const val KEY_ACTIVE_VI_SPEAKER_ID = "active_vi_speaker_id"
    private const val KEY_VI_SPEECH_PACE = "vi_speech_pace"
    private const val KEY_SPEECH_RATE = "vi_speech_rate"
    private const val KEY_OFFLINE_STT_ENABLED = "offline_stt_enabled"
    private const val KEY_ACTIVE_STT_MODEL_ID = "active_stt_model_id"
    private const val KEY_ACTIVE_STT_MODEL_NAME = "active_stt_model_name"
    private const val KEY_VOICE_INPUT_LANG = "voice_input_lang"
    private const val KEY_SENTENCE_STREAMING_ENABLED = "sentence_streaming_enabled"
    private const val KEY_BARGE_IN_ENABLED = "barge_in_enabled"
    private const val KEY_KID_FRIENDLY_VOICE = "kid_friendly_voice"

    private val _state = MutableStateFlow(OfflineAiSettings())
    @Volatile
    private var loaded = false

    fun observe(context: Context): StateFlow<OfflineAiSettings> {
        ensureLoaded(context.applicationContext)
        return _state.asStateFlow()
    }

    fun read(context: Context): OfflineAiSettings {
        ensureLoaded(context.applicationContext)
        return _state.value
    }

    private fun ensureLoaded(app: Context) {
        if (!loaded) {
            synchronized(this) {
                if (!loaded) {
                    _state.value = readFromDisk(app)
                    loaded = true
                }
            }
        }
    }

    fun update(context: Context, transform: (OfflineAiSettings) -> OfflineAiSettings): OfflineAiSettings {
        val app = context.applicationContext
        val rawNext = transform(read(app))
        val next = rawNext.copy(speechRate = snapSpeechRate(rawNext.speechRate))
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, next.enabled)
            .putString(KEY_MODEL_PATH, next.activeModelPath)
            .putString(KEY_MODEL_NAME, next.activeModelName)
            .putString(KEY_ACCELERATOR, next.accelerator.name)
            .putString(KEY_LANGUAGE, next.language.name)
            .putString(KEY_CHAT_MODE, next.chatMode.name)
            .putString(KEY_ENGLISH_LEVEL, next.englishLevel.name)
            .putString(KEY_VI_TTS_ENGINE, next.viTtsEngine.name)
            .putString(KEY_VI_VOICE_STYLE, next.viVoiceStyle.name)
            .putString(KEY_ACTIVE_VI_VOICE_ID, next.activeViVoiceId)
            .putString(KEY_ACTIVE_VI_VOICE_NAME, next.activeViVoiceName)
            .putInt(KEY_ACTIVE_VI_SPEAKER_ID, next.activeViSpeakerId.coerceAtLeast(0))
            .putString(KEY_VI_SPEECH_PACE, next.viSpeechPace.name)
            .putFloat(KEY_SPEECH_RATE, next.speechRate)
            .putBoolean(KEY_OFFLINE_STT_ENABLED, next.offlineSttEnabled)
            .putString(KEY_ACTIVE_STT_MODEL_ID, next.activeSttModelId)
            .putString(KEY_ACTIVE_STT_MODEL_NAME, next.activeSttModelName)
            .putString(KEY_VOICE_INPUT_LANG, next.voiceInputLanguage.name)
            .putBoolean(KEY_SENTENCE_STREAMING_ENABLED, next.sentenceStreamingEnabled)
            .putBoolean(KEY_BARGE_IN_ENABLED, next.bargeInEnabled)
            .putBoolean(KEY_KID_FRIENDLY_VOICE, next.kidFriendlyVoice)
            .apply()
        _state.value = next
        return next
    }

    fun isReady(context: Context): Boolean {
        val s = read(context)
        val path = s.activeModelPath ?: return false
        return s.enabled && File(path).isFile
    }

    private fun readFromDisk(context: Context): OfflineAiSettings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val accelName = prefs.getString(KEY_ACCELERATOR, Accelerator.CPU.name)
        val langName = prefs.getString(KEY_LANGUAGE, ResponseLanguage.AUTO.name)
        val modeName = prefs.getString(KEY_CHAT_MODE, ChatMode.NORMAL.name)
        val levelName = prefs.getString(KEY_ENGLISH_LEVEL, EnglishLevel.AUTO.name)
        val viEngineName = prefs.getString(KEY_VI_TTS_ENGINE, VietnameseTtsEngine.AUTO.name)
        val viStyleName = prefs.getString(KEY_VI_VOICE_STYLE, VietnameseVoiceStyle.CUTE_ROBOT.name)
        val viPaceName = prefs.getString(KEY_VI_SPEECH_PACE, VietnameseSpeechPace.NORMAL.name)
        val viPace = VietnameseSpeechPace.entries.firstOrNull { it.name == viPaceName } ?: VietnameseSpeechPace.NORMAL
        val speechRate = if (prefs.contains(KEY_SPEECH_RATE)) {
            snapSpeechRate(prefs.getFloat(KEY_SPEECH_RATE, DEFAULT_SPEECH_RATE))
        } else {
            when (viPace) {
                VietnameseSpeechPace.SLOW -> 0.9f
                VietnameseSpeechPace.NORMAL -> 1.0f
                VietnameseSpeechPace.BRISK -> 1.1f
            }
        }
        val voiceInName = prefs.getString(KEY_VOICE_INPUT_LANG, VoiceInputLanguage.AUTO.name)
        return OfflineAiSettings(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            activeModelPath = prefs.getString(KEY_MODEL_PATH, null)?.takeIf { it.isNotBlank() },
            activeModelName = prefs.getString(KEY_MODEL_NAME, null)?.takeIf { it.isNotBlank() },
            accelerator = Accelerator.entries.firstOrNull { it.name == accelName } ?: Accelerator.CPU,
            language = ResponseLanguage.entries.firstOrNull { it.name == langName } ?: ResponseLanguage.AUTO,
            chatMode = ChatMode.entries.firstOrNull { it.name == modeName } ?: ChatMode.NORMAL,
            englishLevel = EnglishLevel.entries.firstOrNull { it.name == levelName } ?: EnglishLevel.AUTO,
            viTtsEngine = VietnameseTtsEngine.entries.firstOrNull { it.name == viEngineName } ?: VietnameseTtsEngine.AUTO,
            viVoiceStyle = VietnameseVoiceStyle.entries.firstOrNull { it.name == viStyleName } ?: VietnameseVoiceStyle.CUTE_ROBOT,
            activeViVoiceId = prefs.getString(KEY_ACTIVE_VI_VOICE_ID, null)?.takeIf { it.isNotBlank() },
            activeViVoiceName = prefs.getString(KEY_ACTIVE_VI_VOICE_NAME, null)?.takeIf { it.isNotBlank() },
            activeViSpeakerId = prefs.getInt(KEY_ACTIVE_VI_SPEAKER_ID, 0).coerceAtLeast(0),
            viSpeechPace = viPace,
            speechRate = speechRate,
            offlineSttEnabled = prefs.getBoolean(KEY_OFFLINE_STT_ENABLED, true),
            activeSttModelId = prefs.getString(KEY_ACTIVE_STT_MODEL_ID, null)?.takeIf { it.isNotBlank() },
            activeSttModelName = prefs.getString(KEY_ACTIVE_STT_MODEL_NAME, null)?.takeIf { it.isNotBlank() },
            voiceInputLanguage = VoiceInputLanguage.entries.firstOrNull { it.name == voiceInName } ?: VoiceInputLanguage.AUTO,
            sentenceStreamingEnabled = prefs.getBoolean(KEY_SENTENCE_STREAMING_ENABLED, true),
            bargeInEnabled = prefs.getBoolean(KEY_BARGE_IN_ENABLED, true),
            kidFriendlyVoice = prefs.getBoolean(KEY_KID_FRIENDLY_VOICE, true),
        )
    }
}

data class ChatTurn(val user: String, val assistant: String)

data class GenerationRequest(
    val systemPrompt: String,
    val history: List<ChatTurn>,
    val userMessage: String,
    val maxTokens: Int = 160,
    val temperature: Float = 0.8f,
    val sessionKey: String? = null,
)

interface OfflineTextEngine {
    suspend fun generate(
        context: Context,
        request: GenerationRequest,
        onPartial: ((String) -> Unit)? = null,
    ): Result<String>

    suspend fun generateWithImage(
        context: Context,
        systemPrompt: String,
        userPrompt: String,
        imageBytes: ByteArray,
        maxTokens: Int = 160,
    ): Result<String> = Result.failure(UnsupportedOperationException("Vision not supported"))

    fun supportsVision(context: Context): Boolean = false

    fun resetConversation() = Unit

    fun unload()
}
