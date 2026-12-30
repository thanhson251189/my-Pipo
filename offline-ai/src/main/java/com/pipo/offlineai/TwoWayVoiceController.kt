package com.pipo.offlineai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.Vad
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

interface TwoWayVoiceCallbacks {
    fun onTranscript(text: String)
    fun onBargeIn()
    fun onGentleNudge()
    fun onIdleGoodbye()
    fun onError(message: String)
}

/**
 * Continuous hands-free offline voice capture loop using Silero VAD, Whisper/Zipformer ASR,
 * and hardware AEC/NS for speaker echo protection and barge-in interruption.
 */
object TwoWayVoiceController {
    private const val TAG = "PipoOfflineAI"
    private const val SAMPLE_RATE = 16_000
    private const val CHUNK_SAMPLES = 512
    private const val PRE_ROLL_CHUNKS = 18
    private const val MIN_SEGMENT_SAMPLES = 4_000
    private const val ACOUSTIC_TAIL_MS = 280L

    private val _phase = MutableStateFlow(TwoWayVoicePhase.IDLE)
    val phase: StateFlow<TwoWayVoicePhase> = _phase.asStateFlow()

    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel.asStateFlow()

    private val _usingOfflineStt = MutableStateFlow(false)
    val usingOfflineStt: StateFlow<Boolean> = _usingOfflineStt.asStateFlow()

    private val running = AtomicBoolean(false)
    private val forceListenFlag = AtomicBoolean(false)
    private val sessionGen = AtomicLong(0L)
    private val syncGuard = TwoWaySyncGuard()

    @Volatile
    private var pipoSpeaking = false

    @Volatile
    private var pipoThinking = false

    @Volatile
    private var endedByError = false

    @Volatile
    private var captureThread: Thread? = null

    @Volatile
    private var lastStoppedThread: Thread? = null

    @Volatile
    private var activeRecord: AudioRecord? = null

    internal fun preferredAudioSources(bargeInEnabled: Boolean): IntArray =
        if (bargeInEnabled) {
            intArrayOf(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC,
            )
        } else {
            intArrayOf(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC,
            )
        }

    fun isRunning(): Boolean = running.get()

    fun endedWithError(): Boolean = endedByError

    fun syncPlaybackState(speaking: Boolean, thinking: Boolean) {
        val nowMs = SystemClock.elapsedRealtime()
        val (effectiveSpeaking, effectiveThinking) = synchronized(syncGuard) {
            syncGuard.reconcile(nowMs, speaking, thinking)
        }
        pipoSpeaking = effectiveSpeaking
        pipoThinking = effectiveThinking
        if (!running.get()) return
        when {
            effectiveSpeaking && _phase.value != TwoWayVoicePhase.SPEAKING -> _phase.value = TwoWayVoicePhase.SPEAKING
            !effectiveSpeaking && effectiveThinking && _phase.value != TwoWayVoicePhase.THINKING -> _phase.value = TwoWayVoicePhase.THINKING
        }
    }

    fun forceListenNow() {
        synchronized(syncGuard) { syncGuard.reset() }
        pipoSpeaking = false
        pipoThinking = false
        forceListenFlag.set(true)
        if (running.get()) {
            _phase.value = TwoWayVoicePhase.LISTENING
        }
    }

    fun start(context: Context, callbacks: TwoWayVoiceCallbacks): Boolean {
        val app = context.applicationContext
        if (!SherpaOfflineSttEngine.isAvailableFor(app)) return false
        if (running.get()) return true

        val myGen = sessionGen.incrementAndGet()
        val prevThread = lastStoppedThread
        endedByError = false
        synchronized(syncGuard) { syncGuard.reset() }
        running.set(true)
        forceListenFlag.set(false)
        pipoSpeaking = false
        pipoThinking = false
        _usingOfflineStt.value = true
        _phase.value = TwoWayVoicePhase.LISTENING
        _micLevel.value = 0f

        val thread = Thread({
            runCaptureLoop(myGen, prevThread, app, callbacks)
        }, "pipo-twoway-ears").apply {
            isDaemon = true
            start()
        }
        captureThread = thread
        return true
    }

    fun stop() {
        // Advance sessionGen first so a stopping thread cannot touch state or fire onError into a new session.
        sessionGen.incrementAndGet()
        val wasRunning = running.getAndSet(false)
        val thread = captureThread
        captureThread = null
        val rec = activeRecord
        activeRecord = null
        if (thread != null) lastStoppedThread = thread
        if (wasRunning) {
            // AudioRecord.read(READ_BLOCKING) ignores Thread.interrupt(); stop() unblocks it without blocking Main.
            runCatching { rec?.stop() }
            runCatching { thread?.interrupt() }
        }
        synchronized(syncGuard) { syncGuard.reset() }
        endedByError = false
        _usingOfflineStt.value = false
        _micLevel.value = 0f
        _phase.value = TwoWayVoicePhase.IDLE
        pipoSpeaking = false
        pipoThinking = false
        forceListenFlag.set(false)
    }

    @SuppressLint("MissingPermission")
    private fun openAudioRecord(preferBargeIn: Boolean, bufferBytes: Int): Pair<AudioRecord, Int>? {
        for (source in preferredAudioSources(preferBargeIn)) {
            val candidate = runCatching {
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes,
                )
            }.onFailure { e ->
                Log.w(TAG, "AudioRecord ctor failed for source=$source: ${e.javaClass.simpleName}: ${e.message}")
            }.getOrNull() ?: continue
            if (candidate.state != AudioRecord.STATE_INITIALIZED) {
                Log.w(TAG, "AudioRecord not initialized for source=$source")
                runCatching { candidate.release() }
                continue
            }
            val started = runCatching { candidate.startRecording() }
                .onFailure { e -> Log.w(TAG, "AudioRecord startRecording failed for source=$source: ${e.javaClass.simpleName}") }
                .isSuccess
            if (started && candidate.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                return candidate to source
            }
            Log.w(TAG, "AudioRecord did not enter RECORDING state for source=$source")
            runCatching {
                candidate.stop()
                candidate.release()
            }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun runCaptureLoop(
        myGen: Long,
        prevThread: Thread?,
        app: Context,
        callbacks: TwoWayVoiceCallbacks,
    ) {
        var vad: Vad? = null
        var record: AudioRecord? = null
        var aec: AcousticEchoCanceler? = null
        var ns: NoiseSuppressor? = null
        try {
            // Wait for any previous session thread off Main so AudioRecord handles never overlap.
            if (prevThread != null && prevThread !== Thread.currentThread()) {
                runCatching { prevThread.join(2_500L) }
            }
            if (sessionGen.get() != myGen || !running.get()) return

            val initialSettings = OfflineAiPrefs.read(app)
            vad = SherpaOfflineSttEngine.createVad(app, kidFriendly = initialSettings.kidFriendlyVoice)
                .getOrElse { t ->
                    Log.w(TAG, "Two-way voice could not create VAD: ${t.message}")
                    failAndStop(myGen, callbacks, "Không khởi tạo được bộ phát hiện giọng nói offline.")
                    return
                }
            if (sessionGen.get() != myGen || !running.get()) return

            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuf <= 0) {
                failAndStop(myGen, callbacks, "Thiết bị không hỗ trợ ghi âm 16 kHz.")
                return
            }
            val bufferBytes = maxOf(minBuf * 2, CHUNK_SAMPLES * 2 * 4)
            val opened = openAudioRecord(initialSettings.bargeInEnabled, bufferBytes)
            if (opened == null) {
                failAndStop(myGen, callbacks, "Không khởi tạo được micro.")
                return
            }
            record = opened.first
            val audioSource = opened.second
            if (sessionGen.get() != myGen || !running.get()) return
            activeRecord = record

            var hasAec = false
            if (AcousticEchoCanceler.isAvailable()) {
                runCatching {
                    aec = AcousticEchoCanceler.create(record.audioSessionId)?.apply {
                        enabled = true
                        hasAec = enabled
                    }
                }.onFailure { e ->
                    Log.w(TAG, "AEC setup failed: ${e.javaClass.simpleName}")
                }
            }
            if (NoiseSuppressor.isAvailable()) {
                runCatching {
                    ns = NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true }
                }.onFailure { e ->
                    Log.w(TAG, "NoiseSuppressor setup failed: ${e.javaClass.simpleName}")
                }
            }
            Log.i(TAG, "Two-way AudioRecord started: source=$audioSource, hasAec=$hasAec, ns=${ns?.enabled == true}")

            val pcmBuf = ShortArray(CHUNK_SAMPLES)
            val floatBuf = FloatArray(CHUNK_SAMPLES)
            val preRoll = ArrayDeque<FloatArray>(PRE_ROLL_CHUNKS)
            val bargeInDetector = BargeInDetector()
            val silenceTracker = SilenceNudgeTracker()

            val startNow = SystemClock.elapsedRealtime()
            silenceTracker.onListeningStarted(startNow)
            var wasSpeaking = false
            var acousticTailUntilMs = 0L

            while (running.get() && sessionGen.get() == myGen && !Thread.currentThread().isInterrupted) {
                val read = record.read(pcmBuf, 0, CHUNK_SAMPLES, AudioRecord.READ_BLOCKING)
                if (sessionGen.get() != myGen || !running.get()) break
                if (read < 0) {
                    failAndStop(myGen, callbacks, "Lỗi đọc dữ liệu micro ($read).")
                    return
                }
                if (read == 0) continue

                val sampleCount = read
                for (i in 0 until sampleCount) {
                    floatBuf[i] = pcmBuf[i] / 32768f
                }
                val chunk = if (sampleCount == CHUNK_SAMPLES) floatBuf else floatBuf.copyOf(sampleCount)
                val rms = computeRms(chunk)
                _micLevel.value = (rms * 5f).coerceIn(0f, 1f)

                val nowMs = SystemClock.elapsedRealtime()
                val settings = OfflineAiPrefs.read(app)

                if (forceListenFlag.getAndSet(false)) {
                    vad.reset()
                    vad.clear()
                    bargeInDetector.reset()
                    acousticTailUntilMs = 0L
                    wasSpeaking = false
                    silenceTracker.onListeningStarted(nowMs)
                    _phase.value = TwoWayVoicePhase.LISTENING
                }

                // Store a rolling pre-roll copy so interrupting syllables are preserved on barge-in.
                if (preRoll.size >= PRE_ROLL_CHUNKS) preRoll.removeFirst()
                preRoll.addLast(chunk.copyOf())

                if (pipoSpeaking) {
                    if (!wasSpeaking) {
                        wasSpeaking = true
                        vad.reset()
                        vad.clear()
                        bargeInDetector.onSpeechStarted(nowMs)
                        _phase.value = TwoWayVoicePhase.SPEAKING
                    }
                    if (settings.bargeInEnabled) {
                        vad.acceptWaveform(chunk)
                        if (bargeInDetector.onFrame(nowMs, vad.isSpeechDetected(), rms, hasAec)) {
                            synchronized(syncGuard) { syncGuard.onBargeIn(nowMs) }
                            pipoSpeaking = false
                            pipoThinking = false
                            wasSpeaking = false
                            bargeInDetector.reset()
                            vad.reset()
                            vad.clear()
                            // Replay pre-roll chunks so the first interrupted word is not clipped.
                            for (rolled in preRoll) {
                                vad.acceptWaveform(rolled)
                            }
                            preRoll.clear()
                            silenceTracker.onSpeechActivity(nowMs)
                            _phase.value = TwoWayVoicePhase.HEARING
                            if (sessionGen.get() == myGen) callbacks.onBargeIn()
                        }
                    }
                    continue
                }

                if (pipoThinking) {
                    if (_phase.value != TwoWayVoicePhase.THINKING) {
                        vad.reset()
                        vad.clear()
                        bargeInDetector.reset()
                        _phase.value = TwoWayVoicePhase.THINKING
                    }
                    continue
                }

                if (wasSpeaking) {
                    wasSpeaking = false
                    bargeInDetector.reset()
                    vad.reset()
                    vad.clear()
                    // Ignore brief speaker reverb right after playback finishes.
                    acousticTailUntilMs = nowMs + ACOUSTIC_TAIL_MS
                    silenceTracker.onListeningStarted(acousticTailUntilMs)
                    _phase.value = TwoWayVoicePhase.LISTENING
                    continue
                }

                if (nowMs < acousticTailUntilMs) {
                    _phase.value = TwoWayVoicePhase.LISTENING
                    continue
                }

                vad.acceptWaveform(chunk)
                val speechNow = vad.isSpeechDetected()
                if (speechNow) {
                    silenceTracker.onSpeechActivity(nowMs)
                    if (_phase.value != TwoWayVoicePhase.HEARING) {
                        _phase.value = TwoWayVoicePhase.HEARING
                    }
                } else if (_phase.value != TwoWayVoicePhase.TRANSCRIBING) {
                    _phase.value = TwoWayVoicePhase.LISTENING
                }

                while (!vad.empty() && running.get() && sessionGen.get() == myGen) {
                    val segment = vad.front()
                    vad.pop()
                    val samples = segment.samples
                    if (samples.size < MIN_SEGMENT_SAMPLES) continue
                    _phase.value = TwoWayVoicePhase.TRANSCRIBING
                    val text = SherpaOfflineSttEngine.transcribe(app, samples, SAMPLE_RATE)
                        .getOrElse { err ->
                            Log.w(TAG, "Two-way transcription error: ${err.message}")
                            ""
                        }
                    if (!running.get() || sessionGen.get() != myGen) return
                    if (text.isNotBlank()) {
                        val spokeAt = SystemClock.elapsedRealtime()
                        silenceTracker.onUserSpoke(spokeAt)
                        synchronized(syncGuard) { syncGuard.onTranscript(spokeAt) }
                        pipoThinking = true
                        _phase.value = TwoWayVoicePhase.THINKING
                        callbacks.onTranscript(text)
                        break
                    } else {
                        _phase.value = TwoWayVoicePhase.LISTENING
                    }
                }

                if (!speechNow && !pipoThinking && !pipoSpeaking && sessionGen.get() == myGen) {
                    when (silenceTracker.poll(nowMs, kidFriendly = settings.kidFriendlyVoice)) {
                        SilenceNudgeTracker.SilenceAction.GENTLE_NUDGE -> {
                            synchronized(syncGuard) { syncGuard.onGentleNudge(nowMs) }
                            pipoSpeaking = true
                            _phase.value = TwoWayVoicePhase.SPEAKING
                            if (sessionGen.get() == myGen) callbacks.onGentleNudge()
                        }
                        SilenceNudgeTracker.SilenceAction.IDLE_GOODBYE -> {
                            if (sessionGen.get() != myGen) return
                            running.set(false)
                            _usingOfflineStt.value = false
                            _micLevel.value = 0f
                            _phase.value = TwoWayVoicePhase.IDLE
                            callbacks.onIdleGoodbye()
                            return
                        }
                        SilenceNudgeTracker.SilenceAction.NONE -> Unit
                    }
                }
            }
        } catch (t: Throwable) {
            if (running.get() && sessionGen.get() == myGen) {
                Log.w(TAG, "Two-way capture loop crashed: ${t.javaClass.simpleName}: ${t.message}")
                failAndStop(myGen, callbacks, "Lỗi micro offline: ${t.message ?: t.javaClass.simpleName}")
            }
        } finally {
            if (activeRecord === record) activeRecord = null
            runCatching { ns?.release() }
            runCatching { aec?.release() }
            runCatching {
                record?.stop()
                record?.release()
            }
            runCatching { vad?.release() }
            if (lastStoppedThread === Thread.currentThread()) lastStoppedThread = null
            if (sessionGen.get() == myGen && !running.get()) {
                _usingOfflineStt.value = false
                _micLevel.value = 0f
                _phase.value = TwoWayVoicePhase.IDLE
            }
        }
    }

    private fun failAndStop(myGen: Long, callbacks: TwoWayVoiceCallbacks, message: String) {
        if (sessionGen.get() != myGen) return
        endedByError = true
        running.set(false)
        _usingOfflineStt.value = false
        _micLevel.value = 0f
        _phase.value = TwoWayVoicePhase.IDLE
        callbacks.onError(message)
    }
}
