package com.pipo.offlineai

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import kotlin.math.roundToInt

/**
 * Streams mono 16-bit PCM to AudioTrack and waits for hardware playback to drain so long
 * utterances never overflow static buffers or lose their trailing syllables.
 */
object PcmAudioPlayer {
    private const val CHUNK_SAMPLES = 4096
    private const val MIN_BUFFER_BYTES = 16_384
    private const val SILENCE_FLUSH_MS = 240
    private const val TAIL_SLEEP_MS = 160L
    private const val DRAIN_SLACK_MS = 2_500L

    fun playMonoPcm16(
        pcm: ShortArray,
        sampleRate: Int,
        volume: Float,
        onTrackReady: (AudioTrack?) -> Unit,
        shouldStop: () -> Boolean,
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
