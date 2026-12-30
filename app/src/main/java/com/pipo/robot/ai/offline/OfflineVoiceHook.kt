package com.pipo.robot.ai.offline

import android.content.Context
import android.content.Intent
import android.media.AudioTrack
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.util.Log
import com.pipo.offlineai.BilingualSpeechChunk
import com.pipo.offlineai.BilingualSpeechSegmenter
import com.pipo.offlineai.ChatMode
import com.pipo.offlineai.OfflineAiPrefs
import com.pipo.offlineai.OfflineAiSettings
import com.pipo.offlineai.PcmAudioPlayer
import com.pipo.offlineai.RawSpeechSegment
import com.pipo.offlineai.ResponseLanguage
import com.pipo.offlineai.SherpaOfflineSttEngine
import com.pipo.offlineai.SherpaVietnameseTtsEngine
import com.pipo.offlineai.SynthesizedSpeech
import com.pipo.offlineai.TwoWayVoiceCallbacks
import com.pipo.offlineai.TwoWayVoiceController
import com.pipo.offlineai.TwoWayVoicePhase
import com.pipo.offlineai.VietnameseVoiceCatalog
import com.pipo.offlineai.VietnameseVoiceStorage
import com.pipo.offlineai.VietnameseVoiceStyle
import com.pipo.offlineai.VietnameseVoiceTuning
import com.pipo.offlineai.VoiceInputLanguage
import com.pipo.robot.voice.TODDLER_RATE
import com.pipo.robot.voice.ToddlerVoice
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

data class PreparedSpeech(
    val isVietnamese: Boolean,
    val playbackShift: Float,
    val directPitch: Float,
    val directRate: Float,
)

internal enum class SpeechRetryAction {
    NONE,
    RETRY_OFFLINE,
    RETRY_ONLINE,
}

/** Coordinates Vietnamese voice selection, tuning, neural offline TTS, and recognizer locale. */
object OfflineVoiceHook {
    private const val TAG = "PipoOfflineAI"
    private val LOCALE_VI = Locale.forLanguageTag("vi-VN")
    private val neuralExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var activeLang: String = "en"

    @Volatile
    private var loggedMissingViVoice = false

    @Volatile
    private var neuralGeneration = 0

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var activeSession: PcmAudioPlayer.StreamingPcmSession? = null

    internal fun pickVietnameseVoice(voices: List<Voice>, preferMale: Boolean = false): Voice? =
        voices
            .filter { it.locale.language == "vi" && "notInstalled" !in it.features.orEmpty() }
            .sortedWith(
                compareBy(
                    { it.isNetworkConnectionRequired },
                    { if (preferMale) !VietnameseVoiceTuning.isMaleVietnameseVoiceName(it.name) else false },
                    { -it.quality },
                ),
            )
            .firstOrNull()

    /** Picks an installed offline English voice matching the active Vietnamese speaker's gender. */
    internal fun pickEnglishVoice(voices: List<Voice>, preferMale: Boolean): Voice? =
        voices
            .filter { it.locale.language == "en" && "notInstalled" !in it.features.orEmpty() }
            .sortedWith(
                compareBy(
                    { it.isNetworkConnectionRequired },
                    { VietnameseVoiceTuning.isMaleEnglishVoiceName(it.name) != preferMale },
                    { it.locale.country != "US" },
                    { -it.quality },
                ),
            )
            .firstOrNull()

    fun isActiveVietnameseSpeakerMale(context: Context): Boolean {
        val app = context.applicationContext
        val settings = OfflineAiPrefs.read(app)
        return if (SherpaVietnameseTtsEngine.isAvailableFor(app)) {
            VietnameseVoiceCatalog.isSpeakerMale(settings.activeViVoiceId, settings.activeViSpeakerId)
        } else {
            settings.viVoiceStyle == VietnameseVoiceStyle.PLAYFUL_BOY
        }
    }

    internal fun preferredSpeechLocaleTag(settings: OfflineAiSettings): String? = when (settings.voiceInputLanguage) {
        VoiceInputLanguage.VIETNAMESE -> "vi-VN"
        VoiceInputLanguage.ENGLISH -> "en-US"
        VoiceInputLanguage.AUTO -> when (settings.language) {
            ResponseLanguage.VIETNAMESE -> "vi-VN"
            ResponseLanguage.ENGLISH -> "en-US"
            ResponseLanguage.AUTO -> null
        }
    }

    fun splitBilingualSpeech(context: Context, text: String): List<BilingualSpeechChunk> {
        val lexicon = VietnameseVoiceStorage.loadVietnameseLexiconWords(context.applicationContext)
        return BilingualSpeechSegmenter.split(text, lexicon)
    }

    /** Chooses whether to retry offline, fall back online, or stop after a SpeechRecognizer error. */
    internal fun decideSpeechRetry(
        error: Int,
        preferOffline: Boolean,
        retry: Boolean,
        elapsedMs: Long,
        hasPartial: Boolean,
    ): SpeechRetryAction {
        if (hasPartial) return SpeechRetryAction.NONE
        // ERROR_AUDIO (3), ERROR_INSUFFICIENT_PERMISSIONS (9) cannot be fixed by retrying online.
        if (error == 3 || error == 9) return SpeechRetryAction.NONE
        // ERROR_CLIENT (5), ERROR_RECOGNIZER_BUSY (8): retry offline once before giving up or falling online.
        if (error == 5 || error == 8) {
            return when {
                retry -> SpeechRetryAction.RETRY_OFFLINE
                preferOffline -> SpeechRetryAction.RETRY_ONLINE
                else -> SpeechRetryAction.NONE
            }
        }
        if (!preferOffline) return SpeechRetryAction.NONE
        // Network/server/language/too-many-requests/cannot-check-support errors fall back without offline preference.
        if (error in setOf(1, 2, 4, 11, 12, 13)) return SpeechRetryAction.RETRY_ONLINE
        // Fast failure (< 800 ms) on timeout (6) or no-match (7) typically means offline pack is unavailable.
        if (error in setOf(6, 7) && elapsedMs < 800L) return SpeechRetryAction.RETRY_ONLINE
        return SpeechRetryAction.NONE
    }

    fun cycleVoiceInputLanguage(context: Context): VoiceInputLanguage {
        val app = context.applicationContext
        val updated = OfflineAiPrefs.update(app) { current ->
            val next = when (current.voiceInputLanguage) {
                VoiceInputLanguage.AUTO -> VoiceInputLanguage.VIETNAMESE
                VoiceInputLanguage.VIETNAMESE -> VoiceInputLanguage.ENGLISH
                VoiceInputLanguage.ENGLISH -> VoiceInputLanguage.AUTO
            }
            current.copy(voiceInputLanguage = next)
        }
        SherpaOfflineSttEngine.invalidateForSettingsAsync(app)
        return updated.voiceInputLanguage
    }

    fun configureRecognizerIntent(context: Context, intent: Intent) {
        val tag = preferredSpeechLocaleTag(OfflineAiPrefs.read(context.applicationContext)) ?: return
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag)
    }

    fun hasVietnameseVoiceAvailable(tts: TextToSpeech): Boolean = runCatching {
        tts.isLanguageAvailable(LOCALE_VI) >= TextToSpeech.LANG_AVAILABLE
    }.getOrDefault(false)

    fun shouldUseNeuralVietnamese(context: Context, text: String): Boolean =
        isVietnameseText(text) && SherpaVietnameseTtsEngine.isAvailableFor(context.applicationContext)

    fun prepareVoiceFor(
        context: Context,
        tts: TextToSpeech,
        text: String,
        defaultEnglishVoice: Voice?,
        moodPitch: Float,
        moodRate: Float,
        volume: Float,
        forceEnglish: Boolean = false,
        matchVietnameseTone: Boolean = false,
    ): PreparedSpeech {
        val app = context.applicationContext
        val settings = OfflineAiPrefs.read(app)
        val wantVietnamese = !forceEnglish && isVietnameseText(text)
        if (!wantVietnamese) {
            val useMatchedTone = matchVietnameseTone ||
                settings.chatMode == ChatMode.ENGLISH_TUTOR ||
                SherpaVietnameseTtsEngine.isAvailableFor(app)
            if (useMatchedTone) {
                val preferMale = isActiveVietnameseSpeakerMale(app)
                var isMaleVoice = preferMale
                runCatching {
                    val voices = runCatching { tts.voices?.toList() }.getOrNull().orEmpty()
                    val chosen = pickEnglishVoice(voices, preferMale = preferMale)
                    if (chosen != null) {
                        if (activeLang != "en" || forceEnglish) {
                            tts.language = chosen.locale
                            activeLang = "en"
                        }
                        tts.voice = chosen
                        isMaleVoice = VietnameseVoiceTuning.isMaleEnglishVoiceName(chosen.name)
                    } else if (activeLang != "en" || forceEnglish) {
                        tts.language = Locale.US
                        defaultEnglishVoice?.let {
                            tts.voice = it
                            isMaleVoice = VietnameseVoiceTuning.isMaleEnglishVoiceName(it.name)
                        }
                        activeLang = "en"
                    }
                }.onFailure { e ->
                    Log.w(TAG, "TTS switch to matched English failed: ${e.javaClass.simpleName}")
                }
                val tuned = VietnameseVoiceTuning.tuneBilingualEnglish(
                    style = settings.viVoiceStyle,
                    moodPitch = moodPitch,
                    moodRate = moodRate,
                    volume = volume,
                    isMaleVoice = isMaleVoice,
                    paceMultiplier = settings.speechRate,
                )
                runCatching {
                    tts.setPitch(tuned.pitch)
                    tts.setSpeechRate(tuned.rate)
                }
                return PreparedSpeech(
                    isVietnamese = false,
                    playbackShift = tuned.playbackShift,
                    directPitch = tuned.pitch,
                    directRate = tuned.rate,
                )
            }
            runCatching {
                if (activeLang != "en" || forceEnglish) {
                    tts.language = Locale.US
                    defaultEnglishVoice?.let { tts.voice = it }
                    activeLang = "en"
                }
            }.onFailure { e ->
                Log.w(TAG, "TTS switch back to English failed: ${e.javaClass.simpleName}")
            }
            return PreparedSpeech(
                isVietnamese = false,
                playbackShift = ToddlerVoice.SHIFT,
                directPitch = moodPitch,
                directRate = moodRate * TODDLER_RATE,
            )
        }

        val preferMale = settings.viVoiceStyle == VietnameseVoiceStyle.PLAYFUL_BOY
        var isMaleVoice = false
        runCatching {
            val availability = tts.isLanguageAvailable(LOCALE_VI)
            if (availability >= TextToSpeech.LANG_AVAILABLE) {
                if (activeLang != "vi") {
                    tts.language = LOCALE_VI
                    activeLang = "vi"
                }
                val voices = runCatching { tts.voices?.toList() }.getOrNull().orEmpty()
                val chosen = pickVietnameseVoice(voices, preferMale = preferMale)
                chosen?.let {
                    tts.voice = it
                    isMaleVoice = VietnameseVoiceTuning.isMaleVietnameseVoiceName(it.name)
                }
            } else if (!loggedMissingViVoice) {
                loggedMissingViVoice = true
                Log.i(TAG, "Vietnamese TTS voice data not installed on device (code=$availability)")
            }
        }.onFailure { e ->
            Log.w(TAG, "TTS language switch failed: ${e.javaClass.simpleName}")
        }

        val tuned = VietnameseVoiceTuning.tuneAndroidVietnamese(
            style = settings.viVoiceStyle,
            moodPitch = moodPitch,
            moodRate = moodRate,
            volume = volume,
            isMaleVoice = isMaleVoice,
            paceMultiplier = settings.speechRate,
        )
        runCatching {
            tts.setPitch(tuned.pitch)
            tts.setSpeechRate(tuned.rate)
        }
        return PreparedSpeech(
            isVietnamese = true,
            playbackShift = tuned.playbackShift,
            directPitch = tuned.pitch,
            directRate = tuned.rate,
        )
    }

    /** Synthesizes one Vietnamese segment on the neural executor without opening an AudioTrack yet. */
    fun synthesizeNeuralSegmentAsync(
        context: Context,
        text: String,
        moodPitch: Float,
        moodRate: Float,
        volume: Float,
        intermediate: Boolean,
        isCancelled: () -> Boolean,
        onResult: (RawSpeechSegment?) -> Unit,
    ) {
        val app = context.applicationContext
        val myGen = neuralGeneration
        neuralExecutor.execute {
            if (myGen != neuralGeneration || isCancelled()) {
                onResult(null)
                return@execute
            }
            val seg = synthesizeNeuralSegment(
                context = app,
                text = text,
                moodPitch = moodPitch,
                moodRate = moodRate,
                volume = volume,
                intermediate = intermediate,
            )
            onResult(if (myGen == neuralGeneration && !isCancelled()) seg else null)
        }
    }

    /** Synthesizes a Vietnamese segment to raw PCM for seamless stitching with English segments. */
    fun synthesizeNeuralSegment(
        context: Context,
        text: String,
        moodPitch: Float,
        moodRate: Float,
        volume: Float,
        intermediate: Boolean,
    ): RawSpeechSegment? {
        val app = context.applicationContext
        val settings = OfflineAiPrefs.read(app)
        val isMale = VietnameseVoiceCatalog.isSpeakerMale(settings.activeViVoiceId, settings.activeViSpeakerId)
        val tuned = VietnameseVoiceTuning.tuneNeuralVietnamese(
            style = settings.viVoiceStyle,
            moodPitch = moodPitch,
            moodRate = moodRate,
            volume = volume,
            isMaleVoice = isMale,
            paceMultiplier = settings.speechRate,
        )
        val speech = SherpaVietnameseTtsEngine.synthesize(
            context = app,
            text = text,
            speed = tuned.synthesisSpeed,
            speakerId = settings.activeViSpeakerId,
            appendTerminalPunctuation = !intermediate,
            trailingSilence = false,
        ).getOrNull() ?: return null
        return RawSpeechSegment(
            pcm16 = speech.pcm16,
            sampleRate = speech.sampleRate,
            playbackShift = tuned.playbackShift,
            isEnglish = false,
        )
    }

    /** Plays one stitched 24 kHz bilingual PCM buffer over a single AudioTrack. */
    fun playStitchedPcm(
        speech: SynthesizedSpeech,
        volume: Float,
        isCancelled: () -> Boolean,
        onStart: () -> Unit,
        onDone: () -> Unit,
    ) {
        val myGen = ++neuralGeneration
        neuralExecutor.execute {
            if (myGen != neuralGeneration || isCancelled() || speech.pcm16.isEmpty()) {
                onDone()
                return@execute
            }
            try {
                PcmAudioPlayer.playMonoPcm16(
                    pcm = speech.pcm16,
                    sampleRate = speech.sampleRate,
                    volume = volume,
                    onTrackReady = { track ->
                        if (track != null) activeTrack = track else if (activeTrack != null) activeTrack = null
                    },
                    shouldStop = { myGen != neuralGeneration || isCancelled() },
                    onPlaybackStart = onStart,
                )
            } catch (e: Exception) {
                if (e !is InterruptedException) {
                    Log.w(TAG, "Stitched bilingual playback failed: ${e.javaClass.simpleName}")
                }
            } finally {
                onDone()
            }
        }
    }

    fun synthesizeAndPlayNeural(
        context: Context,
        text: String,
        moodPitch: Float,
        moodRate: Float,
        volume: Float,
        isCancelled: () -> Boolean,
        onFallback: () -> Unit,
        onDone: () -> Unit,
        intermediate: Boolean = false,
        onStart: () -> Unit = {},
    ) {
        val app = context.applicationContext
        val myGen = ++neuralGeneration
        val settings = OfflineAiPrefs.read(app)
        neuralExecutor.execute {
            if (myGen != neuralGeneration || isCancelled()) {
                onDone()
                return@execute
            }
            val isMale = VietnameseVoiceCatalog.isSpeakerMale(settings.activeViVoiceId, settings.activeViSpeakerId)
            val tuned = VietnameseVoiceTuning.tuneNeuralVietnamese(
                style = settings.viVoiceStyle,
                moodPitch = moodPitch,
                moodRate = moodRate,
                volume = volume,
                isMaleVoice = isMale,
                paceMultiplier = settings.speechRate,
            )
            var session: PcmAudioPlayer.StreamingPcmSession? = null
            var startedPlaying = false
            val result = SherpaVietnameseTtsEngine.synthesizeStreaming(
                context = app,
                text = text,
                speed = tuned.synthesisSpeed,
                speakerId = settings.activeViSpeakerId,
            ) { pcm, sr ->
                if (myGen != neuralGeneration || isCancelled()) {
                    session?.cancel()
                    return@synthesizeStreaming false
                }
                val currentSession = session ?: PcmAudioPlayer.StreamingPcmSession(
                    sampleRate = (sr * tuned.playbackShift).roundToInt(),
                    volume = tuned.volume,
                    onTrackReady = { track ->
                        if (track != null) activeTrack = track else if (activeTrack != null) activeTrack = null
                    },
                    shouldStop = { myGen != neuralGeneration || isCancelled() },
                    tailSilenceMs = if (intermediate) 50 else 180,
                    tailSleepMs = if (intermediate) 15L else 60L,
                    onPlaybackStart = onStart,
                ).also {
                    session = it
                    activeSession = it
                    startedPlaying = true
                }
                currentSession.enqueue(pcm)
                true
            }
            val created = session
            if (created != null) {
                try {
                    if (myGen != neuralGeneration || isCancelled()) {
                        created.cancel()
                    } else {
                        created.finishAndAwait()
                    }
                } catch (e: Exception) {
                    if (e !is InterruptedException) {
                        Log.w(TAG, "Neural streaming playback failed: ${e.javaClass.simpleName}")
                    }
                } finally {
                    if (activeSession === created) activeSession = null
                    onDone()
                }
                return@execute
            }
            if (myGen != neuralGeneration || isCancelled()) {
                onDone()
                return@execute
            }
            if (!startedPlaying || result.isFailure) {
                Log.w(TAG, "Neural Vietnamese TTS unavailable, falling back to Android TTS")
                onFallback()
            } else {
                onDone()
            }
        }
    }

    fun watchdogMs(text: String, paceMs: Long): Long =
        VietnameseVoiceTuning.watchdogMsFor(text.length, paceMs)

    fun watchdogMs(context: Context, text: String, paceMs: Long): Long =
        VietnameseVoiceTuning.watchdogMsFor(text.length, paceMs, OfflineAiPrefs.read(context.applicationContext).speechRate)

    val twoWayPhase: StateFlow<TwoWayVoicePhase> get() = TwoWayVoiceController.phase
    val twoWayMicLevel: StateFlow<Float> get() = TwoWayVoiceController.micLevel
    val usingOfflineStt: StateFlow<Boolean> get() = TwoWayVoiceController.usingOfflineStt

    fun isOfflineSttReady(context: Context): Boolean =
        SherpaOfflineSttEngine.isAvailableFor(context.applicationContext)

    fun isSentenceStreamingEnabled(context: Context): Boolean =
        OfflineAiPrefs.read(context.applicationContext).sentenceStreamingEnabled

    fun isKidFriendlyVoice(context: Context): Boolean =
        OfflineAiPrefs.read(context.applicationContext).kidFriendlyVoice

    fun startOfflineTwoWay(context: Context, callbacks: TwoWayVoiceCallbacks): Boolean =
        TwoWayVoiceController.start(context.applicationContext, callbacks)

    fun stopOfflineTwoWay() {
        TwoWayVoiceController.stop()
    }

    fun syncTwoWayPlayback(speaking: Boolean, thinking: Boolean) {
        TwoWayVoiceController.syncPlaybackState(speaking = speaking, thinking = thinking)
    }

    fun forceTwoWayListenNow() {
        TwoWayVoiceController.forceListenNow()
    }

    internal fun shouldSpeakVietnamesePrompt(settings: OfflineAiSettings): Boolean =
        settings.chatMode != ChatMode.ENGLISH_TUTOR && settings.language != ResponseLanguage.ENGLISH

    fun gentleNudgeLine(context: Context): String {
        val settings = OfflineAiPrefs.read(context.applicationContext)
        return if (shouldSpeakVietnamesePrompt(settings)) {
            "Bé ơi, Pipo vẫn đang nghe nè. Bé muốn kể gì tiếp không?"
        } else {
            "I'm still listening! Do you want to tell me something else?"
        }
    }

    fun idleGoodbyeLine(context: Context): String {
        val settings = OfflineAiPrefs.read(context.applicationContext)
        return if (shouldSpeakVietnamesePrompt(settings)) {
            "Khi nào bé muốn trò chuyện nữa thì bấm micro gọi Pipo nhé!"
        } else {
            "Tap the mic anytime you want to talk again!"
        }
    }

    fun stopNeural() {
        neuralGeneration++
        val session = activeSession
        activeSession = null
        session?.cancel()
        runCatching {
            activeTrack?.pause()
            activeTrack?.flush()
            activeTrack?.stop()
        }
        activeTrack = null
    }
}
