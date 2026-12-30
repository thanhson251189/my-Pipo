package com.pipo.offlineai

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt

/** Standalone preview player for Settings so users can audition Neural vs Android Vietnamese voice. */
object VietnameseVoicePreviewPlayer {
    private const val TAG = "PipoOfflineAI"
    private const val SAMPLE_TEXT = "Xin chào! Mình là Pipo nè, hôm nay bạn thấy thế nào?"
    private val LOCALE_VI = Locale.forLanguageTag("vi-VN")

    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    @Volatile
    private var generation = 0

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var activeSession: PcmAudioPlayer.StreamingPcmSession? = null

    @Volatile
    private var activeTts: TextToSpeech? = null

    fun play(context: Context) {
        val app = context.applicationContext
        stop()
        val gen = ++generation
        val settings = OfflineAiPrefs.read(app)
        _playing.value = true

        val useNeural = settings.viTtsEngine != VietnameseTtsEngine.ANDROID_TTS &&
            SherpaVietnameseTtsEngine.isAvailableFor(app)

        if (useNeural) {
            _message.value = "Đang tổng hợp bằng Neural offline..."
            executor.execute {
                val isMale = VietnameseVoiceCatalog.isSpeakerMale(settings.activeViVoiceId, settings.activeViSpeakerId)
                val tuned = VietnameseVoiceTuning.tuneNeuralVietnamese(
                    style = settings.viVoiceStyle,
                    moodPitch = 1.75f,
                    moodRate = 1.05f,
                    volume = 1f,
                    isMaleVoice = isMale,
                    paceMultiplier = settings.viSpeechPace.multiplier,
                )
                var session: PcmAudioPlayer.StreamingPcmSession? = null
                val result = SherpaVietnameseTtsEngine.synthesizeStreaming(
                    context = app,
                    text = SAMPLE_TEXT,
                    speed = tuned.synthesisSpeed,
                    speakerId = settings.activeViSpeakerId,
                ) { pcm, sr ->
                    if (gen != generation) {
                        session?.cancel()
                        return@synthesizeStreaming false
                    }
                    val current = session ?: PcmAudioPlayer.StreamingPcmSession(
                        sampleRate = (sr * tuned.playbackShift).roundToInt(),
                        volume = tuned.volume,
                        onTrackReady = { track ->
                            if (track != null) activeTrack = track else if (activeTrack != null) activeTrack = null
                        },
                        shouldStop = { gen != generation },
                    ).also {
                        session = it
                        activeSession = it
                        _message.value = "Đang phát bằng Neural offline (${settings.viVoiceStyle.label})."
                    }
                    current.enqueue(pcm)
                    true
                }
                val created = session
                if (created != null) {
                    if (gen != generation) created.cancel() else created.finishAndAwait()
                    if (activeSession === created) activeSession = null
                    if (gen == generation) _playing.value = false
                } else if (gen == generation && result.isFailure) {
                    main.post {
                        if (gen != generation) return@post
                        _message.value = "Neural offline lỗi, đang chuyển sang giọng Hệ thống..."
                        playWithAndroidTts(app, settings, gen)
                    }
                } else if (gen == generation) {
                    _playing.value = false
                }
            }
        } else {
            _message.value = "Đang chuẩn bị giọng Hệ thống..."
            playWithAndroidTts(app, settings, gen)
        }
    }

    fun stop() {
        generation++
        val session = activeSession
        activeSession = null
        session?.cancel()
        runCatching {
            activeTrack?.pause()
            activeTrack?.flush()
            activeTrack?.stop()
        }
        activeTrack = null
        val oldTts = activeTts
        activeTts = null
        main.post {
            runCatching { oldTts?.stop(); oldTts?.shutdown() }
        }
        _playing.value = false
    }

    private fun playWithAndroidTts(app: Context, settings: OfflineAiSettings, gen: Int) {
        var created: TextToSpeech? = null
        created = TextToSpeech(app) { status ->
            main.post {
                if (gen != generation || activeTts !== created) {
                    runCatching { created?.shutdown() }
                    return@post
                }
                val tts = created ?: return@post
                if (status != TextToSpeech.SUCCESS) {
                    finishWithMessage(gen, "Không khởi động được bộ đọc giọng nói của máy.")
                    return@post
                }
                val availability = tts.isLanguageAvailable(LOCALE_VI)
                if (availability < TextToSpeech.LANG_AVAILABLE) {
                    finishWithMessage(
                        gen,
                        "Máy chưa cài dữ liệu giọng Tiếng Việt trong Cài đặt Android → Chuyển văn bản thành giọng nói.",
                    )
                    return@post
                }
                tts.language = LOCALE_VI
                val voices = runCatching { tts.voices?.toList() }.getOrNull().orEmpty()
                val chosen = pickVietnameseVoice(voices, settings.viVoiceStyle == VietnameseVoiceStyle.PLAYFUL_BOY)
                chosen?.let { tts.voice = it }
                val isMale = chosen?.let { VietnameseVoiceTuning.isMaleVietnameseVoiceName(it.name) } ?: false
                val tuned = VietnameseVoiceTuning.tuneAndroidVietnamese(
                    style = settings.viVoiceStyle,
                    moodPitch = 1.75f,
                    moodRate = 1.05f,
                    volume = 1f,
                    isMaleVoice = isMale,
                    paceMultiplier = settings.viSpeechPace.multiplier,
                )
                val spoken = VietnameseVoiceTuning.normalizeVietnameseForTts(SAMPLE_TEXT)
                tts.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                tts.setPitch(tuned.pitch)
                tts.setSpeechRate(tuned.rate)
                val uttId = UUID.randomUUID().toString()
                val outFile = File(app.cacheDir, "pipo_vi_preview_$uttId.wav")
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId != uttId) return
                        executor.execute {
                            try {
                                val pcm = if (outFile.isFile) parseWavBytes(outFile.readBytes()) else null
                                if (pcm != null && gen == generation) {
                                    _message.value = "Đang phát bằng giọng Hệ thống (${settings.viVoiceStyle.label})."
                                    playPcm(pcm.first, pcm.second, tuned.playbackShift, tuned.volume, gen)
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "Preview playback failed: ${e.javaClass.simpleName}")
                            } finally {
                                outFile.delete()
                                if (gen == generation) {
                                    _playing.value = false
                                    main.post {
                                        if (activeTts === tts) {
                                            runCatching { tts.shutdown() }
                                            activeTts = null
                                        }
                                    }
                                }
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        outFile.delete()
                        finishWithMessage(gen, "Không phát được giọng Hệ thống tiếng Việt.")
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        outFile.delete()
                        finishWithMessage(gen, "Không phát được giọng Hệ thống tiếng Việt (mã $errorCode).")
                    }
                })
                val res = tts.synthesizeToFile(spoken, Bundle(), outFile, uttId)
                if (res != TextToSpeech.SUCCESS) {
                    outFile.delete()
                    finishWithMessage(gen, "Bộ đọc của máy từ chối tạo bản nghe thử.")
                }
            }
        }
        activeTts = created
    }

    private fun finishWithMessage(gen: Int, text: String) {
        if (gen == generation) {
            _message.value = text
            _playing.value = false
        }
        val old = activeTts
        activeTts = null
        runCatching { old?.shutdown() }
    }

    private fun pickVietnameseVoice(voices: List<Voice>, preferMale: Boolean): Voice? =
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

    private fun playPcm(pcm: ShortArray, baseRate: Int, shift: Float, volume: Float, gen: Int) {
        if (pcm.isEmpty() || baseRate <= 0 || gen != generation) return
        val sr = (baseRate * shift).roundToInt().coerceAtLeast(8_000)
        PcmAudioPlayer.playMonoPcm16(
            pcm = pcm,
            sampleRate = sr,
            volume = volume,
            onTrackReady = { track ->
                if (track != null) activeTrack = track else if (activeTrack != null) activeTrack = null
            },
            shouldStop = { gen != generation },
        )
    }

    private fun parseWavBytes(b: ByteArray): Pair<ShortArray, Int>? {
        fun le16(i: Int) = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)
        fun le32(i: Int) = le16(i) or (le16(i + 2) shl 16)
        fun tag(i: Int) = String(b, i, 4, Charsets.US_ASCII)
        if (b.size < 12 || tag(0) != "RIFF" || tag(8) != "WAVE") return null
        var p = 12
        var rate = 0
        var bits = 0
        while (p + 8 <= b.size) {
            val id = tag(p)
            val len = le32(p + 4)
            val body = p + 8
            when (id) {
                "fmt " -> {
                    if (body + 16 > b.size) return null
                    rate = le32(body + 4)
                    bits = le16(body + 14)
                }
                "data" -> {
                    if (bits != 16 || rate <= 0) return null
                    val bytes = if (len <= 0) b.size - body else min(len, b.size - body)
                    val n = bytes / 2
                    val pcm = ShortArray(n) { i ->
                        ((b[body + 2 * i].toInt() and 0xFF) or (b[body + 2 * i + 1].toInt() shl 8)).toShort()
                    }
                    return pcm to rate
                }
            }
            if (len < 0) return null
            p = body + len + (len and 1)
        }
        return null
    }
}
