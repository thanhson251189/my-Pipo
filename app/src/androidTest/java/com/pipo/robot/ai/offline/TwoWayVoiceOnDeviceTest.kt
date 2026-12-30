package com.pipo.robot.ai.offline

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pipo.offlineai.ChatMode
import com.pipo.offlineai.OfflineAiPrefs
import com.pipo.offlineai.OfflineSttCatalog
import com.pipo.offlineai.OfflineSttStorage
import com.pipo.offlineai.ResponseLanguage
import com.pipo.offlineai.SherpaOfflineSttEngine
import com.pipo.offlineai.SherpaVietnameseTtsEngine
import com.pipo.offlineai.TransferState
import com.pipo.offlineai.TwoWayVoiceCallbacks
import com.pipo.offlineai.TwoWayVoiceController
import com.pipo.offlineai.TwoWayVoicePhase
import com.pipo.offlineai.VietnameseSpeechPace
import com.pipo.offlineai.VietnameseTtsEngine
import com.pipo.offlineai.VietnameseVoiceCatalog
import com.pipo.offlineai.VietnameseVoiceStorage
import com.pipo.offlineai.VietnameseVoiceStyle
import com.pipo.offlineai.VietnameseVoiceTuning
import com.pipo.offlineai.VoiceConversationSettingsSection
import com.pipo.offlineai.VoiceInputLanguage
import com.pipo.robot.MainActivity
import com.pipo.robot.ai.BrainContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class TwoWayVoiceOnDeviceTest {
    private val tag = "PipoTwoWayTest"

    @Test
    fun downloadPruneAndVerifyWhisperTinyAndSileroVadOnDevice() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val preset = OfflineSttCatalog.presets.first { it.id == "whisper-tiny-multilingual" }

        ensureSttPresetInstalled(ctx, preset.id)

        val vadPath = OfflineSttStorage.resolveVadPath(ctx)
        assertNotNull("Expected Silero VAD file", vadPath)
        val vadFile = File(vadPath!!)
        assertTrue("Expected VAD file >= 100 KB, got ${vadFile.length()}", vadFile.length() >= 100L * 1024L)

        val resolved = OfflineSttStorage.resolveInstalled(ctx, preset.id)
        assertNotNull("Expected resolved Whisper Tiny files", resolved)
        resolved!!
        val enc = File(resolved.encoderPath)
        val dec = File(resolved.decoderPath)
        assertTrue("Expected int8 encoder, got ${enc.name}", enc.name.endsWith(".int8.onnx"))
        assertTrue("Expected int8 decoder, got ${dec.name}", dec.name.endsWith(".int8.onnx"))

        val installed = OfflineSttStorage.listInstalled(ctx).first { it.id == preset.id }
        val diskMb = installed.sizeBytes / (1024.0 * 1024.0)
        Log.i(
            tag,
            "Whisper Tiny installed: disk=${"%.1f".format(diskMb)} MB | enc=${enc.name} (${enc.length() / 1024} KB) | " +
                "dec=${dec.name} (${dec.length() / 1024} KB) | vad=${vadFile.length() / 1024} KB",
        )
        assertTrue("Expected pruned int8 Whisper Tiny < 115 MB, got ${"%.1f".format(diskMb)} MB", diskMb < 115.0)

        val vadCheck = SherpaOfflineSttEngine.extractSpeechSegments(ctx, FloatArray(16_000), kidFriendly = true)
        assertTrue("extractSpeechSegments failed: ${vadCheck.exceptionOrNull()}", vadCheck.isSuccess)
        Log.i(tag, "Silero VAD init & release OK")
    }

    @Test
    fun bilingualVietnameseAndEnglishVadWhisperRoundTripOnDevice() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ensureSttPresetInstalled(ctx, "whisper-tiny-multilingual")
        ensureVietnameseTtsInstalled(ctx, "cake5-v4-int8")

        OfflineAiPrefs.update(ctx) {
            it.copy(
                offlineSttEnabled = true,
                activeSttModelId = "whisper-tiny-multilingual",
                activeSttModelName = "Whisper Tiny (Anh + Việt · Khuyên dùng)",
                viTtsEngine = VietnameseTtsEngine.NEURAL_OFFLINE,
                viVoiceStyle = VietnameseVoiceStyle.CUTE_ROBOT,
                viSpeechPace = VietnameseSpeechPace.NORMAL,
                activeViVoiceId = "cake5-v4-int8",
                activeViVoiceName = "Cake 5 giọng Việt (Khuyên dùng)",
                activeViSpeakerId = 1,
                chatMode = ChatMode.NORMAL,
                language = ResponseLanguage.VIETNAMESE,
                voiceInputLanguage = VoiceInputLanguage.AUTO,
            )
        }

        // 1. Vietnamese round-trip: Neural TTS -> resample 16kHz -> Silero VAD -> Whisper Tiny (vi)
        val tuned = VietnameseVoiceTuning.tuneNeuralVietnamese(
            style = VietnameseVoiceStyle.CUTE_ROBOT,
            moodPitch = 1.75f,
            moodRate = 1.05f,
            volume = 1f,
            isMaleVoice = false,
            paceMultiplier = VietnameseSpeechPace.NORMAL.multiplier,
        )
        val viPhrase = "Xin chào Pipo, hôm nay trời đẹp quá!"
        val viSynth = SherpaVietnameseTtsEngine.synthesize(ctx, viPhrase, tuned.synthesisSpeed, speakerId = 1)
        assertTrue("VI TTS synth failed: ${viSynth.exceptionOrNull()}", viSynth.isSuccess)
        val viAudio = viSynth.getOrThrow()
        val vi16k = resamplePcm16ToFloat16k(viAudio.pcm16, viAudio.sampleRate)
        val viSegment = extractSpeechViaVad(ctx, vi16k)
        assertNotNull("Silero VAD did not detect Vietnamese speech", viSegment)

        val viStart = SystemClock.elapsedRealtime()
        val viResult = SherpaOfflineSttEngine.transcribe(ctx, viSegment!!, 16_000)
        val viMs = SystemClock.elapsedRealtime() - viStart
        assertTrue("Whisper VI transcribe failed: ${viResult.exceptionOrNull()}", viResult.isSuccess)
        val viText = viResult.getOrThrow()
        Log.i(tag, "Whisper VI (lang=vi) in ${viMs} ms | samples=${viSegment.size} | text=\"$viText\"")
        assertTrue("Expected non-blank VI transcript, got \"$viText\"", viText.isNotBlank())

        // 2. AUTO language round-trip on the same Vietnamese segment
        OfflineAiPrefs.update(ctx) {
            it.copy(chatMode = ChatMode.NORMAL, language = ResponseLanguage.AUTO)
        }
        val autoStart = SystemClock.elapsedRealtime()
        val autoResult = SherpaOfflineSttEngine.transcribe(ctx, viSegment, 16_000)
        val autoMs = SystemClock.elapsedRealtime() - autoStart
        assertTrue("Whisper AUTO transcribe failed: ${autoResult.exceptionOrNull()}", autoResult.isSuccess)
        val autoText = autoResult.getOrThrow()
        Log.i(tag, "Whisper AUTO on VI in ${autoMs} ms | text=\"$autoText\"")
        assertTrue("Expected non-blank AUTO transcript, got \"$autoText\"", autoText.isNotBlank())

        // 3. English round-trip: Android TTS (en-US) -> resample 16kHz -> Silero VAD -> Whisper Tiny (en)
        val enWav = synthesizeEnglishWav(ctx, "Hello Pipo, I like red apples.")
        val en16k = enWav.let { (pcm, sr) -> resamplePcm16ToFloat16k(pcm, sr) }
        val enSegment = extractSpeechViaVad(ctx, en16k)
        assertNotNull("Silero VAD did not detect English speech", enSegment)

        OfflineAiPrefs.update(ctx) {
            it.copy(chatMode = ChatMode.ENGLISH_TUTOR, language = ResponseLanguage.ENGLISH)
        }
        val enStart = SystemClock.elapsedRealtime()
        val enResult = SherpaOfflineSttEngine.transcribe(ctx, enSegment!!, 16_000)
        val enMs = SystemClock.elapsedRealtime() - enStart
        assertTrue("Whisper EN transcribe failed: ${enResult.exceptionOrNull()}", enResult.isSuccess)
        val enText = enResult.getOrThrow()
        Log.i(tag, "Whisper EN (ENGLISH_TUTOR) in ${enMs} ms | samples=${enSegment.size} | text=\"$enText\"")
        assertTrue("Expected non-blank EN transcript, got \"$enText\"", enText.isNotBlank())
        val enLower = enText.lowercase(Locale.ROOT)
        assertTrue(
            "Expected EN transcript to recognize hello or apple, got \"$enText\"",
            enLower.contains("hello") || enLower.contains("apple"),
        )

        SherpaVietnameseTtsEngine.unload()
        SherpaOfflineSttEngine.unload()
    }

    @Test
    fun zipformerVietnameseDownloadTranscribeAndEnglishFallbackOnDevice() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val zipId = "zipformer-vi-30m-int8"
        ensureSttPresetInstalled(ctx, zipId)
        ensureVietnameseTtsInstalled(ctx, "cake5-v4-int8")

        val resolved = OfflineSttStorage.resolveInstalled(ctx, zipId)
        assertNotNull("Expected resolved Zipformer files", resolved)
        resolved!!
        assertNotNull("Expected Zipformer joinerPath", resolved.joinerPath)
        val installed = OfflineSttStorage.listInstalled(ctx).first { it.id == zipId }
        Log.i(tag, "Zipformer VI 30M installed: disk=${"%.1f".format(installed.sizeBytes / (1024.0 * 1024.0))} MB")

        OfflineAiPrefs.update(ctx) {
            it.copy(
                offlineSttEnabled = true,
                activeSttModelId = zipId,
                activeSttModelName = "Zipformer Tiếng Việt 30M (Siêu nhanh)",
                chatMode = ChatMode.NORMAL,
                language = ResponseLanguage.VIETNAMESE,
                voiceInputLanguage = VoiceInputLanguage.AUTO,
            )
        }
        assertTrue(SherpaOfflineSttEngine.isAvailableFor(ctx))

        val tuned = VietnameseVoiceTuning.tuneNeuralVietnamese(
            style = VietnameseVoiceStyle.CUTE_ROBOT,
            moodPitch = 1.75f,
            moodRate = 1.05f,
            volume = 1f,
            isMaleVoice = false,
            paceMultiplier = VietnameseSpeechPace.NORMAL.multiplier,
        )
        val viAudio = SherpaVietnameseTtsEngine.synthesize(
            ctx,
            "Hôm nay bé muốn chơi cùng Pipo không?",
            tuned.synthesisSpeed,
            speakerId = 1,
        ).getOrThrow()
        val vi16k = resamplePcm16ToFloat16k(viAudio.pcm16, viAudio.sampleRate)
        val seg = extractSpeechViaVad(ctx, vi16k)
        assertNotNull("Silero VAD did not detect Zipformer test speech", seg)

        val start = SystemClock.elapsedRealtime()
        val res = SherpaOfflineSttEngine.transcribe(ctx, seg!!, 16_000)
        val ms = SystemClock.elapsedRealtime() - start
        assertTrue("Zipformer transcribe failed: ${res.exceptionOrNull()}", res.isSuccess)
        val text = res.getOrThrow()
        Log.i(tag, "Zipformer VI 30M in ${ms} ms | text=\"$text\"")
        assertTrue("Expected non-blank Zipformer transcript, got \"$text\"", text.isNotBlank())
        assertTrue(
            "Expected sentence-case Vietnamese transcript (not ALL-CAPS), got \"$text\"",
            text.any { it.isLowerCase() },
        )

        // Quiet speech (0.15x volume) should still be boosted and transcribed accurately.
        val quietSeg = FloatArray(seg.size) { seg[it] * 0.15f }
        val quietRes = SherpaOfflineSttEngine.transcribe(ctx, quietSeg, 16_000)
        assertTrue("Zipformer quiet transcribe failed: ${quietRes.exceptionOrNull()}", quietRes.isSuccess)
        val quietText = quietRes.getOrThrow()
        Log.i(tag, "Zipformer VI 30M (quiet 0.15x) | text=\"$quietText\"")
        assertTrue("Expected non-blank quiet transcript, got \"$quietText\"", quietText.isNotBlank())

        // Short Vietnamese phrase check ("Có ạ").
        val shortAudio = SherpaVietnameseTtsEngine.synthesize(ctx, "Có ạ", tuned.synthesisSpeed, speakerId = 1).getOrThrow()
        val short16k = resamplePcm16ToFloat16k(shortAudio.pcm16, shortAudio.sampleRate)
        val shortSeg = extractSpeechViaVad(ctx, short16k)
        assertNotNull("Silero VAD did not detect short Vietnamese phrase", shortSeg)
        val shortText = SherpaOfflineSttEngine.transcribe(ctx, shortSeg!!, 16_000).getOrThrow()
        Log.i(tag, "Zipformer VI 30M (short) | samples=${shortSeg.size} | text=\"$shortText\"")
        assertTrue("Expected non-blank short transcript, got \"$shortText\"", shortText.isNotBlank())

        // Verify VI-only model stays usable in ENGLISH_TUTOR + AUTO (so kids can ask in VI).
        OfflineAiPrefs.update(ctx) {
            it.copy(
                chatMode = ChatMode.ENGLISH_TUTOR,
                language = ResponseLanguage.AUTO,
                voiceInputLanguage = VoiceInputLanguage.AUTO,
            )
        }
        assertTrue(
            "VI-only Zipformer must stay usable in ENGLISH_TUTOR + AUTO for Vietnamese questions",
            SherpaOfflineSttEngine.isAvailableFor(ctx),
        )

        // Verify automatic language routing when both Whisper and Zipformer are installed.
        val hasWhisper = OfflineSttStorage.resolveInstalled(ctx, "whisper-tiny-multilingual") != null ||
            OfflineSttStorage.resolveInstalled(ctx, "whisper-base-multilingual") != null
        OfflineAiPrefs.update(ctx) {
            it.copy(voiceInputLanguage = VoiceInputLanguage.ENGLISH)
        }
        if (hasWhisper) {
            assertTrue(
                "Zipformer + ENGLISH with Whisper installed should route to Whisper",
                SherpaOfflineSttEngine.isAvailableFor(ctx),
            )
            val routedEn = SherpaOfflineSttEngine.resolveEffectiveModel(ctx, OfflineAiPrefs.read(ctx))
            assertNotNull(routedEn)
            assertTrue("Expected English routing to pick Whisper, got ${routedEn!!.id}", routedEn.supportsEnglish)

            OfflineAiPrefs.update(ctx) {
                it.copy(
                    activeSttModelId = "whisper-tiny-multilingual",
                    activeSttModelName = "Whisper Tiny (Tiếng Anh nhẹ · Song ngữ)",
                    voiceInputLanguage = VoiceInputLanguage.VIETNAMESE,
                )
            }
            val routedVi = SherpaOfflineSttEngine.resolveEffectiveModel(ctx, OfflineAiPrefs.read(ctx))
            assertNotNull(routedVi)
            assertEquals("Expected Whisper + VN to route to Zipformer", zipId, routedVi!!.id)
            val routedViText = SherpaOfflineSttEngine.transcribe(ctx, seg, 16_000).getOrThrow()
            Log.i(tag, "Auto-routed Whisper+VN -> ${routedVi.id} | text=\"$routedViText\"")
            assertTrue("Expected non-blank routed VI transcript, got \"$routedViText\"", routedViText.isNotBlank())
            assertTrue("Expected sentence-case routed VI transcript, got \"$routedViText\"", routedViText.any { it.isLowerCase() })
        } else {
            assertFalse(
                "VI-only Zipformer without Whisper must report unavailable for explicit English",
                SherpaOfflineSttEngine.isAvailableFor(ctx),
            )
        }
        Log.i(tag, "Zipformer routing & ENGLISH_TUTOR guard OK (hasWhisper=$hasWhisper)")

        SherpaVietnameseTtsEngine.unload()
        SherpaOfflineSttEngine.unload()
    }

    @Test
    fun bilingualMixedVietnameseEnglishPronouncesOrangeOnDevice() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ensureVietnameseTtsInstalled(ctx, "cake5-v4-int8")

        val testCtx = BrainContext(
            mood = "curious",
            personality = "curious",
            userName = "Bé",
            activity = "idle",
            memories = emptyList(),
            localReply = "",
            history = emptyList(),
        )
        val raw = "Quả cam trong tiếng Anh là **orange**."
        val sanitized = sanitizeOfflineReply(raw, testCtx, unwrapSingleAsterisks = true)
        assertNotNull(sanitized)
        assertTrue("Expected sanitized reply to preserve 'orange', got: $sanitized", sanitized!!.contains("orange", ignoreCase = true))

        val lexicon = VietnameseVoiceStorage.loadVietnameseLexiconWords(ctx)
        Log.i(tag, "Loaded Vietnamese lexicon: ${lexicon.size} words (contains 'orange'=${"orange" in lexicon})")
        val segments = OfflineVoiceHook.splitBilingualSpeech(ctx, sanitized)
        Log.i(tag, "Mixed segments: $segments")
        assertTrue("Expected at least 2 segments (VI + EN), got: $segments", segments.size >= 2)
        val enSeg = segments.firstOrNull { it.isEnglish && it.text.contains("orange", ignoreCase = true) }
        val viSeg = segments.firstOrNull { !it.isEnglish }
        assertNotNull("Expected English segment containing 'orange', got: $segments", enSeg)
        assertNotNull("Expected Vietnamese segment, got: $segments", viSeg)

        // Synthesize Vietnamese segment with Sherpa Piper VITS
        OfflineAiPrefs.update(ctx) {
            it.copy(
                viTtsEngine = VietnameseTtsEngine.NEURAL_OFFLINE,
                activeViVoiceId = "cake5-v4-int8",
                activeViVoiceName = "Cake 5 giọng Việt (Khuyên dùng)",
                activeViSpeakerId = 1,
            )
        }
        val viSynth = SherpaVietnameseTtsEngine.synthesize(ctx, viSeg!!.text, speed = 0.78f, speakerId = 1)
        assertTrue("VI segment synth failed: ${viSynth.exceptionOrNull()}", viSynth.isSuccess)
        val viPeak = viSynth.getOrThrow().pcm16.maxOfOrNull { kotlin.math.abs(it.toInt()) } ?: 0
        assertTrue("Expected audible VI segment (peak > 500), got $viPeak", viPeak > 500)

        // Synthesize English segment ("orange.") with Android US English TTS
        val (enPcm, enSr) = synthesizeEnglishWav(ctx, enSeg!!.text)
        val enPeak = enPcm.maxOfOrNull { kotlin.math.abs(it.toInt()) } ?: 0
        Log.i(tag, "Mixed pronunciation OK: VI peak=$viPeak | EN '${enSeg.text}' sr=$enSr len=${enPcm.size} peak=$enPeak")
        assertTrue("Expected audible EN segment (len > 4000), got ${enPcm.size}", enPcm.size > 4_000)
        assertTrue("Expected audible EN segment (peak > 500), got $enPeak", enPeak > 500)

        // Verify pure Vietnamese sentences containing "Pipo" stay a single Vietnamese chunk with real lexicon-vi.txt.
        val pureVi = "Xin chào! Mình là Pipo nè, hôm nay bé thấy thế nào?"
        val pureViSegs = OfflineVoiceHook.splitBilingualSpeech(ctx, pureVi)
        Log.i(tag, "Pure VI with Pipo segments: $pureViSegs")
        assertEquals("Expected single VI chunk for sentence containing Pipo, got $pureViSegs", 1, pureViSegs.size)
        assertFalse("Expected isEnglish=false for Vietnamese sentence containing Pipo", pureViSegs[0].isEnglish)

        // Verify seamless bilingual stitching: Piper VI (no forced period) + matched Android EN -> single 24 kHz stream.
        val viRawSeg = OfflineVoiceHook.synthesizeNeuralSegment(
            context = ctx,
            text = viSeg.text,
            moodPitch = 1.75f,
            moodRate = 1.05f,
            volume = 1f,
            intermediate = true,
        )
        assertNotNull("Expected raw Vietnamese segment for stitching", viRawSeg)
        val enTuned = VietnameseVoiceTuning.tuneBilingualEnglish(
            style = VietnameseVoiceStyle.CUTE_ROBOT,
            moodPitch = 1.75f,
            moodRate = 1.05f,
            volume = 1f,
            isMaleVoice = false,
        )
        val (enMatchedPcm, enMatchedSr) = synthesizeEnglishWav(ctx, enSeg.text, enTuned.pitch, enTuned.rate, preferMale = false)
        val enRawSeg = com.pipo.offlineai.RawSpeechSegment(
            pcm16 = enMatchedPcm,
            sampleRate = enMatchedSr,
            playbackShift = enTuned.playbackShift,
            isEnglish = true,
        )
        val stitched = com.pipo.offlineai.BilingualAudioStitcher.stitch(listOf(viRawSeg!!, enRawSeg))
        assertEquals(com.pipo.offlineai.BilingualAudioStitcher.OUTPUT_SAMPLE_RATE, stitched.sampleRate)
        val viTrimmedRms = com.pipo.offlineai.BilingualAudioStitcher.computePcmRms(
            com.pipo.offlineai.BilingualAudioStitcher.trimSilence(
                com.pipo.offlineai.BilingualAudioStitcher.resampleLinear(
                    viRawSeg.pcm16,
                    (viRawSeg.sampleRate * viRawSeg.playbackShift).toInt(),
                    24_000,
                ),
                24_000, 25, 20,
            ),
        )
        val enBeforeRms = com.pipo.offlineai.BilingualAudioStitcher.computePcmRms(
            com.pipo.offlineai.BilingualAudioStitcher.trimSilence(
                com.pipo.offlineai.BilingualAudioStitcher.resampleLinear(
                    enRawSeg.pcm16,
                    (enRawSeg.sampleRate * enRawSeg.playbackShift).toInt(),
                    24_000,
                ),
                24_000, 15, 55,
            ),
        )
        val enAfterRms = com.pipo.offlineai.BilingualAudioStitcher.computePcmRms(
            com.pipo.offlineai.BilingualAudioStitcher.scaleToTargetRms(
                com.pipo.offlineai.BilingualAudioStitcher.trimSilence(
                    com.pipo.offlineai.BilingualAudioStitcher.resampleLinear(
                        enRawSeg.pcm16,
                        (enRawSeg.sampleRate * enRawSeg.playbackShift).toInt(),
                        24_000,
                    ),
                    24_000, 15, 55,
                ),
                viTrimmedRms.coerceIn(0.06f, 0.24f),
            ),
        )
        val rmsDiffRatio = kotlin.math.abs(enAfterRms - viTrimmedRms) / viTrimmedRms.coerceAtLeast(0.01f)
        val stitchedDurationMs = stitched.pcm16.size * 1000L / stitched.sampleRate
        Log.i(
            tag,
            "Stitched VI+EN: sr=${stitched.sampleRate} dur=${stitchedDurationMs}ms | enPitch=${enTuned.pitch} enShift=${enTuned.playbackShift} | " +
                "viRms=${"%.3f".format(viTrimmedRms)} enRmsBefore=${"%.3f".format(enBeforeRms)} enRmsAfter=${"%.3f".format(enAfterRms)} diff=${"%.1f".format(rmsDiffRatio * 100)}%",
        )
        assertTrue("Expected balanced RMS diff < 25%, got ${"%.1f".format(rmsDiffRatio * 100)}%", rmsDiffRatio < 0.25f)
        assertTrue("Expected compact stitched duration < 4500ms, got ${stitchedDurationMs}ms", stitchedDurationMs < 4_500L)

        val stitchDone = CountDownLatch(1)
        val stitchStartRef = java.util.concurrent.atomic.AtomicLong(-1L)
        val stitchDoneRef = java.util.concurrent.atomic.AtomicLong(-1L)
        val sT0 = SystemClock.elapsedRealtime()
        OfflineVoiceHook.playStitchedPcm(
            speech = stitched,
            volume = 0.05f,
            isCancelled = { false },
            onStart = { stitchStartRef.compareAndSet(-1L, SystemClock.elapsedRealtime() - sT0) },
            onDone = {
                stitchDoneRef.set(SystemClock.elapsedRealtime() - sT0)
                stitchDone.countDown()
            },
        )
        assertTrue("Stitched playback timed out", stitchDone.await(10, TimeUnit.SECONDS))
        Log.i(tag, "Stitched playback sync: onStart=${stitchStartRef.get()} ms | onDone=${stitchDoneRef.get()} ms")
        assertTrue("Expected stitched onStart >= 0", stitchStartRef.get() >= 0L)
        assertTrue("Expected stitched onStart < onDone", stitchStartRef.get() < stitchDoneRef.get())

        // Verify Piper synthesis succeeds across full slider extremes (0.5x and 3.0x).
        val slowTuned = VietnameseVoiceTuning.tuneNeuralVietnamese(VietnameseVoiceStyle.CUTE_ROBOT, 1.75f, 1.05f, 1f, paceMultiplier = 0.5f)
        val fastTuned = VietnameseVoiceTuning.tuneNeuralVietnamese(VietnameseVoiceStyle.CUTE_ROBOT, 1.75f, 1.05f, 1f, paceMultiplier = 3.0f)
        val slowAudio = SherpaVietnameseTtsEngine.synthesize(ctx, "Xin chào Pipo!", slowTuned.synthesisSpeed, speakerId = 1, trailingSilence = false)
        val fastAudio = SherpaVietnameseTtsEngine.synthesize(ctx, "Xin chào Pipo!", fastTuned.synthesisSpeed, speakerId = 1, trailingSilence = false)
        assertTrue("Piper 0.5x synth failed: ${slowAudio.exceptionOrNull()}", slowAudio.isSuccess)
        assertTrue("Piper 3.0x synth failed: ${fastAudio.exceptionOrNull()}", fastAudio.isSuccess)
        val slowLen = slowAudio.getOrThrow().pcm16.size
        val fastLen = fastAudio.getOrThrow().pcm16.size
        Log.i(tag, "Piper speed range OK: 0.5x speed=${slowTuned.synthesisSpeed} len=$slowLen | 3.0x speed=${fastTuned.synthesisSpeed} len=$fastLen ratio=${"%.2f".format(slowLen.toFloat() / fastLen)}")
        assertTrue("Expected 0.5x audio ($slowLen) noticeably longer than 3.0x ($fastLen)", slowLen > fastLen * 2)

        // Verify intermediate neural playback fires onStart BEFORE onDone with low start latency.
        val doneLatch = CountDownLatch(1)
        val startMsRef = java.util.concurrent.atomic.AtomicLong(-1L)
        val doneMsRef = java.util.concurrent.atomic.AtomicLong(-1L)
        val t0 = SystemClock.elapsedRealtime()
        OfflineVoiceHook.synthesizeAndPlayNeural(
            context = ctx,
            text = viSeg.text,
            moodPitch = 1.75f,
            moodRate = 1.05f,
            volume = 0.05f,
            isCancelled = { false },
            onFallback = { doneLatch.countDown() },
            onDone = {
                doneMsRef.set(SystemClock.elapsedRealtime() - t0)
                doneLatch.countDown()
            },
            intermediate = true,
            onStart = { startMsRef.compareAndSet(-1L, SystemClock.elapsedRealtime() - t0) },
        )
        assertTrue("Intermediate neural playback timed out", doneLatch.await(8, TimeUnit.SECONDS))
        Log.i(tag, "Intermediate neural sync: onStart=${startMsRef.get()} ms | onDone=${doneMsRef.get()} ms")
        assertTrue("Expected onStart callback to fire", startMsRef.get() >= 0L)
        assertTrue("Expected onStart (${startMsRef.get()}) < onDone (${doneMsRef.get()})", startMsRef.get() < doneMsRef.get())
        SherpaVietnameseTtsEngine.unload()
    }

    @Test
    fun englishTutorAutoModeAllowsVietnameseInteractionOnDevice() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ensureSttPresetInstalled(ctx, "whisper-tiny-multilingual")
        OfflineAiPrefs.update(ctx) {
            it.copy(
                offlineSttEnabled = true,
                activeSttModelId = "whisper-tiny-multilingual",
                chatMode = ChatMode.ENGLISH_TUTOR,
                language = ResponseLanguage.AUTO,
                voiceInputLanguage = VoiceInputLanguage.AUTO,
            )
        }
        org.junit.Assert.assertNull(OfflineVoiceHook.preferredSpeechLocaleTag(OfflineAiPrefs.read(ctx)))
        assertTrue(SherpaOfflineSttEngine.isAvailableFor(ctx))

        OfflineAiPrefs.update(ctx) { it.copy(voiceInputLanguage = VoiceInputLanguage.VIETNAMESE) }
        assertEquals("vi-VN", OfflineVoiceHook.preferredSpeechLocaleTag(OfflineAiPrefs.read(ctx)))
        assertTrue(SherpaOfflineSttEngine.isAvailableFor(ctx))

        OfflineAiPrefs.update(ctx) { it.copy(voiceInputLanguage = VoiceInputLanguage.ENGLISH) }
        assertEquals("en-US", OfflineVoiceHook.preferredSpeechLocaleTag(OfflineAiPrefs.read(ctx)))
        assertTrue(SherpaOfflineSttEngine.isAvailableFor(ctx))

        OfflineAiPrefs.update(ctx) { it.copy(voiceInputLanguage = VoiceInputLanguage.AUTO) }
        Log.i(tag, "ENGLISH_TUTOR AUTO/VN/EN voiceInputLanguage switch OK")
    }

    @Test
    fun twoWayVoiceRapidRestartAndLanguageCycleOnDevice() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        ensureSttPresetInstalled(ctx, "whisper-tiny-multilingual")
        inst.uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.RECORD_AUDIO)

        OfflineAiPrefs.update(ctx) {
            it.copy(
                offlineSttEnabled = true,
                activeSttModelId = "whisper-tiny-multilingual",
                bargeInEnabled = true,
                voiceInputLanguage = VoiceInputLanguage.AUTO,
                chatMode = ChatMode.ENGLISH_TUTOR,
                language = ResponseLanguage.AUTO,
            )
        }

        val errors = mutableListOf<String>()
        val cb = object : TwoWayVoiceCallbacks {
            override fun onTranscript(text: String) {}
            override fun onBargeIn() {}
            override fun onGentleNudge() {}
            override fun onIdleGoodbye() {}
            override fun onError(message: String) {
                Log.e(tag, "Rapid restart error: $message")
                errors.add(message)
            }
        }
        try {
            repeat(3) { round ->
                assertTrue("start() failed on round $round", TwoWayVoiceController.start(ctx, cb))
                waitUntil(2_000L) { TwoWayVoiceController.isRunning() && TwoWayVoiceController.phase.value == TwoWayVoicePhase.LISTENING }
                TwoWayVoiceController.syncPlaybackState(speaking = true, thinking = false)
                TwoWayVoiceController.forceListenNow()
                Thread.sleep(250L)
                assertTrue("Expected running=true on round $round, errors=$errors", TwoWayVoiceController.isRunning())
                assertEquals("Expected LISTENING on round $round", TwoWayVoicePhase.LISTENING, TwoWayVoiceController.phase.value)
                TwoWayVoiceController.stop()
                OfflineVoiceHook.cycleVoiceInputLanguage(ctx)
            }
            assertTrue("Expected 0 errors during rapid restart + language cycle, got $errors", errors.isEmpty())
            Log.i(tag, "Rapid restart x3 + language cycle OK (0 errors)")
        } finally {
            TwoWayVoiceController.stop()
            OfflineAiPrefs.update(ctx) { it.copy(voiceInputLanguage = VoiceInputLanguage.AUTO) }
        }
    }

    @Test
    fun twoWayVoiceControllerLiveAudioAndSettingsUiOnDevice() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        ensureSttPresetInstalled(ctx, "whisper-tiny-multilingual")
        inst.uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.RECORD_AUDIO)

        OfflineAiPrefs.update(ctx) {
            it.copy(
                offlineSttEnabled = true,
                activeSttModelId = "whisper-tiny-multilingual",
                activeSttModelName = "Whisper Tiny (Anh + Việt · Khuyên dùng)",
                bargeInEnabled = true,
                sentenceStreamingEnabled = true,
                kidFriendlyVoice = true,
                chatMode = ChatMode.NORMAL,
                language = ResponseLanguage.AUTO,
            )
        }

        val errors = mutableListOf<String>()
        val started = TwoWayVoiceController.start(
            ctx,
            object : TwoWayVoiceCallbacks {
                override fun onTranscript(text: String) { Log.i(tag, "Live transcript: $text") }
                override fun onBargeIn() { Log.i(tag, "Live barge-in triggered") }
                override fun onGentleNudge() { Log.i(tag, "Live gentle nudge") }
                override fun onIdleGoodbye() { Log.i(tag, "Live idle goodbye") }
                override fun onError(message: String) {
                    Log.e(tag, "Live controller error: $message")
                    errors.add(message)
                }
            },
        )
        assertTrue("TwoWayVoiceController.start() returned false", started)
        try {
            waitUntil(2_000L) {
                TwoWayVoiceController.isRunning() &&
                    TwoWayVoiceController.usingOfflineStt.value &&
                    TwoWayVoiceController.phase.value == TwoWayVoicePhase.LISTENING
            }
            assertTrue("Expected running=true, errors=$errors", TwoWayVoiceController.isRunning())
            assertTrue("Expected usingOfflineStt=true", TwoWayVoiceController.usingOfflineStt.value)
            assertEquals(TwoWayVoicePhase.LISTENING, TwoWayVoiceController.phase.value)

            TwoWayVoiceController.syncPlaybackState(speaking = true, thinking = false)
            Thread.sleep(350L)
            assertEquals(TwoWayVoicePhase.SPEAKING, TwoWayVoiceController.phase.value)

            TwoWayVoiceController.forceListenNow()
            Thread.sleep(200L)
            assertEquals(TwoWayVoicePhase.LISTENING, TwoWayVoiceController.phase.value)
            Log.i(tag, "TwoWayVoiceController live AudioRecord + AEC/NS + phase transitions OK")
        } finally {
            TwoWayVoiceController.stop()
        }
        assertFalse(TwoWayVoiceController.isRunning())
        assertEquals(TwoWayVoicePhase.IDLE, TwoWayVoiceController.phase.value)
        assertTrue("Unexpected controller errors: $errors", errors.isEmpty())

        // Render VoiceConversationSettingsSection Compose card on MainActivity
        val intent = Intent(ctx, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val activity = inst.startActivitySync(intent)
        val widthPx = activity.resources.displayMetrics.widthPixels.coerceAtLeast(1080)
        var composeView: ComposeView? = null
        val decor = activity.window.decorView as ViewGroup
        val renderedPng = File(ctx.cacheDir, "twoway_settings_card.png")
        try {
            inst.runOnMainSync {
                val cv = ComposeView(activity).apply {
                    setBackgroundColor(Color.parseColor("#0D151D"))
                    layoutParams = FrameLayout.LayoutParams(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
                    setContent {
                        MaterialTheme {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .background(androidx.compose.ui.graphics.Color(0xFF0D151D)),
                            ) {
                                VoiceConversationSettingsSection()
                            }
                        }
                    }
                }
                decor.addView(cv)
                composeView = cv
            }
            inst.waitForIdleSync()
            Thread.sleep(700L)
            inst.runOnMainSync {
                val view = composeView!!
                val wSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
                val hSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                view.measure(wSpec, hSpec)
                val measuredH = view.measuredHeight.coerceAtLeast(200)
                view.layout(0, 0, widthPx, measuredH)
                val bitmap = Bitmap.createBitmap(widthPx, measuredH, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                FileOutputStream(renderedPng).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                bitmap.recycle()
                Log.i(tag, "Rendered VoiceConversationSettingsSection PNG: ${widthPx}x${measuredH} (${renderedPng.length()} B)")
            }
            assertTrue("Expected rendered PNG > 10 KB", renderedPng.length() > 10_000L)
        } finally {
            renderedPng.delete()
            inst.runOnMainSync { composeView?.let { decor.removeView(it) } }
        }
        SherpaOfflineSttEngine.unload()
    }

    private fun ensureSttPresetInstalled(ctx: android.content.Context, presetId: String) {
        if (OfflineSttStorage.resolveInstalled(ctx, presetId) != null) return
        val preset = OfflineSttCatalog.presets.first { it.id == presetId }
        val dlStart = SystemClock.elapsedRealtime()
        OfflineSttStorage.downloadPreset(ctx, preset)
        val deadline = dlStart + 180_000L
        Thread.sleep(250L)
        while (SystemClock.elapsedRealtime() < deadline) {
            when (val s = OfflineSttStorage.state.value) {
                is TransferState.Error -> fail("STT download failed for $presetId: ${s.message}")
                is TransferState.Working -> Thread.sleep(500L)
                TransferState.Idle -> break
            }
        }
        assertNotNull("Timed out downloading $presetId", OfflineSttStorage.resolveInstalled(ctx, presetId))
        Log.i(tag, "Downloaded $presetId in ${SystemClock.elapsedRealtime() - dlStart} ms")
    }

    private fun ensureVietnameseTtsInstalled(ctx: android.content.Context, presetId: String) {
        if (VietnameseVoiceStorage.resolveInstalled(ctx, presetId) != null) return
        val preset = VietnameseVoiceCatalog.presets.first { it.id == presetId }
        val dlStart = SystemClock.elapsedRealtime()
        VietnameseVoiceStorage.downloadPreset(ctx, preset)
        val deadline = dlStart + 120_000L
        Thread.sleep(250L)
        while (SystemClock.elapsedRealtime() < deadline) {
            when (val s = VietnameseVoiceStorage.state.value) {
                is TransferState.Error -> fail("TTS download failed for $presetId: ${s.message}")
                is TransferState.Working -> Thread.sleep(400L)
                TransferState.Idle -> break
            }
        }
        assertNotNull("Timed out downloading $presetId", VietnameseVoiceStorage.resolveInstalled(ctx, presetId))
        Log.i(tag, "Downloaded TTS $presetId in ${SystemClock.elapsedRealtime() - dlStart} ms")
    }

    private fun extractSpeechViaVad(ctx: android.content.Context, samples16k: FloatArray): FloatArray? {
        val segments = SherpaOfflineSttEngine.extractSpeechSegments(ctx, samples16k, kidFriendly = true).getOrThrow()
        val totalLen = segments.sumOf { it.size }
        Log.i(tag, "VAD segments=${segments.size}, extractedSamples=$totalLen")
        if (totalLen == 0) return null
        val out = FloatArray(totalLen)
        var pos = 0
        for (seg in segments) {
            System.arraycopy(seg, 0, out, pos, seg.size)
            pos += seg.size
        }
        return out
    }

    private fun resamplePcm16ToFloat16k(pcm: ShortArray, srcRate: Int): FloatArray {
        if (pcm.isEmpty() || srcRate <= 0) return FloatArray(0)
        if (srcRate == 16_000) return FloatArray(pcm.size) { pcm[it] / 32768f }
        val dstLen = (pcm.size.toLong() * 16_000L / srcRate).toInt().coerceAtLeast(1)
        val out = FloatArray(dstLen)
        val ratio = srcRate.toDouble() / 16_000.0
        for (i in 0 until dstLen) {
            val srcPos = i * ratio
            val idx = srcPos.toInt().coerceIn(0, pcm.lastIndex)
            val nextIdx = (idx + 1).coerceIn(0, pcm.lastIndex)
            val frac = (srcPos - idx).toFloat()
            val s0 = pcm[idx] / 32768f
            val s1 = pcm[nextIdx] / 32768f
            out[i] = s0 + (s1 - s0) * frac
        }
        return out
    }

    private fun synthesizeEnglishWav(
        ctx: android.content.Context,
        text: String,
        pitch: Float = 1.0f,
        rate: Float = 1.0f,
        preferMale: Boolean? = null,
    ): Pair<ShortArray, Int> {
        val initLatch = CountDownLatch(1)
        var initOk = false
        var tts: TextToSpeech? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            tts = TextToSpeech(ctx) { status ->
                initOk = status == TextToSpeech.SUCCESS
                initLatch.countDown()
            }
        }
        try {
            assertTrue("Android TTS init timed out", initLatch.await(10, TimeUnit.SECONDS))
            assertTrue("Android TTS init failed", initOk)
            val engine = tts!!
            engine.language = Locale.US
            if (preferMale != null) {
                val voices = runCatching { engine.voices?.toList() }.getOrNull().orEmpty()
                OfflineVoiceHook.pickEnglishVoice(voices, preferMale = preferMale)?.let {
                    engine.voice = it
                    Log.i(tag, "Selected matched EN voice: ${it.name} (preferMale=$preferMale)")
                }
            }
            engine.setPitch(pitch)
            engine.setSpeechRate(rate)
            val wavFile = File(ctx.cacheDir, "en_roundtrip_${UUID.randomUUID()}.wav")
            try {
                val doneLatch = CountDownLatch(1)
                var failed = false
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { doneLatch.countDown() }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { failed = true; doneLatch.countDown() }
                    override fun onError(utteranceId: String?, errorCode: Int) { failed = true; doneLatch.countDown() }
                })
                val res = engine.synthesizeToFile(text, Bundle(), wavFile, UUID.randomUUID().toString())
                assertEquals(TextToSpeech.SUCCESS, res)
                assertTrue("English WAV render timed out", doneLatch.await(10, TimeUnit.SECONDS))
                assertFalse("English WAV render failed", failed)
                return parsePcm16Wav(wavFile.readBytes())
            } finally {
                wavFile.delete()
            }
        } finally {
            runCatching { tts?.stop(); tts?.shutdown() }
        }
    }

    private fun parsePcm16Wav(bytes: ByteArray): Pair<ShortArray, Int> {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var sampleRate = 22_050
        var channels = 1
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = bb.getInt(offset + 4)
            offset += 8
            if (chunkId == "fmt " && chunkSize >= 16 && offset + 16 <= bytes.size) {
                channels = bb.getShort(offset + 2).toInt().coerceAtLeast(1)
                sampleRate = bb.getInt(offset + 4).coerceAtLeast(8_000)
            } else if (chunkId == "data") {
                val end = (offset + chunkSize).coerceAtMost(bytes.size)
                val frames = (end - offset) / (2 * channels)
                val mono = ShortArray(frames)
                for (i in 0 until frames) {
                    mono[i] = bb.getShort(offset + i * 2 * channels)
                }
                return mono to sampleRate
            }
            offset += chunkSize
        }
        fail("WAV data chunk not found")
        return ShortArray(0) to sampleRate
    }

    private fun waitUntil(timeoutMs: Long, cond: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (cond()) return
            Thread.sleep(50L)
        }
    }
}
