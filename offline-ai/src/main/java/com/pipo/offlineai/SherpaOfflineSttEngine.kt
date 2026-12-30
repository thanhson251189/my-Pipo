package com.pipo.offlineai

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

sealed interface SttEngineStatus {
    data object Idle : SttEngineStatus
    data object Loading : SttEngineStatus
    data class Ready(val modelName: String) : SttEngineStatus
    data class Error(val message: String) : SttEngineStatus
}

/**
 * On-device Silero VAD and Whisper/Zipformer offline speech recognition backed by sherpa-onnx.
 */
object SherpaOfflineSttEngine {
    private const val TAG = "PipoOfflineAI"
    private const val SAMPLE_RATE = 16_000
    private const val VAD_WINDOW_SIZE = 512
    private val numThreads = minOf(4, Runtime.getRuntime().availableProcessors().coerceAtLeast(2))

    private val warmupExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "pipo-stt-warmup").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY + 1
        }
    }

    private val lock = Any()
    private val _status = MutableStateFlow<SttEngineStatus>(SttEngineStatus.Idle)
    val status: StateFlow<SttEngineStatus> = _status.asStateFlow()

    @Volatile
    private var loadedRecognizer: OfflineRecognizer? = null

    @Volatile
    private var loadedModelId: String? = null

    @Volatile
    private var loadedLangCode: String? = null

    internal enum class TargetSttLanguage {
        VIETNAMESE,
        ENGLISH,
        AUTO,
    }

    internal fun resolveTargetSttLanguage(settings: OfflineAiSettings): TargetSttLanguage =
        when (settings.voiceInputLanguage) {
            VoiceInputLanguage.VIETNAMESE -> TargetSttLanguage.VIETNAMESE
            VoiceInputLanguage.ENGLISH -> TargetSttLanguage.ENGLISH
            VoiceInputLanguage.AUTO -> when (settings.language) {
                ResponseLanguage.VIETNAMESE -> TargetSttLanguage.VIETNAMESE
                ResponseLanguage.ENGLISH -> TargetSttLanguage.ENGLISH
                ResponseLanguage.AUTO -> TargetSttLanguage.AUTO
            }
        }

    /**
     * Routes between installed STT packs by language so Vietnamese prefers a dedicated Zipformer
     * model when installed while English uses a multilingual Whisper pack (Base before Tiny).
     */
    internal fun selectEffectiveSttModelId(
        activeModelId: String?,
        installedIds: Set<String>,
        settings: OfflineAiSettings,
    ): String? {
        if (activeModelId == null || activeModelId !in installedIds) return null
        val activePreset = OfflineSttCatalog.presetById(activeModelId) ?: return null
        return when (resolveTargetSttLanguage(settings)) {
            TargetSttLanguage.VIETNAMESE -> {
                val dedicatedVi = OfflineSttCatalog.presets
                    .firstOrNull { it.supportsVietnamese && !it.supportsEnglish && it.id in installedIds }
                    ?.id
                when {
                    activePreset.engineType == OfflineSttEngineType.WHISPER && dedicatedVi != null -> dedicatedVi
                    !activePreset.supportsVietnamese -> dedicatedVi ?: OfflineSttCatalog.presets
                        .firstOrNull { it.supportsVietnamese && it.id in installedIds }
                        ?.id
                    else -> activeModelId
                }
            }
            TargetSttLanguage.ENGLISH -> {
                if (activePreset.supportsEnglish) {
                    activeModelId
                } else {
                    OfflineSttCatalog.presets
                        .firstOrNull { it.supportsEnglish && it.id in installedIds }
                        ?.id
                }
            }
            TargetSttLanguage.AUTO -> activeModelId
        }
    }

    /** Maps user settings to Whisper language code; empty string enables Whisper auto-detect. */
    internal fun resolveWhisperLanguageCode(settings: OfflineAiSettings): String = when (resolveTargetSttLanguage(settings)) {
        TargetSttLanguage.VIETNAMESE -> "vi"
        TargetSttLanguage.ENGLISH -> "en"
        TargetSttLanguage.AUTO -> ""
    }

    fun resolveEffectiveModel(context: Context, settings: OfflineAiSettings): ResolvedSttFiles? {
        val app = context.applicationContext
        val installedIds = OfflineSttStorage.listInstalledIds(app)
        val effectiveId = selectEffectiveSttModelId(settings.activeSttModelId, installedIds, settings) ?: return null
        return OfflineSttStorage.resolveInstalled(app, effectiveId)
    }

    fun resolveEffectiveModelName(context: Context, settings: OfflineAiSettings): String? {
        val app = context.applicationContext
        val installedIds = OfflineSttStorage.listInstalledIds(app)
        val effectiveId = selectEffectiveSttModelId(settings.activeSttModelId, installedIds, settings) ?: return null
        return if (effectiveId == settings.activeSttModelId && !settings.activeSttModelName.isNullOrBlank()) {
            settings.activeSttModelName
        } else {
            OfflineSttCatalog.presetById(effectiveId)?.name ?: effectiveId
        }
    }

    fun isAvailableFor(context: Context): Boolean {
        val app = context.applicationContext
        val settings = OfflineAiPrefs.read(app)
        if (!settings.offlineSttEnabled) return false
        return resolveEffectiveModel(app, settings) != null
    }

    fun warmUpInBackground(context: Context) {
        val app = context.applicationContext
        val settings = OfflineAiPrefs.read(app)
        if (!settings.offlineSttEnabled) return
        val files = resolveEffectiveModel(app, settings) ?: return
        val langCode = if (files.engineType == OfflineSttEngineType.WHISPER) resolveWhisperLanguageCode(settings) else "vi"
        if (loadedRecognizer != null && loadedModelId == files.id && loadedLangCode == langCode) return
        val displayName = OfflineSttCatalog.presetById(files.id)?.name ?: settings.activeSttModelName ?: files.id
        warmupExecutor.execute {
            synchronized(lock) {
                runCatching { ensureLoadedLocked(files, langCode, displayName) }
                    .onFailure { t ->
                        Log.w(TAG, "Sherpa STT background warm-up failed: ${t.javaClass.simpleName}: ${t.message}")
                        releaseLocked()
                    }
            }
        }
    }

    /** Creates a new Silero VAD instance; caller owns calling [Vad.release]. */
    fun createVad(context: Context, kidFriendly: Boolean): Result<Vad> {
        val app = context.applicationContext
        val vadPath = OfflineSttStorage.resolveVadPath(app)
            ?: return Result.failure(IllegalStateException("Chưa tải file Silero VAD."))
        return try {
            val threshold = if (kidFriendly) 0.35f else 0.42f
            val minSilence = if (kidFriendly) 1.15f else 0.70f
            val config = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = vadPath,
                    threshold = threshold,
                    minSilenceDuration = minSilence,
                    minSpeechDuration = 0.16f,
                    windowSize = VAD_WINDOW_SIZE,
                    maxSpeechDuration = 15.0f,
                ),
                sampleRate = SAMPLE_RATE,
                numThreads = 1,
                provider = "cpu",
                debug = false,
            )
            Result.success(Vad(assetManager = null, config = config))
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to initialize Silero VAD: ${t.javaClass.simpleName}: ${t.message}")
            Result.failure(t)
        }
    }

    /** Runs Silero VAD over 16 kHz mono float audio and returns extracted speech segments. */
    fun extractSpeechSegments(context: Context, samples16k: FloatArray, kidFriendly: Boolean = true): Result<List<FloatArray>> {
        val vad = createVad(context, kidFriendly).getOrElse { return Result.failure(it) }
        return try {
            val padded = FloatArray(samples16k.size + SAMPLE_RATE * 3 / 2)
            System.arraycopy(samples16k, 0, padded, 0, samples16k.size)
            val segments = mutableListOf<FloatArray>()
            var offset = 0
            while (offset + VAD_WINDOW_SIZE <= padded.size) {
                vad.acceptWaveform(padded.copyOfRange(offset, offset + VAD_WINDOW_SIZE))
                while (!vad.empty()) {
                    segments.add(vad.front().samples)
                    vad.pop()
                }
                offset += VAD_WINDOW_SIZE
            }
            vad.flush()
            while (!vad.empty()) {
                segments.add(vad.front().samples)
                vad.pop()
            }
            Result.success(segments)
        } catch (t: Throwable) {
            Log.w(TAG, "Silero VAD extraction failed: ${t.javaClass.simpleName}: ${t.message}")
            Result.failure(t)
        } finally {
            runCatching { vad.release() }
        }
    }

    fun transcribe(
        context: Context,
        samples: FloatArray,
        sampleRate: Int = SAMPLE_RATE,
    ): Result<String> {
        if (samples.isEmpty()) return Result.success("")
        val app = context.applicationContext
        val settings = OfflineAiPrefs.read(app)
        val files = resolveEffectiveModel(app, settings)
            ?: return Result.failure(IllegalStateException("Chưa cài đặt gói nhận diện giọng nói offline phù hợp."))
        val langCode = if (files.engineType == OfflineSttEngineType.WHISPER) resolveWhisperLanguageCode(settings) else "vi"
        val displayName = OfflineSttCatalog.presetById(files.id)?.name ?: settings.activeSttModelName ?: files.id
        val prepared = prepareSamplesForAsr(samples, sampleRate)

        return synchronized(lock) {
            try {
                val t0 = SystemClock.elapsedRealtime()
                val recognizer = ensureLoadedLocked(files, langCode, displayName)
                val stream = recognizer.createStream()
                val rawText = try {
                    stream.acceptWaveform(prepared, sampleRate)
                    recognizer.decode(stream)
                    recognizer.getResult(stream).text
                } finally {
                    runCatching { stream.release() }
                }
                val cleaned = cleanAsrTranscript(rawText)
                val elapsedMs = SystemClock.elapsedRealtime() - t0
                Log.i(TAG, "Sherpa STT model=${files.id} lang=$langCode ms=$elapsedMs chars=${cleaned.length}")
                Result.success(cleaned)
            } catch (t: Throwable) {
                Log.w(TAG, "Sherpa offline STT failed: ${t.javaClass.simpleName}: ${t.message}")
                val msg = "Lỗi nghe offline: ${t.message ?: t.javaClass.simpleName}"
                _status.value = SttEngineStatus.Error(msg)
                releaseLocked()
                Result.failure(t)
            }
        }
    }

    private fun ensureLoadedLocked(
        files: ResolvedSttFiles,
        langCode: String,
        displayName: String,
    ): OfflineRecognizer {
        val current = loadedRecognizer
        if (current != null && loadedModelId == files.id && loadedLangCode == langCode) {
            return current
        }
        releaseLocked()
        _status.value = SttEngineStatus.Loading
        val modelConfig = when (files.engineType) {
            OfflineSttEngineType.WHISPER -> OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = files.encoderPath,
                    decoder = files.decoderPath,
                    language = langCode,
                    task = "transcribe",
                    tailPaddings = 300,
                ),
                tokens = files.tokensPath,
                numThreads = numThreads,
                debug = false,
                provider = "cpu",
            )
            OfflineSttEngineType.TRANSDUCER -> OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = files.encoderPath,
                    decoder = files.decoderPath,
                    joiner = files.joinerPath.orEmpty(),
                ),
                tokens = files.tokensPath,
                numThreads = numThreads,
                debug = false,
                provider = "cpu",
                modelType = "zipformer",
            )
        }
        val config = if (files.engineType == OfflineSttEngineType.TRANSDUCER) {
            OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = modelConfig,
                decodingMethod = "modified_beam_search",
                maxActivePaths = 4,
            )
        } else {
            OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = modelConfig,
                decodingMethod = "greedy_search",
            )
        }
        val created = OfflineRecognizer(assetManager = null, config = config)
        loadedRecognizer = created
        loadedModelId = files.id
        loadedLangCode = langCode
        _status.value = SttEngineStatus.Ready(displayName)
        return created
    }

    fun unload() {
        synchronized(lock) {
            releaseLocked()
            _status.value = SttEngineStatus.Idle
        }
    }

    /** Releases the recognizer off the caller's thread so UI toggles never stall on JNI locks. */
    fun unloadAsync() {
        warmupExecutor.execute {
            synchronized(lock) {
                releaseLocked()
                _status.value = SttEngineStatus.Idle
            }
        }
    }

    /** Unloads the cached recognizer asynchronously only if current settings no longer match it. */
    fun invalidateForSettingsAsync(context: Context) {
        val app = context.applicationContext
        warmupExecutor.execute {
            synchronized(lock) {
                val settings = OfflineAiPrefs.read(app)
                val files = if (settings.offlineSttEnabled) resolveEffectiveModel(app, settings) else null
                val langCode = files?.let {
                    if (it.engineType == OfflineSttEngineType.WHISPER) resolveWhisperLanguageCode(settings) else "vi"
                }
                if (files == null || loadedModelId != files.id || loadedLangCode != langCode) {
                    releaseLocked()
                    _status.value = SttEngineStatus.Idle
                }
            }
        }
    }

    private fun releaseLocked() {
        runCatching { loadedRecognizer?.release() }
            .onFailure { e -> Log.w(TAG, "Failed to release Sherpa STT: ${e.javaClass.simpleName}") }
        loadedRecognizer = null
        loadedModelId = null
        loadedLangCode = null
    }
}
