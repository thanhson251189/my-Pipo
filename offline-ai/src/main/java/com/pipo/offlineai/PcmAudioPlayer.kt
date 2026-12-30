package com.pipo.offlineai

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Streams mono 16-bit PCM to AudioTrack and waits for hardware playback to drain so long
 * utterances never overflow static buffers or lose their trailing syllables.
 */
object PcmAudioPlayer {
    private const val CHUNK_SAMPLES = 4096
    private const val MIN_BUFFER_BYTES = 16_384
    private const val SILENCE_FLUSH_MS = 240
    private const val STREAM_TAIL_SILENCE_MS = 180
    private const val TAIL_SLEEP_MS = 60L
    private const val DRAIN_SLACK_MS = 2_500L
    private val END_SENTINEL = ShortArray(0)

    /**
     * Producer/consumer streaming session: plays sentence chunks immediately on a dedicated
     * thread while sherpa-onnx keeps synthesizing the next sentence in parallel.
     */
    class StreamingPcmSession(
        sampleRate: Int,
        volume: Float,
        private val onTrackReady: (AudioTrack?) -> Unit,
        private val shouldStop: () -> Boolean,
        private val tailSilenceMs: Int = STREAM_TAIL_SILENCE_MS,
        private val tailSleepMs: Long = TAIL_SLEEP_MS,
        private val onPlaybackStart: () -> Unit = {},
    ) {
        private val sr = sampleRate.coerceAtLeast(8_000)
        private val safeVolume = volume.coerceIn(0f, 1f)
        private val queue = LinkedBlockingQueue<ShortArray>()
        private val cancelled = AtomicBoolean(false)
        private val startFired = AtomicBoolean(false)
        @Volatile
        private var activeTrack: AudioTrack? = null

        private val worker = Thread({ runConsumer() }, "pipo-tts-play").apply {
            isDaemon = true
            start()
        }

        fun enqueue(chunk: ShortArray) {
            if (chunk.isEmpty() || cancelled.get() || shouldStop()) return
            queue.offer(chunk)
        }

        fun finishAndAwait() {
            queue.offer(END_SENTINEL)
            runCatching { worker.join() }
        }

        fun cancel() {
            if (cancelled.compareAndSet(false, true)) {
                queue.clear()
                queue.offer(END_SENTINEL)
                runCatching {
                    activeTrack?.pause()
                    activeTrack?.flush()
                    activeTrack?.stop()
                }
            }
        }

        private fun isStopped(): Boolean = cancelled.get() || shouldStop()

        private fun runConsumer() {
            val minBuf = AudioTrack.getMinBufferSize(
                sr,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            val bufBytes = maxOf(if (minBuf > 0) minBuf * 2 else sr / 5 * 2, MIN_BUFFER_BYTES)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(bufBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            activeTrack = track
            onTrackReady(track)
            var totalAudioFrames = 0L
            try {
                track.setVolume(safeVolume)
                track.play()
                while (!isStopped()) {
                    val next = queue.take()
                    if (next === END_SENTINEL) break
                    if (next.isEmpty()) continue
                    if (startFired.compareAndSet(false, true)) {
                        runCatching { onPlaybackStart() }
                    }
                    if (!writeAll(track, next, ::isStopped)) return
                    totalAudioFrames += next.size
                }
                if (totalAudioFrames > 0L && !isStopped()) {
                    val silenceSamples = (sr * tailSilenceMs.coerceAtLeast(0)) / 1000
                    if (silenceSamples > 0) {
                        writeAll(track, ShortArray(silenceSamples), ::isStopped)
                    }
                    waitForDrain(track, targetFrames = totalAudioFrames, sampleRate = sr, shouldStop = ::isStopped)
                    if (!isStopped() && tailSleepMs > 0L) {
                        Thread.sleep(tailSleepMs)
                    }
                }
            } finally {
                runCatching {
                    if (isStopped()) {
                        track.pause()
                        track.flush()
                    }
                    track.stop()
                }
                activeTrack = null
                onTrackReady(null)
                track.release()
            }
        }
    }

    fun playMonoPcm16(
        pcm: ShortArray,
        sampleRate: Int,
        volume: Float,
        onTrackReady: (AudioTrack?) -> Unit,
        shouldStop: () -> Boolean,
        onPlaybackStart: () -> Unit = {},
    ) {
        if (pcm.isEmpty() || sampleRate <= 0 || shouldStop()) return
        val sr = sampleRate.coerceAtLeast(8_000)
        val minBuf = AudioTrack.getMinBufferSize(
            sr,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufBytes = maxOf(if (minBuf > 0) minBuf * 2 else sr / 5 * 2, MIN_BUFFER_BYTES)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(bufBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        onTrackReady(track)
        try {
            track.setVolume(volume.coerceIn(0f, 1f))
            track.play()
            if (!shouldStop()) runCatching { onPlaybackStart() }
            if (!writeAll(track, pcm, shouldStop)) return

            val silenceSamples = (sr * SILENCE_FLUSH_MS) / 1000
            if (silenceSamples > 0 && !shouldStop()) {
                writeAll(track, ShortArray(silenceSamples), shouldStop)
            }

            waitForDrain(track, targetFrames = pcm.size.toLong(), sampleRate = sr, shouldStop = shouldStop)
            if (!shouldStop()) {
                Thread.sleep(TAIL_SLEEP_MS)
            }
        } finally {
            runCatching {
                if (shouldStop()) {
                    track.pause()
                    track.flush()
                }
                track.stop()
            }
            onTrackReady(null)
            track.release()
        }
    }

    private fun writeAll(track: AudioTrack, data: ShortArray, shouldStop: () -> Boolean): Boolean {
        var offset = 0
        while (offset < data.size && !shouldStop()) {
            val count = minOf(CHUNK_SAMPLES, data.size - offset)
            val written = track.write(data, offset, count, AudioTrack.WRITE_BLOCKING)
            if (written < 0) return false
            if (written == 0) {
                Thread.sleep(10L)
            } else {
                offset += written
            }
        }
        return !shouldStop()
    }

    private fun waitForDrain(
        track: AudioTrack,
        targetFrames: Long,
        sampleRate: Int,
        shouldStop: () -> Boolean,
    ) {
        val startMs = SystemClock.elapsedRealtime()
        val headStart = track.playbackHeadPosition.toLong() and 0xFFFF_FFFFL
        val remainingFrames = (targetFrames - headStart).coerceAtLeast(0L)
        val maxWaitMs = (remainingFrames * 1000.0 / sampleRate).roundToInt().toLong() + DRAIN_SLACK_MS
        while (!shouldStop()) {
            val head = track.playbackHeadPosition.toLong() and 0xFFFF_FFFFL
            if (head >= targetFrames) break
            if (SystemClock.elapsedRealtime() - startMs >= maxWaitMs) break
            Thread.sleep(20L)
        }
    }
}
