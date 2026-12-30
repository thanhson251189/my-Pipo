package com.pipo.robot.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.content.ComponentName
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.pipo.robot.BuildConfig
import com.pipo.robot.data.Mood
import com.pipo.robot.data.VoiceMode
import com.pipo.robot.engine.Sfx
import com.pipo.robot.engine.SpeechStyle
import com.pipo.robot.engine.SpeechStyles
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Anything that can make Pipo talk. Swap in a cloud/neural voice later without touching the app. */
interface VoiceEngine {
    val available: Boolean
    /** False while the engine is still starting up. */
    val ready: Boolean get() = true
    fun speak(text: String, mood: Mood, onStart: () -> Unit = {}, onDone: () -> Unit) // my-Pipo:
    fun stop()
    fun shutdown()
}

/** Delivery per mood: pitch + rate (+ volume for whispers). Young, bright, a bit robotic. */
data class Delivery(val pitch: Float, val rate: Float, val volume: Float = 1f)

/** Mood sets the baseline; the line itself (whisper, excited, sigh…) adjusts it. */
fun deliveryFor(m: Mood, style: SpeechStyle): Delivery {
    val d = deliveryFor(m)
    return when (style) {
        SpeechStyle.WHISPER -> Delivery(d.pitch - 0.1f, d.rate * 0.88f, 0.45f)
        SpeechStyle.EXCITED -> Delivery(d.pitch + 0.15f, d.rate * 1.08f)
        SpeechStyle.SIGH -> Delivery(d.pitch - 0.15f, d.rate * 0.88f, 0.85f)
        SpeechStyle.QUESTION -> Delivery(d.pitch + 0.05f, d.rate)
        else -> d
    }
}

/** Roughly how many characters per second the mouth should move at for this delivery. */
fun charsPerSecond(m: Mood, style: SpeechStyle, mode: VoiceMode): Float =
    if (mode == VoiceMode.SPOKEN) 13.5f * deliveryFor(m, style).rate * TODDLER_RATE else 11f

fun deliveryFor(m: Mood): Delivery = when (m) {
    Mood.SLEEPY -> Delivery(1.35f, 0.78f)
    Mood.EXCITED -> Delivery(1.95f, 1.22f)
    Mood.GRUMPY -> Delivery(1.4f, 1.0f)
    Mood.HAPPY, Mood.PROUD -> Delivery(1.75f, 1.08f)
    Mood.NERVOUS, Mood.EMBARRASSED -> Delivery(1.85f, 1.18f)
    Mood.MISCHIEVOUS -> Delivery(1.6f, 0.95f)
    Mood.BORED, Mood.LONELY -> Delivery(1.45f, 0.9f)
    else -> Delivery(1.7f, 1.02f)
}

/** Engine voice names that are male (there's no gender API; engines encode it in the name). */
private val MALE_VOICE = Regex("smtm|-iol-|-iom-|-tpd-|-gbd-|-rjs-|male", RegexOption.IGNORE_CASE)

/**
 * Pipo is a little boy: prefer an offline, installed, male English voice (US first). A female
 * voice pitched up reads as a girl; a male voice pitched up reads as a young boy.
 */
fun pickBoyVoice(voices: List<android.speech.tts.Voice>): android.speech.tts.Voice? =
    voices.filter { it.locale.language == "en" && MALE_VOICE.containsMatchIn(it.name) && "notInstalled" !in it.features.orEmpty() }
        .sortedWith(compareBy({ it.isNetworkConnectionRequired }, { it.locale.country != "US" }, { -it.quality }))
        .firstOrNull()

/** Toddlers talk a little slower than adults. Applied to TTS rate and to mouth timing alike. */
const val TODDLER_RATE = 0.9f

/**
 * Uses the phone's built-in TTS (offline on most devices). No API key. Each line is rendered to
 * a temp file and played back through [ToddlerVoice]'s shift so he sounds like a small boy; if
 * rendering fails it falls back to speaking directly.
 */
class AndroidTtsVoice(ctx: Context) : VoiceEngine {
    private val main = Handler(Looper.getMainLooper())
    private val callbacks = ConcurrentHashMap<String, () -> Unit>()
    private val appCtx = ctx.applicationContext
    private val cacheDir = appCtx.cacheDir
    private var tts: TextToSpeech? = connect()
    private var defaultEnglishVoice: android.speech.tts.Voice? = null // my-Pipo:
    /** Last time we had to reconnect to the engine (elapsed ms), so a broken engine can't make us spin. */
    private var lastReconnectAt = 0L
    @Volatile override var available = false
        private set

    /**
     * Binds to the phone's TTS engine. Only the instance currently in [tts] may report in: a late
     * answer from one we've already replaced is ignored.
     */
    private fun connect(): TextToSpeech {
        var created: TextToSpeech? = null
        created = TextToSpeech(appCtx) { status -> main.post { if (tts === created) onInit(status) } }
        return created
    }

    /**
     * The engine's process died (Android reclaims it in the background, or it was updated): this
     * TextToSpeech is unbound for good and every call fails with "not bound to TTS engine". Drop
     * it and bind a fresh one. Without this he stayed mute until Pipo's process restarted.
     */
    private fun reconnect(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastReconnectAt < RECONNECT_GAP_MS) return false
        lastReconnectAt = now
        Log.w(TAG, "TTS engine connection lost; reconnecting")
        val old = tts
        initDone = false
        available = false
        tts = null
        runCatching { old?.shutdown() }
        tts = connect()
        return true
    }
    /** Lines rendered to a file, waiting to be played shifted: utterance id → (file, volume, shift). */
    private class RenderedLine(val file: File, val volume: Float, val shift: Float, val intermediate: Boolean, val onStart: () -> Unit) // my-Pipo:
    private class StitchedTarget(val file: File, val shift: Float, val onResult: (File?, Float) -> Unit) // my-Pipo:
    private val rendered = ConcurrentHashMap<String, RenderedLine>() // my-Pipo:
    private val stitchedTargets = ConcurrentHashMap<String, StitchedTarget>() // my-Pipo:
    private val directStartCallbacks = ConcurrentHashMap<String, () -> Unit>() // my-Pipo:
    private val player = Executors.newSingleThreadExecutor()
    /** Bumped by [stop] so a playing line cuts off. */
    @Volatile private var generation = 0
    private val renderStart = ConcurrentHashMap<String, Long>()

    /** False until the engine has answered onInit. Lines asked for before that wait (briefly) instead of going silent. */
    @Volatile private var initDone = false
    override val ready: Boolean get() = initDone
    private class Waiting(
        val text: String,
        val spoken: String,
        val mood: Mood,
        val d: Delivery,
        val onStart: () -> Unit,
        val onDone: () -> Unit,
        val forceEnglish: Boolean,
        val intermediate: Boolean,
    ) // my-Pipo:
    private var waiting: Waiting? = null

    private fun onInit(status: Int) {
        try { setUp(status) } catch (e: Exception) {
            available = false
            Log.w(TAG, "TTS setup failed: ${e.javaClass.simpleName}")
        } finally {
            initDone = true
            waiting?.let { w ->
                waiting = null
                speakWithAndroidTts(w.text, w.spoken, w.mood, w.d, w.onStart, w.onDone, w.forceEnglish, w.intermediate)
            } // my-Pipo:
        }
    }

    private fun setUp(status: Int) {
        val t = tts ?: return
        if (status != TextToSpeech.SUCCESS) { Log.w(TAG, "TTS engine init failed (status $status)"); return }
        // the straight-speak fallback plays as media speech, like the shifted lines and the focus request
        t.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        val r = t.setLanguage(Locale.US)
        available = (r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED) ||
            com.pipo.robot.ai.offline.OfflineVoiceHook.hasVietnameseVoiceAvailable(t) // my-Pipo:
        if (available) {
            val voices = runCatching { t.voices?.toList() }.getOrNull().orEmpty()
            if (BuildConfig.DEBUG) Log.d("PipoVoice", "engine=${t.defaultEngine} voices=" +
                voices.filter { it.locale.language == "en" }.joinToString { "${it.name}${if (it.isNetworkConnectionRequired) "(net)" else ""}" })
            pickBoyVoice(voices)?.let { v -> defaultEnglishVoice = v; t.voice = v; if (BuildConfig.DEBUG) Log.d("PipoVoice", "using ${v.name}") } // my-Pipo:
        }
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                utteranceId?.let { directStartCallbacks.remove(it) }?.let { main.post(it) } // my-Pipo:
            }
            override fun onDone(utteranceId: String?) {
                utteranceId?.let { directStartCallbacks.remove(it) } // my-Pipo:
                val st = utteranceId?.let { stitchedTargets.remove(it) } // my-Pipo:
                if (st != null) { st.onResult(st.file, st.shift); return } // my-Pipo:
                val r = utteranceId?.let { rendered.remove(it) }
                if (r != null) play(utteranceId, r.file, r.volume, r.shift, r.intermediate, r.onStart) else finish(utteranceId) // my-Pipo:
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { failed(utteranceId) }
            override fun onError(utteranceId: String?, errorCode: Int) { failed(utteranceId) }
        })
    }

    private fun failed(id: String?) {
        id?.let { directStartCallbacks.remove(it) } // my-Pipo:
        id?.let { stitchedTargets.remove(it) }?.let { st -> st.file.delete(); st.onResult(null, 1f); return } // my-Pipo:
        id?.let { rendered.remove(it)?.file?.delete() } // my-Pipo:
        finish(id)
    }

    private fun finish(id: String?) {
        if (id == null) return
        callbacks.remove(id)?.let { main.post(it) }
    }

    /** Plays a rendered line [shift]x faster: higher pitch AND a smaller-sounding throat. */
    private fun play(
        id: String,
        file: File,
        volume: Float,
        shift: Float = ToddlerVoice.SHIFT,
        intermediate: Boolean = false, // my-Pipo:
        onStart: () -> Unit = {}, // my-Pipo:
    ) { // my-Pipo:
        val gen = generation
        if (player.isShutdown) { file.delete(); finish(id); return }
        player.execute {
            try {
                if (gen != generation) return@execute
                val pcm = parseWav(file.readBytes()) ?: return@execute
                if (pcm.data.isEmpty()) return@execute
                val sr = (pcm.rate * shift).roundToInt() // my-Pipo:
                val channelMask = if (pcm.channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO // my-Pipo:
                val minBuf = AudioTrack.getMinBufferSize(sr, channelMask, AudioFormat.ENCODING_PCM_16BIT) // my-Pipo:
                val bufBytes = maxOf(if (minBuf > 0) minBuf * 2 else sr / 5 * 2 * pcm.channels, 16_384) // my-Pipo:
                val track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sr)
                        .setChannelMask(channelMask).build())
                    .setBufferSizeInBytes(bufBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM) // my-Pipo:
                    .build()
                try {
                    track.setVolume(volume)
                    track.play()
                    main.post(onStart) // my-Pipo: sync bubble & mouth to real audio start
                    var off = 0
                    while (off < pcm.data.size && gen == generation) {
                        val count = minOf(4096, pcm.data.size - off)
                        val written = track.write(pcm.data, off, count, AudioTrack.WRITE_BLOCKING)
                        if (written <= 0) break
                        off += written
                    }
                    val totalFrames = (pcm.data.size / pcm.channels).toLong()
                    if (gen == generation) {
                        val silenceMs = if (intermediate) 50 else 120 // my-Pipo:
                        val silence = ShortArray((sr * silenceMs / 1000) * pcm.channels)
                        var soff = 0
                        while (soff < silence.size && gen == generation) {
                            val sc = minOf(4096, silence.size - soff)
                            val sw = track.write(silence, soff, sc, AudioTrack.WRITE_BLOCKING)
                            if (sw <= 0) break
                            soff += sw
                        }
                    }
                    if (BuildConfig.DEBUG) Log.d("PipoVoice", "toddler play ${pcm.rate}Hz→${sr}Hz ${totalFrames * 1000L / sr}ms, rendered in ${System.currentTimeMillis() - (renderStart.remove(id) ?: 0L)}ms")
                    val startMs = android.os.SystemClock.elapsedRealtime()
                    val headStart = track.playbackHeadPosition.toLong() and 0xFFFF_FFFFL
                    val maxWaitMs = ((totalFrames - headStart).coerceAtLeast(0L) * 1000L / sr) + 2_500L
                    while (gen == generation) {
                        val head = track.playbackHeadPosition.toLong() and 0xFFFF_FFFFL
                        if (head >= totalFrames) break
                        if (android.os.SystemClock.elapsedRealtime() - startMs >= maxWaitMs) break
                        Thread.sleep(20)
                    }
                    if (gen == generation) Thread.sleep(if (intermediate) 15L else 60L) // my-Pipo:
                    runCatching { track.pause(); track.flush(); track.stop() }
                } finally { track.release() }
            } catch (e: Exception) {
                // no output device, interrupted by stop/shutdown, unreadable file: this line is lost, the next one isn't
                if (e !is InterruptedException) Log.w(TAG, "line playback failed: ${e.javaClass.simpleName}")
            } finally {
                file.delete()
                finish(id)
            }
        }
    }

    override fun speak(text: String, mood: Mood, onStart: () -> Unit, onDone: () -> Unit) { // my-Pipo:
        val d = deliveryFor(mood, SpeechStyles.style(text))
        val spoken = text.replace("*", "").replace("...", ", ").replace("{N}", "").replace("(", "").replace(")", "").trim()
        if (spoken.isEmpty()) { main.post(onStart); main.post(onDone); return } // my-Pipo: avoid hanging TTS on empty line
        val segments = com.pipo.robot.ai.offline.OfflineVoiceHook.splitBilingualSpeech(appCtx, spoken) // my-Pipo:
        if (segments.size > 1) { // my-Pipo:
            val started = java.util.concurrent.atomic.AtomicBoolean(false)
            val fireStartOnce: () -> Unit = { if (started.compareAndSet(false, true)) onStart() }
            speakBilingualStitched(segments, mood, d, generation, fireStartOnce, onDone)
            return
        }
        if (segments.size == 1 && segments[0].isEnglish) { // my-Pipo:
            speakWithAndroidTts(text, segments[0].text, mood, d, onStart, onDone, forceEnglish = true)
            return
        }
        if (com.pipo.robot.ai.offline.OfflineVoiceHook.shouldUseNeuralVietnamese(appCtx, spoken)) { // my-Pipo:
            val gen = generation
            com.pipo.robot.ai.offline.OfflineVoiceHook.synthesizeAndPlayNeural(
                context = appCtx,
                text = spoken,
                moodPitch = d.pitch,
                moodRate = d.rate,
                volume = d.volume,
                isCancelled = { gen != generation },
                onFallback = { main.post { if (gen == generation) speakWithAndroidTts(text, spoken, mood, d, onStart, onDone) else onDone() } },
                onDone = { main.post(onDone) },
                onStart = { main.post(onStart) },
            )
            return
        }
        speakWithAndroidTts(text, spoken, mood, d, onStart, onDone)
    }

    private fun speakBilingualStitched( // my-Pipo:
        segments: List<com.pipo.offlineai.BilingualSpeechChunk>,
        mood: Mood,
        d: Delivery,
        gen: Int,
        onStart: () -> Unit,
        onDone: () -> Unit,
    ) {
        if (!initDone || !available || tts == null || player.isShutdown) {
            speakBilingualSegments(segments, 0, mood, d, gen, onStart, onDone)
            return
        }
        val results = arrayOfNulls<com.pipo.offlineai.RawSpeechSegment>(segments.size)
        val remaining = java.util.concurrent.atomic.AtomicInteger(segments.size)
        val failedAny = java.util.concurrent.atomic.AtomicBoolean(false)
        val finished = java.util.concurrent.atomic.AtomicBoolean(false)
        val ttsQueue = ArrayDeque<Pair<Int, com.pipo.offlineai.BilingualSpeechChunk>>()

        fun maybeComplete() {
            if (remaining.decrementAndGet() > 0) return
            if (!finished.compareAndSet(false, true)) return
            main.post {
                if (gen != generation) { onDone(); return@post }
                val ordered = results.filterNotNull()
                if (failedAny.get() || ordered.size != segments.size) {
                    speakBilingualSegments(segments, 0, mood, d, gen, onStart, onDone)
                    return@post
                }
                player.execute {
                    if (gen != generation) { main.post(onDone); return@execute }
                    val stitched = com.pipo.offlineai.BilingualAudioStitcher.stitch(ordered)
                    if (stitched.pcm16.isEmpty()) {
                        main.post {
                            if (gen == generation) speakBilingualSegments(segments, 0, mood, d, gen, onStart, onDone)
                            else onDone()
                        }
                        return@execute
                    }
                    com.pipo.robot.ai.offline.OfflineVoiceHook.playStitchedPcm(
                        speech = stitched,
                        volume = d.volume,
                        isCancelled = { gen != generation },
                        onStart = { main.post(onStart) },
                        onDone = { main.post(onDone) },
                    )
                }
            }
        }

        fun drainTtsQueue() {
            if (gen != generation || finished.get()) return
            val next = ttsQueue.removeFirstOrNull() ?: return
            val (idx, seg) = next
            val t = tts
            if (t == null || !available) {
                failedAny.set(true)
                maybeComplete()
                drainTtsQueue()
                return
            }
            val id = UUID.randomUUID().toString()
            val file = File(cacheDir, "pipo_bi_$id.wav")
            val prepared = com.pipo.robot.ai.offline.OfflineVoiceHook.prepareVoiceFor(
                appCtx, t, seg.text, defaultEnglishVoice, d.pitch, d.rate, d.volume,
                forceEnglish = seg.isEnglish, matchVietnameseTone = true,
            )
            stitchedTargets[id] = StitchedTarget(file, prepared.playbackShift) { outFile, shift ->
                if (outFile == null || gen != generation || player.isShutdown) {
                    outFile?.delete()
                    failedAny.set(true)
                    maybeComplete()
                    main.post { drainTtsQueue() }
                    return@StitchedTarget
                }
                player.execute {
                    val segRaw = try {
                        val pcm = parseWav(outFile.readBytes())
                        if (pcm == null || pcm.data.isEmpty()) null
                        else {
                            val mono = if (pcm.channels == 2) {
                                ShortArray(pcm.data.size / 2) { i ->
                                    ((pcm.data[i * 2].toInt() + pcm.data[i * 2 + 1].toInt()) / 2).toShort()
                                }
                            } else pcm.data
                            com.pipo.offlineai.RawSpeechSegment(mono, pcm.rate, shift, isEnglish = seg.isEnglish)
                        }
                    } catch (_: Exception) {
                        null
                    } finally {
                        outFile.delete()
                    }
                    if (segRaw == null) failedAny.set(true) else results[idx] = segRaw
                    maybeComplete()
                }
                main.post { drainTtsQueue() }
            }
            val res = runCatching { t.synthesizeToFile(seg.text, Bundle(), file, id) }.getOrDefault(TextToSpeech.ERROR)
            if (res != TextToSpeech.SUCCESS) {
                stitchedTargets.remove(id)
                file.delete()
                failedAny.set(true)
                maybeComplete()
                drainTtsQueue()
            }
        }

        main.postDelayed({
            if (finished.compareAndSet(false, true) && gen == generation) {
                speakBilingualSegments(segments, 0, mood, d, gen, onStart, onDone)
            }
        }, 8_000L)

        for ((idx, seg) in segments.withIndex()) {
            if (!seg.isEnglish && com.pipo.robot.ai.offline.OfflineVoiceHook.shouldUseNeuralVietnamese(appCtx, seg.text)) {
                com.pipo.robot.ai.offline.OfflineVoiceHook.synthesizeNeuralSegmentAsync(
                    context = appCtx,
                    text = seg.text,
                    moodPitch = d.pitch,
                    moodRate = d.rate,
                    volume = d.volume,
                    intermediate = idx < segments.lastIndex,
                    isCancelled = { gen != generation || finished.get() },
                ) { raw ->
                    if (raw == null) failedAny.set(true) else results[idx] = raw
                    maybeComplete()
                }
            } else {
                ttsQueue.addLast(idx to seg)
            }
        }
        // Queue Android TTS segments strictly one after another so voice/pitch never overwrite each other.
        drainTtsQueue()
    }

    private fun speakBilingualSegments( // my-Pipo:
        segments: List<com.pipo.offlineai.BilingualSpeechChunk>,
        idx: Int,
        mood: Mood,
        d: Delivery,
        gen: Int,
        onStart: () -> Unit,
        onDone: () -> Unit,
    ) {
        if (gen != generation || idx >= segments.size) { main.post(onDone); return }
        val seg = segments[idx]
        val isIntermediate = idx < segments.lastIndex
        val next: () -> Unit = { main.post { speakBilingualSegments(segments, idx + 1, mood, d, gen, onStart, onDone) } }
        if (seg.isEnglish) {
            speakWithAndroidTts(seg.text, seg.text, mood, d, onStart, next, forceEnglish = true, intermediate = isIntermediate)
        } else if (com.pipo.robot.ai.offline.OfflineVoiceHook.shouldUseNeuralVietnamese(appCtx, seg.text)) {
            com.pipo.robot.ai.offline.OfflineVoiceHook.synthesizeAndPlayNeural(
                context = appCtx,
                text = seg.text,
                moodPitch = d.pitch,
                moodRate = d.rate,
                volume = d.volume,
                isCancelled = { gen != generation },
                onFallback = { main.post { if (gen == generation) speakWithAndroidTts(seg.text, seg.text, mood, d, onStart, next, intermediate = isIntermediate) else onDone() } },
                onDone = { next() },
                intermediate = isIntermediate,
                onStart = { main.post(onStart) },
            )
        } else {
            speakWithAndroidTts(seg.text, seg.text, mood, d, onStart, next, intermediate = isIntermediate)
        }
    }

    private fun speakWithAndroidTts(text: String, spoken: String, mood: Mood, d: Delivery, onStart: () -> Unit, onDone: () -> Unit, forceEnglish: Boolean = false, intermediate: Boolean = false) { // my-Pipo:
        val t = tts
        if (!initDone && t != null) {
            // cold start: TTS is still waking up. Hold the newest line for up to 3 s.
            waiting?.let { main.post(it.onDone) }
            val w = Waiting(text, spoken, mood, d, onStart, onDone, forceEnglish, intermediate) // my-Pipo:
            waiting = w
            main.postDelayed({ if (waiting === w) { waiting = null; onDone() } }, 3000)
            return
        }
        if (!available || t == null) { onDone(); return }
        val id = UUID.randomUUID().toString()
        callbacks[id] = onDone
        t.setPitch(ToddlerVoice.ttsPitch(d.pitch))
        t.setSpeechRate(ToddlerVoice.ttsRate(d.rate))
        val prepared = com.pipo.robot.ai.offline.OfflineVoiceHook.prepareVoiceFor(
            appCtx, t, spoken, defaultEnglishVoice, d.pitch, d.rate, d.volume, forceEnglish = forceEnglish,
        ) // my-Pipo:
        val file = File(cacheDir, "pipo_say_$id.wav")
        rendered[id] = RenderedLine(file, d.volume, prepared.playbackShift, intermediate, onStart) // my-Pipo:
        renderStart[id] = System.currentTimeMillis()
        if (t.synthesizeToFile(spoken, Bundle(), file, id) == TextToSpeech.SUCCESS) return
        // couldn't render: say it straight (no shift → plain pitch/rate)
        rendered.remove(id)
        renderStart.remove(id)
        directStartCallbacks[id] = onStart // my-Pipo:
        t.setPitch(prepared.directPitch) // my-Pipo:
        t.setSpeechRate(prepared.directRate) // my-Pipo:
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, d.volume) }
        if (t.speak(spoken, TextToSpeech.QUEUE_FLUSH, params, id) == TextToSpeech.SUCCESS) return
        // Both refused: the engine is gone, and no progress callback will ever come for this id.
        directStartCallbacks.remove(id) // my-Pipo:
        callbacks.remove(id)
        if (reconnect()) {
            // say this same line as soon as the fresh engine is up (the cold-start wait handles it)
            speakWithAndroidTts(text, spoken, mood, d, onStart, onDone, forceEnglish = forceEnglish, intermediate = intermediate) // my-Pipo:
        } else onDone()
    }

    override fun stop() {
        generation++
        com.pipo.robot.ai.offline.OfflineVoiceHook.stopNeural() // my-Pipo:
        waiting?.let { w -> waiting = null; main.post(w.onDone) }
        tts?.stop()
        directStartCallbacks.clear() // my-Pipo:
        val pendingStitched = stitchedTargets.values.toList(); stitchedTargets.clear() // my-Pipo:
        pendingStitched.forEach { it.file.delete(); it.onResult(null, 1f) } // my-Pipo:
        rendered.values.forEach { it.file.delete() }; rendered.clear() // my-Pipo:
        val pending = callbacks.values.toList(); callbacks.clear()
        pending.forEach { main.post(it) }
    }

    override fun shutdown() { stop(); tts?.shutdown(); tts = null; player.shutdownNow() }

    private companion object {
        const val TAG = "PipoVoice"
        const val RECONNECT_GAP_MS = 2_000L
    }
}

/** Chirp-language voice. Always available. */
class BabbleVoice(private val synth: SoundSynth) : VoiceEngine {
    private val main = Handler(Looper.getMainLooper())
    override val available = true
    override fun speak(text: String, mood: Mood, onStart: () -> Unit, onDone: () -> Unit) { // my-Pipo:
        onStart()
        synth.babble(text, mood, deliveryFor(mood, SpeechStyles.style(text)).volume) { main.post(onDone) }
    }
    override fun stop() {}
    override fun shutdown() {}
}

/**
 * Real audio focus for one spoken line: transient and duckable, so music/video from another app
 * is lowered for a moment (never told to stop for good) and comes back the instant he finishes.
 * Requested only by [SpeechController] right before a line is heard; nothing else asks for focus.
 */
class SystemAudioFocus(ctx: Context) : AudioFocusPort {
    private val audio = ctx.applicationContext.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var req: AudioFocusRequest? = null

    override fun request(onLoss: (FocusLoss) -> Unit): Boolean {
        abandon()
        val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener({ change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> onLoss(FocusLoss.PERMANENT)
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> onLoss(FocusLoss.TRANSIENT)
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> onLoss(FocusLoss.DUCK)
                    else -> Unit // AUDIOFOCUS_GAIN: nothing to resume, his lines are short
                }
            }, main)
            .build()
        val granted = runCatching { audio.requestAudioFocus(r) }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (granted) req = r
        return granted
    }

    override fun abandon() {
        val r = req ?: return
        req = null
        runCatching { audio.abandonAudioFocusRequest(r) }
    }
}

/**
 * What the app actually uses. SPOKEN → tiny chirp + TTS words (falls back to babble if the phone
 * has no TTS). BEEPS → babble only. SILENT → nothing. Every line goes through one
 * [SpeechController], which owns its lifecycle and its audio focus.
 */
class PipoVoice(ctx: Context, focus: AudioFocusPort = SystemAudioFocus(ctx)) {
    private val appCtx = ctx.applicationContext // my-Pipo:
    val synth = SoundSynth()
    private val tts: VoiceEngine = AndroidTtsVoice(ctx)
    private val babble: VoiceEngine = BabbleVoice(synth)
    private val main = Handler(Looper.getMainLooper())
    private val controller = SpeechController(focus, { ms, block -> main.postDelayed(block, ms) }, { tts.stop(); babble.stop() })
    var mode: VoiceMode = VoiceMode.SPOKEN
    /** True from the moment a line starts until it has ended and released its focus. */
    val speaking: Boolean get() = controller.busy
    @Volatile private var lastSpokeAt = 0L
    /** Can he talk right now? (TTS finished starting, or he isn't using TTS.) */
    val ready: Boolean get() = mode != VoiceMode.SPOKEN || tts.ready

    /**
     * True while Pipo is making sound, plus a short tail. Android reports his own TTS and chirps
     * as "music active", so music detection must ignore readings taken while he's audible.
     */
    fun audibleRecently(now: Long = System.currentTimeMillis(), tailMs: Long = 4000L): Boolean =
        speaking || now - lastSpokeAt < tailMs || synth.audibleUntil == Long.MAX_VALUE || now - synth.audibleUntil < tailMs

    fun speak(text: String, mood: Mood, onStart: () -> Unit = {}, onDone: () -> Unit) { // my-Pipo:
        val style = SpeechStyles.style(text)
        val paceMs = (text.length * 1000L / charsPerSecond(mood, style, mode).toDouble()).toLong().coerceIn(700L, 6_000L)
        // Another app has the sound and you didn't ask him anything: he mouths the line silently,
        // at normal talking pace, so the conversation moves on without talking over your media.
        val audible = mode != VoiceMode.SILENT && PipoVoiceListener.speechAllowed()
        // debug builds: why a line was silent, so "he didn't talk" reports can be traced
        if (BuildConfig.DEBUG && !audible) Log.d("PipoVoice", "line muted: ${if (mode == VoiceMode.SILENT) "voice set to silent" else "another app is playing"}")
        if (!audible) onStart() // my-Pipo:
        controller.speak(
            audible = audible,
            silentMs = if (mode == VoiceMode.SILENT) 0L else paceMs,
            // Scale watchdog with reply length so long offline/neural replies never get cut mid-sentence.
            watchdogMs = com.pipo.robot.ai.offline.OfflineVoiceHook.watchdogMs(appCtx, text, paceMs), // my-Pipo:
            play = { done ->
                // Non-verbal colour on top of the words: a giggle before a laugh line, a sigh before a sigh.
                when (style) {
                    SpeechStyle.LAUGH -> synth.sfx(Sfx.GIGGLE)
                    SpeechStyle.SIGH -> synth.sfx(Sfx.SIGH)
                    else -> Unit
                }
                // a TTS engine that is still (re)connecting holds the line itself, so don't drop to beeps
                if (mode == VoiceMode.SPOKEN && (tts.available || !tts.ready || com.pipo.robot.ai.offline.OfflineVoiceHook.shouldUseNeuralVietnamese(appCtx, text))) tts.speak(text, mood, onStart, done) // my-Pipo:
                else babble.speak(text, mood, onStart, done) // my-Pipo:
            },
            onDone = { lastSpokeAt = System.currentTimeMillis(); onDone() },
        )
    }

    /** Stop talking now and give the sound back (backgrounded, interrupted). He can speak again right after. */
    fun stop() { controller.cancel() }
    fun shutdown() { controller.cancel(); tts.shutdown() }
}

/** Speech recognition — only started when the user taps the mic. Never continuous. */
class SpeechInput(private val ctx: Context) {
    private var rec: SpeechRecognizer? = null
    val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(ctx)

    private var lastPartial = ""
    private var deliverNow: ((String?) -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())
    /** Bumped per session so a late callback or watchdog from an old session does nothing. */
    private var session = 0
    /** Debug builds only: a device test can pin the recogniser (DebugEarsReceiver --es use pkg/.Cls). */
    private fun debugService(): ComponentName? =
        if (!BuildConfig.DEBUG) null
        else ctx.getSharedPreferences("pipo_debug", Context.MODE_PRIVATE).getString("recogniser", null)?.let { ComponentName.unflattenFromString(it) }

    /**
     * Listens for one utterance. Tolerates a natural pause mid-sentence; a "busy"/client hiccup
     * (common right after the previous session) retries once instead of failing.
     */
    fun start(
        onPartial: (String) -> Unit,
        onLevel: (Float) -> Unit,
        onResult: (String?) -> Unit,
        retry: Boolean = true,
        preferOffline: Boolean = true, // my-Pipo: fall back cleanly if offline pack is missing
    ) {
        stop()
        val startedAt = android.os.SystemClock.elapsedRealtime() // my-Pipo:
        val svc = debugService()
        val r = (svc?.let { runCatching { SpeechRecognizer.createSpeechRecognizer(ctx, it) }.getOrNull() })
            ?: SpeechRecognizer.createSpeechRecognizer(ctx)
        if (BuildConfig.DEBUG) Log.d(TAG, "recogniser=${svc?.packageName ?: "default"} preferOffline=$preferOffline")
        rec = r
        lastPartial = ""
        val my = ++session
        var delivered = false
        var peakDb = -100f
        fun deliver(v: String?) {
            if (delivered || my != session) return
            delivered = true; deliverNow = null
            val text = v?.takeIf { it.isNotBlank() } ?: lastPartial.takeIf { it.isNotBlank() }
            if (BuildConfig.DEBUG) Log.d(TAG, "result chars=${text?.length ?: 0} peakDb=$peakDb")
            // the session is over: let go of the recogniser (and the mic) right away
            if (rec === r) { rec = null; runCatching { r.destroy() } }
            onResult(text)
        }
        deliverNow = { v -> deliver(v) }
        // Some recognisers never call back at all (no result, no error). Never leave him "listening" forever.
        main.postDelayed({ if (my == session && !delivered) { Log.w(TAG, "recogniser never answered; ending session"); deliver(null) } }, SESSION_CAP_MS)
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { if (BuildConfig.DEBUG) Log.d(TAG, "ready") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) { if (rmsdB > peakDb) peakDb = rmsdB; onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)) }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                if (my != session) return
                val elapsed = android.os.SystemClock.elapsedRealtime() - startedAt // my-Pipo:
                Log.w(TAG, "recogniser error $error (preferOffline=$preferOffline, retry=$retry, elapsed=${elapsed}ms)")
                when (com.pipo.robot.ai.offline.OfflineVoiceHook.decideSpeechRetry(error, preferOffline, retry, elapsed, lastPartial.isNotBlank())) { // my-Pipo:
                    com.pipo.robot.ai.offline.SpeechRetryAction.RETRY_OFFLINE -> {
                        delivered = true
                        main.postDelayed({ if (my == session) start(onPartial, onLevel, onResult, retry = false, preferOffline = preferOffline) }, 350)
                        return
                    }
                    com.pipo.robot.ai.offline.SpeechRetryAction.RETRY_ONLINE -> {
                        delivered = true
                        if (rec === r) { rec = null; runCatching { r.destroy() } }
                        main.postDelayed({ if (my == session) start(onPartial, onLevel, onResult, retry = false, preferOffline = false) }, 150)
                        return
                    }
                    com.pipo.robot.ai.offline.SpeechRetryAction.NONE -> deliver(null)
                }
            }
            override fun onResults(results: Bundle?) {
                if (my != session) return
                deliver(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
            }
            override fun onPartialResults(partialResults: Bundle?) {
                if (my != session) return
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { lastPartial = it; onPartial(it) }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            if (preferOffline) { // my-Pipo: only prefer offline on the first attempt
                // On-device recognition. The online half can come back empty when the network path to
                // Google's speech servers is filtered (e.g. an ad-blocking Private DNS), and then even a
                // clear "hello" ends as "no speech". Offline also keeps your voice on the phone.
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            // people pause mid-sentence, especially when talking to a little robot
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        }
        com.pipo.robot.ai.offline.OfflineVoiceHook.configureRecognizerIntent(ctx, intent) // my-Pipo:
        runCatching { r.startListening(intent) }.onFailure { Log.w(TAG, "startListening failed: ${it.javaClass.simpleName}"); deliver(null) }
    }

    /** "I'm done talking": keeps what was said (the recognizer finishes, or what it heard so far is used). */
    fun finish() {
        val r = rec ?: return
        runCatching { r.stopListening() }
        // some recognizers never deliver after stopListening: use what we heard
        val my = session
        main.postDelayed({ if (my == session) deliverNow?.invoke(null) }, 1200)
    }

    fun stop() {
        session++
        deliverNow = null
        rec?.let { runCatching { it.cancel() }; runCatching { it.destroy() } }
        rec = null
    }

    private companion object {
        const val TAG = "PipoEars"
        /** Longest one "Speak to Pipo" turn may last before we end it ourselves. */
        const val SESSION_CAP_MS = 15_000L
    }
}
