package com.pipo.offlineai

import kotlin.math.sqrt

enum class TwoWayVoicePhase {
    IDLE,
    LISTENING,
    HEARING,
    TRANSCRIBING,
    THINKING,
    SPEAKING,
}

/**
 * Requires sustained speech energy after a short grace window before triggering barge-in,
 * preventing Pipo's own speaker output or brief clicks from cutting off a reply.
 */
class BargeInDetector(
    private val graceMs: Long = 450L,
    private val requiredSpeechFrames: Int = 10,
    private val rmsThresholdWithAec: Float = 0.08f,
    private val rmsThresholdNoAec: Float = 0.16f,
) {
    private var speechStartedAtMs = 0L
    private var consecutiveSpeechFrames = 0
    private var triggered = false

    fun onSpeechStarted(nowMs: Long) {
        speechStartedAtMs = nowMs
        consecutiveSpeechFrames = 0
        triggered = false
    }

    fun onFrame(nowMs: Long, vadSpeech: Boolean, rms: Float, hasAec: Boolean): Boolean {
        if (triggered) return false
        if (nowMs - speechStartedAtMs < graceMs) {
            consecutiveSpeechFrames = 0
            return false
        }
        val threshold = if (hasAec) rmsThresholdWithAec else rmsThresholdNoAec
        if (vadSpeech && rms >= threshold) {
            consecutiveSpeechFrames++
            if (consecutiveSpeechFrames >= requiredSpeechFrames) {
                triggered = true
                return true
            }
        } else {
            consecutiveSpeechFrames = 0
        }
        return false
    }

    fun reset() {
        speechStartedAtMs = 0L
        consecutiveSpeechFrames = 0
        triggered = false
    }
}

/**
 * Decides when to gently prompt a child who paused versus ending an idle voice session.
 */
class SilenceNudgeTracker(
    private val nudgeAfterMs: Long = 14_000L,
    private val maxNudges: Int = 1,
) {
    enum class SilenceAction {
        NONE,
        GENTLE_NUDGE,
        IDLE_GOODBYE,
    }

    private var lastActivityMs = 0L
    private var started = false
    private var nudgeCount = 0

    fun onListeningStarted(nowMs: Long) {
        lastActivityMs = nowMs
        started = true
    }

    fun onUserSpoke(nowMs: Long) {
        lastActivityMs = nowMs
        started = true
        nudgeCount = 0
    }

    fun onSpeechActivity(nowMs: Long) {
        lastActivityMs = nowMs
        started = true
    }

    fun poll(nowMs: Long, kidFriendly: Boolean): SilenceAction {
        if (!started) {
            lastActivityMs = nowMs
            started = true
            return SilenceAction.NONE
        }
        if (nowMs - lastActivityMs < nudgeAfterMs) return SilenceAction.NONE
        return if (kidFriendly && nudgeCount < maxNudges) {
            nudgeCount++
            lastActivityMs = nowMs
            SilenceAction.GENTLE_NUDGE
        } else {
            lastActivityMs = nowMs
            SilenceAction.IDLE_GOODBYE
        }
    }
}

private val bracketTagRegex = Regex("\\[[^\\]]*\\]")
private val parenTagRegex = Regex("\\([^)]*\\)")
private val multiSpaceRegex = Regex("\\s+")
private val hasWordCharRegex = Regex("[\\p{L}\\p{N}]")

private val whisperHallucinations = setOf(
    "thank you",
    "thank you.",
    "thank you for watching",
    "thank you for watching.",
    "thanks for watching",
    "thanks for watching.",
    "you",
    "you.",
    "subtitles by",
    "...",
    "♪",
    "cảm ơn các bạn đã theo dõi",
    "cảm ơn bạn đã xem",
    "hãy subscribe cho kênh",
)

/** Strips Whisper non-speech tags and exact silence hallucinations while keeping short kid answers intact. */
internal fun cleanAsrTranscript(raw: String): String {
    val stripped = raw
        .replace(bracketTagRegex, " ")
        .replace(parenTagRegex, " ")
        .replace("♪", " ")
        .replace(multiSpaceRegex, " ")
        .trim()
    if (stripped.isEmpty() || !hasWordCharRegex.containsMatchIn(stripped)) return ""
    val lower = stripped.lowercase().trimEnd('.', '!', '?', ',')
    if (stripped.lowercase() in whisperHallucinations || lower in whisperHallucinations) return ""
    if (lower.startsWith("subtitles by ")) return ""
    return stripped
}

internal fun computeRms(samples: FloatArray): Float {
    if (samples.isEmpty()) return 0f
    var sum = 0.0
    for (s in samples) {
        sum += (s * s).toDouble()
    }
    return sqrt(sum / samples.size).toFloat().coerceIn(0f, 1f)
}
