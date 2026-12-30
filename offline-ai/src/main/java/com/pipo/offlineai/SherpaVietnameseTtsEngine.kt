package com.pipo.offlineai

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

sealed interface VoiceEngineStatus {
    data object Idle : VoiceEngineStatus
    data object Loading : VoiceEngineStatus
    data class Ready(val voiceName: String) : VoiceEngineStatus
    data class Error(val message: String) : VoiceEngineStatus
}

data class SynthesizedSpeech(
    val pcm16: ShortArray,
    val sampleRate: Int,
)

/** On-device Vietnamese neural TTS backed by sherpa-onnx (Apache 2.0) and Piper/VITS models. */
object SherpaVietnameseTtsEngine {
    private const val TAG = "PipoOfflineAI"
    private val numThreads = minOf(4, Runtime.getRuntime().availableProcessors().coerceAtLeast(2))
    private val warmupExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "pipo-tts-warmup").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY + 1
        }
    }

    private val lock = Any()
    private val _status = MutableStateFlow<VoiceEngineStatus>(VoiceEngineStatus.Idle)
    val status: StateFlow<VoiceEngineStatus> = _status.asStateFlow()

    @Volatile
    private var loadedTts: OfflineTts? = null

    @Volatile
    private var loadedVoiceId: String? = null

    @Volatile
    private var loadedRuleFst: String? = null

    fun isAvailableFor(context: Context): Boolean {
        val app = context.applicationContext
        val settings = OfflineAiPrefs.read(app)
        if (settings.viTtsEngine == VietnameseTtsEngine.ANDROID_TTS) return false
        return VietnameseVoiceStorage.resolveInstalled(app, settings.activeViVoiceId) != null
    }

    fun warmUpInBackground(context: Context) {
        val app = context.applicationContext
        if (!isAvailableFor(app)) return
        val settings = OfflineAiPrefs.read(app)
        val files = VietnameseVoiceStorage.resolveInstalled(app, settings.activeViVoiceId) ?: return
        if (loadedTts != null && loadedVoiceId == files.id && loadedRuleFst == files.ruleFstPath) return
        val displayName = settings.activeViVoiceName ?: files.id
        warmupExecutor.execute {
            synchronized(lock) {
                runCatching { ensureLoadedLocked(files, displayName) }
                    .onFailure { t ->
                        Log.w(TAG, "Sherpa TTS background warm-up failed: ${t.javaClass.simpleName}: ${t.message}")
                        releaseLocked()
                    }
            }
        }
    }

    /** Synthesizes sentence-by-sentence via callback so playback begins before the full reply finishes. */
    fun synthesizeStreaming(
        context: Context,
        text: String,
        speed: Float,
        speakerId: Int? = null,
        appendTerminalPunctuation: Boolean = true,
        onChunk: (pcm16: ShortArray, sampleRate: Int) -> Boolean,
    ): Result<Unit> {
        val app = context.applicationContext
        val normalized = VietnameseVoiceTuning.normalizeVietnameseForTts(text, appendTerminalPunctuation)
        if (normalized.isEmpty()) {
            return Result.failure(IllegalArgumentException("Nội dung đọc rỗng."))
        }
        val settings = OfflineAiPrefs.read(app)
        val files = VietnameseVoiceStorage.resolveInstalled(app, settings.activeViVoiceId)
            ?: return Result.failure(IllegalStateException("Chưa cài đặt gói giọng tiếng Việt offline."))
        val displayName = settings.activeViVoiceName ?: files.id
        val requestedSid = speakerId ?: settings.activeViSpeakerId

        return synchronized(lock) {
            try {
                val tts = ensureLoadedLocked(files, displayName)
                val sr = tts.sampleRate().takeIf { it > 0 } ?: 22_050
                val safeSpeed = speed.coerceIn(0.35f, 3.0f)
                val maxSid = (tts.numSpeakers() - 1).coerceAtLeast(0)
                val safeSid = requestedSid.coerceIn(0, maxSid)
                var emittedAny = false
                var stoppedByCaller = false
                tts.generateWithCallback(text = normalized, sid = safeSid, speed = safeSpeed) { samples ->
                    if (samples.isEmpty()) return@generateWithCallback 1
                    val pcm = VietnameseVoiceTuning.floatToPcm16Chunk(samples, sr)
                    emittedAny = true
                    val keepGoing = onChunk(pcm, sr)
                    if (!keepGoing) {
                        stoppedByCaller = true
                        0
                    } else {
                        1
                    }
                }
                if (!emittedAny && !stoppedByCaller) {
                    throw IllegalStateException("Engine không tạo được dữ liệu âm thanh.")
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                Log.w(TAG, "Sherpa streaming Vietnamese TTS failed: ${t.javaClass.simpleName}: ${t.message}")
                val msg = "Lỗi giọng Neural offline: ${t.message ?: t.javaClass.simpleName}"
                _status.value = VoiceEngineStatus.Error(msg)
                releaseLocked()
                Result.failure(t)
            }
        }
    }

    fun synthesize(
        context: Context,
        text: String,
        speed: Float,
        speakerId: Int? = null,
        appendTerminalPunctuation: Boolean = true,
        trailingSilence: Boolean = true,
    ): Result<SynthesizedSpeech> {
        val app = context.applicationContext
        val normalized = VietnameseVoiceTuning.normalizeVietnameseForTts(text, appendTerminalPunctuation)
        if (normalized.isEmpty()) {
            return Result.failure(IllegalArgumentException("Nội dung đọc rỗng."))
        }
        val settings = OfflineAiPrefs.read(app)
        val files = VietnameseVoiceStorage.resolveInstalled(app, settings.activeViVoiceId)
            ?: return Result.failure(IllegalStateException("Chưa cài đặt gói giọng tiếng Việt offline."))
        val displayName = settings.activeViVoiceName ?: files.id
        val requestedSid = speakerId ?: settings.activeViSpeakerId

        return synchronized(lock) {
            try {
                val tts = ensureLoadedLocked(files, displayName)
                val safeSpeed = speed.coerceIn(0.35f, 3.0f)
                val maxSid = (tts.numSpeakers() - 1).coerceAtLeast(0)
                val safeSid = requestedSid.coerceIn(0, maxSid)
                val audio = tts.generate(text = normalized, sid = safeSid, speed = safeSpeed)
                if (audio.samples.isEmpty() || audio.sampleRate <= 0) {
                    throw IllegalStateException("Engine không tạo được dữ liệu âm thanh.")
                }
                val pcm = if (trailingSilence) {
                    VietnameseVoiceTuning.floatToPcm16(audio.samples, audio.sampleRate)
                } else {
                    VietnameseVoiceTuning.floatToPcm16Chunk(audio.samples, audio.sampleRate, fadeOutMs = 20f)
                }
                Result.success(SynthesizedSpeech(pcm16 = pcm, sampleRate = audio.sampleRate))
            } catch (t: Throwable) {
                Log.w(TAG, "Sherpa Vietnamese TTS failed: ${t.javaClass.simpleName}: ${t.message}")
                val msg = "Lỗi giọng Neural offline: ${t.message ?: t.javaClass.simpleName}"
                _status.value = VoiceEngineStatus.Error(msg)
                releaseLocked()
                Result.failure(t)
            }
        }
    }

    private fun ensureLoadedLocked(files: ResolvedVietnameseVoiceFiles, displayName: String): OfflineTts {
        val current = loadedTts
        if (current != null && loadedVoiceId == files.id && loadedRuleFst == files.ruleFstPath) {
            return current
        }
        releaseLocked()
        _status.value = VoiceEngineStatus.Loading
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = files.modelPath,
                    lexicon = files.lexiconPath,
                    tokens = files.tokensPath,
                ),
                numThreads = numThreads,
                debug = false,
                provider = "cpu",
            ),
            ruleFsts = files.ruleFstPath.orEmpty(),
            // Longer inter-sentence pause so replies breathe naturally instead of rushing straight into silence.
            silenceScale = 0.45f,
        )
        val created = OfflineTts(assetManager = null, config = config)
        loadedTts = created
        loadedVoiceId = files.id
        loadedRuleFst = files.ruleFstPath
        _status.value = VoiceEngineStatus.Ready(displayName)
        return created
    }

    fun unload() {
        synchronized(lock) {
            releaseLocked()
            _status.value = VoiceEngineStatus.Idle
        }
    }

    private fun releaseLocked() {
        runCatching { loadedTts?.release() }
            .onFailure { e -> Log.w(TAG, "Failed to release Sherpa TTS: ${e.javaClass.simpleName}") }
        loadedTts = null
        loadedVoiceId = null
        loadedRuleFst = null
    }
}
