package com.pipo.offlineai

import java.util.Locale
import kotlin.math.abs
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
    "cảm ơn các bạn đã xem video",
    "cảm ơn các bạn đã lắng nghe",
    "hãy subscribe cho kênh",
    "hãy đăng ký kênh",
    "đăng ký kênh để không bỏ lỡ",
)

private val viLocale = Locale.forLanguageTag("vi-VN")

/**
 * Lowers shouting ALL-CAPS transcripts (e.g. from Zipformer) to sentence case while preserving
 * short acronyms like "OK" or "AI".
 */
internal fun normalizeAllCapsTranscript(text: String): String {
    var letterCount = 0
    var hasLower = false
    var hasNonAscii = false
    for (ch in text) {
        if (ch.isLetter()) {
            letterCount++
            if (ch.isLowerCase()) {
                hasLower = true
                break
            }
            if (ch.code > 127) hasNonAscii = true
        }
    }
    if (hasLower || letterCount == 0) return text
    if (letterCount < 4 && !hasNonAscii) return text
    val lower = text.lowercase(viLocale)
    val firstLetterIdx = lower.indexOfFirst { it.isLetter() }
    if (firstLetterIdx < 0) return lower
    return buildString(lower.length) {
        append(lower, 0, firstLetterIdx)
        append(lower[firstLetterIdx].titlecase(viLocale))
        if (firstLetterIdx + 1 < lower.length) {
            append(lower, firstLetterIdx + 1, lower.length)
        }
    }
}

/** Strips Whisper non-speech tags and exact silence hallucinations while keeping short kid answers intact. */
internal fun cleanAsrTranscript(raw: String): String {
    val stripped = raw
        .replace(bracketTagRegex, " ")
        .replace(parenTagRegex, " ")
        .replace("♪", " ")
        .replace(multiSpaceRegex, " ")
        .trim()
    if (stripped.isEmpty() || !hasWordCharRegex.containsMatchIn(stripped)) return ""
    val lower = stripped.lowercase(viLocale).trimEnd('.', '!', '?', ',')
    if (stripped.lowercase(viLocale) in whisperHallucinations || lower in whisperHallucinations) return ""
    if (lower.startsWith("subtitles by ")) return ""
    return normalizeAllCapsTranscript(stripped)
}

/**
 * Gently boosts quiet speech and pads leading/trailing silence so ASR models do not clip the
 * first or last Vietnamese syllables.
 */
internal fun prepareSamplesForAsr(samples: FloatArray, sampleRate: Int = 16_000): FloatArray {
    if (samples.isEmpty()) return samples
    var peak = 0f
    for (s in samples) {
        val a = abs(s)
        if (a > peak) peak = a
    }
    // Avoid amplifying room noise (< 0.015) or distorting speech that is already loud (>= 0.35).
    val gain = if (peak in 0.015f..0.35f) (0.70f / peak).coerceAtMost(4.0f) else 1.0f
    val leadPad = sampleRate * 200 / 1000
    val tailPad = sampleRate * 250 / 1000
    val out = FloatArray(leadPad + samples.size + tailPad)
    for (i in samples.indices) {
        out[leadPad + i] = (samples[i] * gain).coerceIn(-1f, 1f)
    }
    return out
}

internal fun computeRms(samples: FloatArray): Float {
    if (samples.isEmpty()) return 0f
    var sum = 0.0
    for (s in samples) {
        sum += (s * s).toDouble()
    }
    return sqrt(sum / samples.size).toFloat().coerceIn(0f, 1f)
}

/**
 * Prevents the 60 Hz UI sync loop from clobbering async state transitions triggered on the
 * audio capture thread (barge-in, transcript handoff, or gentle nudge) before Main processes them.
 */
class TwoWaySyncGuard(private val holdMs: Long = 800L) {
    private var bargeInHoldUntilMs = 0L
    private var turnHoldUntilMs = 0L
    private var holdThinking = false
    private var holdSpeaking = false

    var speaking = false
        private set
    var thinking = false
        private set

    fun onBargeIn(nowMs: Long) {
        speaking = false
        thinking = false
        bargeInHoldUntilMs = nowMs + holdMs
        holdThinking = false
        holdSpeaking = false
        turnHoldUntilMs = 0L
    }

    fun onTranscript(nowMs: Long) {
        thinking = true
        holdThinking = true
        holdSpeaking = false
        turnHoldUntilMs = nowMs + holdMs
        bargeInHoldUntilMs = 0L
    }

    fun onGentleNudge(nowMs: Long) {
        speaking = true
        holdSpeaking = true
        holdThinking = false
        turnHoldUntilMs = nowMs + holdMs
        bargeInHoldUntilMs = 0L
    }

    fun reconcile(nowMs: Long, incomingSpeaking: Boolean, incomingThinking: Boolean): Pair<Boolean, Boolean> {
        if (bargeInHoldUntilMs > 0L) {
            if (!incomingSpeaking || nowMs >= bargeInHoldUntilMs) {
                bargeInHoldUntilMs = 0L
            } else {
                speaking = false
                thinking = false
                return speaking to thinking
            }
        }
        if (holdThinking) {
            if (incomingThinking || incomingSpeaking || nowMs >= turnHoldUntilMs) {
                holdThinking = false
                turnHoldUntilMs = 0L
            } else {
                thinking = true
                speaking = false
                return speaking to thinking
            }
        }
        if (holdSpeaking) {
            if (incomingSpeaking || nowMs >= turnHoldUntilMs) {
                holdSpeaking = false
                turnHoldUntilMs = 0L
            } else {
                speaking = true
                thinking = false
                return speaking to thinking
            }
        }
        speaking = incomingSpeaking
        thinking = incomingThinking
        return speaking to thinking
    }

    fun reset() {
        bargeInHoldUntilMs = 0L
        turnHoldUntilMs = 0L
        holdThinking = false
        holdSpeaking = false
        speaking = false
        thinking = false
    }
}
