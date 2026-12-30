package com.pipo.robot.ai.offline

import android.content.Context
import android.content.Intent
import android.media.AudioTrack
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.util.Log
import com.pipo.offlineai.ChatMode
import com.pipo.offlineai.OfflineAiPrefs
import com.pipo.offlineai.OfflineAiSettings
import com.pipo.offlineai.PcmAudioPlayer
import com.pipo.offlineai.ResponseLanguage
import com.pipo.offlineai.SherpaVietnameseTtsEngine
import com.pipo.offlineai.VietnameseVoiceCatalog
import com.pipo.offlineai.VietnameseVoiceStyle
import com.pipo.offlineai.VietnameseVoiceTuning
import com.pipo.robot.voice.TODDLER_RATE
import com.pipo.robot.voice.ToddlerVoice
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

data class PreparedSpeech(
    val isVietnamese: Boolean,
    val playbackShift: Float,
    val directPitch: Float,
    val directRate: Float,
)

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

    internal fun preferredSpeechLocaleTag(settings: OfflineAiSettings): String? = when {
        settings.chatMode == ChatMode.ENGLISH_TUTOR || settings.language == ResponseLanguage.ENGLISH -> "en-US"
        settings.language == ResponseLanguage.VIETNAMESE -> "vi-VN"
        else -> null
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
    ): PreparedSpeech {
        val wantVietnamese = isVietnameseText(text)
        if (!wantVietnamese) {
            runCatching {
                if (activeLang == "vi") {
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

        val settings = OfflineAiPrefs.read(context.applicationContext)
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
            paceMultiplier = settings.viSpeechPace.multiplier,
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

    fun synthesizeAndPlayNeural(
        context: Context,
        text: String,
        moodPitch: Float,
        moodRate: Float,
        volume: Float,
        isCancelled: () -> Boolean,
        onFallback: () -> Unit,
        onDone: () -> Unit,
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
                paceMultiplier = settings.viSpeechPace.multiplier,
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
