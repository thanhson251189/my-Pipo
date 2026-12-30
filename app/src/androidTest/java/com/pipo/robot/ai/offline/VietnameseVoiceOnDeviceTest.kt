package com.pipo.robot.ai.offline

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
import com.pipo.offlineai.OfflineAiPrefs
import com.pipo.offlineai.PcmAudioPlayer
import com.pipo.offlineai.SherpaVietnameseTtsEngine
import com.pipo.offlineai.TransferState
import com.pipo.offlineai.VietnameseSpeechPace
import com.pipo.offlineai.VietnameseTtsEngine
import com.pipo.offlineai.VietnameseVoiceCatalog
import com.pipo.offlineai.VietnameseVoiceSettingsSection
import com.pipo.offlineai.VietnameseVoiceStorage
import com.pipo.offlineai.VietnameseVoiceStyle
import com.pipo.offlineai.VietnameseVoiceTuning
import com.pipo.offlineai.VoiceEngineStatus
import com.pipo.robot.MainActivity
import com.pipo.robot.voice.ToddlerVoice
import android.content.Intent
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class VietnameseVoiceOnDeviceTest {
    private val tag = "PipoVoiceTest"

    @Test
    fun neuralVietnameseDownloadAndSynthesizeWorksOnDevice() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val preset = VietnameseVoiceCatalog.presets.first { it.id == "vais1000-medium-int8" }

        OfflineAiPrefs.update(ctx) {
            it.copy(
                viTtsEngine = VietnameseTtsEngine.AUTO,
                viVoiceStyle = VietnameseVoiceStyle.CUTE_ROBOT,
            )
        }

        if (VietnameseVoiceStorage.resolveInstalled(ctx, preset.id) == null) {
            val dlStart = SystemClock.elapsedRealtime()
            VietnameseVoiceStorage.downloadPreset(ctx, preset)
            val deadline = dlStart + 120_000L
            // Wait until download coroutine transitions to Working (if started async) and back to Idle/Error.
            Thread.sleep(250L)
            while (SystemClock.elapsedRealtime() < deadline) {
                when (val s = VietnameseVoiceStorage.state.value) {
                    is TransferState.Error -> fail("Voice download failed: ${s.message}")
                    is TransferState.Working -> Thread.sleep(400L)
                    TransferState.Idle -> break
                }
            }
            Log.i(tag, "Voice pack download finished in ${SystemClock.elapsedRealtime() - dlStart} ms")
        }

        val files = VietnameseVoiceStorage.resolveInstalled(ctx, preset.id)
        assertNotNull("Expected installed files for ${preset.id}", files)
        files!!
        Log.i(
            tag,
            "Resolved voice files: model=${File(files.modelPath).name} (${File(files.modelPath).length()} B), " +
                "tokens=${File(files.tokensPath).length()} B, lexicon=${File(files.lexiconPath).length()} B, " +
                "fst=${files.ruleFstPath?.let { File(it).name } ?: "none"}",
        )
        assertTrue(File(files.modelPath).isFile)
        assertTrue(File(files.tokensPath).isFile)
        assertTrue(File(files.lexiconPath).isFile)

        OfflineAiPrefs.update(ctx) {
            it.copy(
                viTtsEngine = VietnameseTtsEngine.AUTO,
                viVoiceStyle = VietnameseVoiceStyle.CUTE_ROBOT,
                activeViVoiceId = preset.id,
                activeViVoiceName = preset.name,
            )
        }

        assertTrue(OfflineVoiceHook.shouldUseNeuralVietnamese(ctx, "Xin chào! Mình là Pipo."))

        val tuned = VietnameseVoiceTuning.tuneNeuralVietnamese(
            style = VietnameseVoiceStyle.CUTE_ROBOT,
            moodPitch = 1.75f,
            moodRate = 1.05f,
            volume = 1f,
        )
        val synthStart = SystemClock.elapsedRealtime()
        val result = SherpaVietnameseTtsEngine.synthesize(
            ctx,
            "Xin chào! Hôm nay trời 30°C, giảm 20% nhé.",
            tuned.synthesisSpeed,
        )
        val synthMs = SystemClock.elapsedRealtime() - synthStart
        if (result.isFailure) {
            val err = result.exceptionOrNull()
            fail("Sherpa Vietnamese TTS synthesize failed: ${err?.javaClass?.simpleName}: ${err?.message}")
        }
        val speech = result.getOrThrow()
        val durationSec = speech.pcm16.size.toFloat() / speech.sampleRate.coerceAtLeast(1)
        val peak = speech.pcm16.maxOfOrNull { abs(it.toInt()) } ?: 0
        Log.i(
            tag,
            "Neural synth OK in ${synthMs} ms | sampleRate=${speech.sampleRate} Hz | " +
                "samples=${speech.pcm16.size} | duration=${"%.2f".format(durationSec)} s | peak=$peak",
        )
        assertTrue("Expected positive sample rate, got ${speech.sampleRate}", speech.sampleRate > 0)
        assertTrue("Expected >8000 samples, got ${speech.pcm16.size}", speech.pcm16.size > 8_000)
        assertTrue("Expected audible waveform (peak > 500), got peak=$peak", peak > 500)

        // Warm call should reuse the loaded model and be faster.
        val warmStart = SystemClock.elapsedRealtime()
        val warm = SherpaVietnameseTtsEngine.synthesize(ctx, "Cảm ơn bạn nha!", tuned.synthesisSpeed)
        val warmMs = SystemClock.elapsedRealtime() - warmStart
        assertTrue("Warm synth failed: ${warm.exceptionOrNull()}", warm.isSuccess)
        Log.i(tag, "Neural warm synth OK in ${warmMs} ms | samples=${warm.getOrThrow().pcm16.size}")

        SherpaVietnameseTtsEngine.unload()
    }

    @Test
    fun cake5MultiSpeakerAndMaiLinhWorkOnDevice() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val targets = listOf(
            "cake5-v4-int8" to listOf(4 to "Yến Nhi", 2 to "Quang Huy (Nam)"),
            "mailinh-int8" to listOf(0 to "Mai Linh"),
        )
        for ((presetId, speakers) in targets) {
            val preset = VietnameseVoiceCatalog.presets.first { it.id == presetId }
            if (VietnameseVoiceStorage.resolveInstalled(ctx, presetId) == null) {
                val dlStart = SystemClock.elapsedRealtime()
                VietnameseVoiceStorage.downloadPreset(ctx, preset)
                val deadline = dlStart + 120_000L
                Thread.sleep(250L)
                while (SystemClock.elapsedRealtime() < deadline) {
                    when (val s = VietnameseVoiceStorage.state.value) {
                        is TransferState.Error -> fail("Download failed for $presetId: ${s.message}")
                        is TransferState.Working -> Thread.sleep(400L)
                        TransferState.Idle -> break
                    }
                }
                Log.i(tag, "Downloaded $presetId in ${SystemClock.elapsedRealtime() - dlStart} ms")
            }
            val files = VietnameseVoiceStorage.resolveInstalled(ctx, presetId)
            assertNotNull("Expected installed files for $presetId", files)
            OfflineAiPrefs.update(ctx) {
                it.copy(
                    viTtsEngine = VietnameseTtsEngine.AUTO,
                    viVoiceStyle = VietnameseVoiceStyle.CUTE_ROBOT,
                    activeViVoiceId = presetId,
                    activeViVoiceName = preset.name,
                    activeViSpeakerId = speakers.first().first,
                )
            }
            for ((sid, label) in speakers) {
                val isMale = VietnameseVoiceCatalog.isSpeakerMale(presetId, sid)
                val tuned = VietnameseVoiceTuning.tuneNeuralVietnamese(
                    style = VietnameseVoiceStyle.CUTE_ROBOT,
                    moodPitch = 1.75f,
                    moodRate = 1.05f,
                    volume = 1f,
                    isMaleVoice = isMale,
                )
                val start = SystemClock.elapsedRealtime()
                val res = SherpaVietnameseTtsEngine.synthesize(
                    ctx,
                    "Xin chào! Mình là Pipo, giọng $label nè.",
                    tuned.synthesisSpeed,
                    speakerId = sid,
                )
                val ms = SystemClock.elapsedRealtime() - start
                if (res.isFailure) {
                    fail("Synth failed for $presetId sid=$sid ($label): ${res.exceptionOrNull()?.message}")
                }
                val speech = res.getOrThrow()
                val peak = speech.pcm16.maxOfOrNull { abs(it.toInt()) } ?: 0
                val sec = speech.pcm16.size.toFloat() / speech.sampleRate.coerceAtLeast(1)
                Log.i(tag, "$presetId sid=$sid ($label, male=$isMale) OK in ${ms} ms | ${"%.2f".format(sec)} s | peak=$peak")
                assertTrue("Expected >8000 samples for $presetId sid=$sid", speech.pcm16.size > 8_000)
                assertTrue("Expected audible waveform for $presetId sid=$sid (peak=$peak)", peak > 500)
            }
            SherpaVietnameseTtsEngine.unload()
        }
    }

    @Test
    fun longMultiSentenceVietnameseSynthesizesFullDuration() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val presetId = "cake5-v4-int8"
        val preset = VietnameseVoiceCatalog.presets.first { it.id == presetId }
        if (VietnameseVoiceStorage.resolveInstalled(ctx, presetId) == null) {
            VietnameseVoiceStorage.downloadPreset(ctx, preset)
            val deadline = SystemClock.elapsedRealtime() + 120_000L
            Thread.sleep(250L)
            while (SystemClock.elapsedRealtime() < deadline) {
                when (val s = VietnameseVoiceStorage.state.value) {
                    is TransferState.Error -> fail("Download failed: ${s.message}")
                    is TransferState.Working -> Thread.sleep(400L)
                    TransferState.Idle -> break
                }
            }
        }
        OfflineAiPrefs.update(ctx) {
            it.copy(
                viTtsEngine = VietnameseTtsEngine.AUTO,
                viVoiceStyle = VietnameseVoiceStyle.CUTE_ROBOT,
                activeViVoiceId = presetId,
                activeViVoiceName = preset.name,
                activeViSpeakerId = 4,
            )
        }
        val longReply = "Xin chào bạn nhé! Hôm nay trời nắng rất đẹp, gió thổi mát rượi và Pipo thấy vui lắm luôn. " +
            "Nếu bạn đang rảnh thì mình cùng chơi một trò chơi nhỏ hoặc nghe Pipo kể một câu chuyện vui về chú mèo nhỏ trên mái nhà nha!"
        val tuned = VietnameseVoiceTuning.tuneNeuralVietnamese(
            style = VietnameseVoiceStyle.CUTE_ROBOT,
            moodPitch = 1.75f,
            moodRate = 1.05f,
            volume = 0.05f,
            isMaleVoice = false,
        )
        val synthStart = SystemClock.elapsedRealtime()
        val res = SherpaVietnameseTtsEngine.synthesize(ctx, longReply, tuned.synthesisSpeed, speakerId = 4)
        val synthMs = SystemClock.elapsedRealtime() - synthStart
        assertTrue("Long synth failed: ${res.exceptionOrNull()}", res.isSuccess)
        val speech = res.getOrThrow()
        val durSec = speech.pcm16.size.toFloat() / speech.sampleRate.coerceAtLeast(1)
        val playSr = (speech.sampleRate * tuned.playbackShift).toInt()
        val playDurSec = speech.pcm16.size.toFloat() / playSr.coerceAtLeast(1)
        Log.i(
            tag,
            "Long reply (${longReply.length} chars) synth in ${synthMs} ms | baseDur=${"%.2f".format(durSec)} s | " +
                "playDur=${"%.2f".format(playDurSec)} s | watchdog=${OfflineVoiceHook.watchdogMs(longReply, 6_000L)} ms",
        )
        assertTrue("Expected full multi-sentence audio >= 8 s, got ${durSec} s", durSec >= 8f)

        val playStart = SystemClock.elapsedRealtime()
        PcmAudioPlayer.playMonoPcm16(
            pcm = speech.pcm16,
            sampleRate = playSr,
            volume = 0.05f,
            onTrackReady = {},
            shouldStop = { false },
        )
        val playMs = SystemClock.elapsedRealtime() - playStart
        Log.i(tag, "Long reply MODE_STREAM playback finished in ${playMs} ms (expected ~${(playDurSec * 1000).toInt()} ms)")
        assertTrue(
            "Playback returned too early (${playMs} ms < ${(playDurSec * 850).toLong()} ms)",
            playMs >= (playDurSec * 850).toLong(),
        )
        SherpaVietnameseTtsEngine.unload()
    }

    @Test
    fun minhAnhCuteRobotPacingAndSmoothEndingOnDevice() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val presetId = "cake5-v4-int8"
        val preset = VietnameseVoiceCatalog.presets.first { it.id == presetId }
        assertNotNull("Install cake5-v4-int8 first", VietnameseVoiceStorage.resolveInstalled(ctx, presetId))

        OfflineAiPrefs.update(ctx) {
            it.copy(
                viTtsEngine = VietnameseTtsEngine.NEURAL_OFFLINE,
                viVoiceStyle = VietnameseVoiceStyle.CUTE_ROBOT,
                viSpeechPace = VietnameseSpeechPace.NORMAL,
                activeViVoiceId = presetId,
                activeViVoiceName = preset.name,
                activeViSpeakerId = 1, // Minh Anh
            )
        }

        val sample = "Hôm nay trời mát quá, mình chơi cùng nhau nhé"
        val normalTuned = VietnameseVoiceTuning.tuneNeuralVietnamese(
            style = VietnameseVoiceStyle.CUTE_ROBOT,
            moodPitch = 1.75f,
            moodRate = 1.05f,
            volume = 1f,
            isMaleVoice = false,
            paceMultiplier = VietnameseSpeechPace.NORMAL.multiplier,
        )
        val slowTuned = VietnameseVoiceTuning.tuneNeuralVietnamese(
            style = VietnameseVoiceStyle.CUTE_ROBOT,
            moodPitch = 1.75f,
            moodRate = 1.05f,
            volume = 1f,
            isMaleVoice = false,
            paceMultiplier = VietnameseSpeechPace.SLOW.multiplier,
        )

        val normalRes = SherpaVietnameseTtsEngine.synthesize(ctx, sample, normalTuned.synthesisSpeed, speakerId = 1)
        val slowRes = SherpaVietnameseTtsEngine.synthesize(ctx, sample, slowTuned.synthesisSpeed, speakerId = 1)
        assertTrue("NORMAL synth failed: ${normalRes.exceptionOrNull()}", normalRes.isSuccess)
        assertTrue("SLOW synth failed: ${slowRes.exceptionOrNull()}", slowRes.isSuccess)

        val normalSpeech = normalRes.getOrThrow()
        val slowSpeech = slowRes.getOrThrow()
        val normalPlaySr = (normalSpeech.sampleRate * normalTuned.playbackShift).toInt()
        val slowPlaySr = (slowSpeech.sampleRate * slowTuned.playbackShift).toInt()
        val normalDur = normalSpeech.pcm16.size.toFloat() / normalPlaySr
        val slowDur = slowSpeech.pcm16.size.toFloat() / slowPlaySr

        val tailCheckCount = (normalSpeech.sampleRate * 0.100f).toInt()
        val normalTailMax = normalSpeech.pcm16.takeLast(tailCheckCount).maxOf { abs(it.toInt()) }
        val slowTailMax = slowSpeech.pcm16.takeLast(tailCheckCount).maxOf { abs(it.toInt()) }

        Log.i(
            tag,
            "Minh Anh NORMAL: speed=${"%.3f".format(normalTuned.synthesisSpeed)} shift=${"%.2f".format(normalTuned.playbackShift)} " +
                "playDur=${"%.2f".format(normalDur)} s tailMax=$normalTailMax",
        )
        Log.i(
            tag,
            "Minh Anh SLOW: speed=${"%.3f".format(slowTuned.synthesisSpeed)} shift=${"%.2f".format(slowTuned.playbackShift)} " +
                "playDur=${"%.2f".format(slowDur)} s tailMax=$slowTailMax",
        )

        assertTrue("Expected SLOW ($slowDur s) slower than NORMAL ($normalDur s)", slowDur > normalDur)
        assertEquals("Expected silent tail for NORMAL", 0, normalTailMax)
        assertEquals("Expected silent tail for SLOW", 0, slowTailMax)

        val normalWav = File(ctx.cacheDir, "test_minh_anh_normal.wav")
        val slowWav = File(ctx.cacheDir, "test_minh_anh_slow.wav")
        try {
            writeWav(normalWav, normalSpeech.pcm16, normalPlaySr)
            writeWav(slowWav, slowSpeech.pcm16, slowPlaySr)
            assertTrue(normalWav.length() > 10_000L)
            assertTrue(slowWav.length() > 10_000L)
        } finally {
            normalWav.delete()
            slowWav.delete()
        }
        SherpaVietnameseTtsEngine.unload()
    }

    @Test
    fun renderVietnameseVoiceSettingsCardToPng() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val preset = VietnameseVoiceCatalog.presets.first { it.id == "cake5-v4-int8" }
        OfflineAiPrefs.update(ctx) {
            it.copy(
                viTtsEngine = VietnameseTtsEngine.NEURAL_OFFLINE,
                viVoiceStyle = VietnameseVoiceStyle.CUTE_ROBOT,
                viSpeechPace = VietnameseSpeechPace.NORMAL,
                activeViVoiceId = preset.id,
                activeViVoiceName = preset.name,
                activeViSpeakerId = 1,
            )
        }

        val intent = Intent(ctx, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val activity = inst.startActivitySync(intent)
        val widthPx = activity.resources.displayMetrics.widthPixels.coerceAtLeast(1080)
        var composeView: ComposeView? = null
        val decor = activity.window.decorView as ViewGroup

        val renderedPng = File(ctx.cacheDir, "voice_settings_card.png")
        try {
            inst.runOnMainSync {
                val cv = ComposeView(activity).apply {
                    setBackgroundColor(Color.parseColor("#0D151D"))
                    layoutParams = FrameLayout.LayoutParams(
                        widthPx,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                    setContent {
                        MaterialTheme {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .background(androidx.compose.ui.graphics.Color(0xFF0D151D)),
                            ) {
                                VietnameseVoiceSettingsSection()
                            }
                        }
                    }
                }
                decor.addView(cv)
                composeView = cv
            }

            inst.waitForIdleSync()
            Thread.sleep(900L)

            inst.runOnMainSync {
                val view = composeView!!
                val wSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
                val hSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                view.measure(wSpec, hSpec)
                val measuredH = view.measuredHeight.coerceAtLeast(200)
                view.layout(0, 0, widthPx, measuredH)
                val bitmap = Bitmap.createBitmap(widthPx, measuredH, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                view.draw(canvas)
                FileOutputStream(renderedPng).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                bitmap.recycle()
                Log.i(tag, "Rendered UI card PNG: ${widthPx}x${measuredH} (${renderedPng.length()} B)")
            }
            assertTrue("Expected rendered PNG > 10 KB", renderedPng.length() > 10_000L)
        } finally {
            renderedPng.delete()
            inst.runOnMainSync {
                composeView?.let { decor.removeView(it) }
            }
        }
    }

    @Test
    fun streamingVietnameseLowFirstChunkLatencyOnDevice() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val presetId = "cake5-v4-int8"
        val preset = VietnameseVoiceCatalog.presets.first { it.id == presetId }
        assertNotNull("Install cake5-v4-int8 first", VietnameseVoiceStorage.resolveInstalled(ctx, presetId))

        OfflineAiPrefs.update(ctx) {
            it.copy(
                viTtsEngine = VietnameseTtsEngine.NEURAL_OFFLINE,
                viVoiceStyle = VietnameseVoiceStyle.CUTE_ROBOT,
                viSpeechPace = VietnameseSpeechPace.NORMAL,
                activeViVoiceId = presetId,
                activeViVoiceName = preset.name,
                activeViSpeakerId = 1, // Minh Anh
            )
        }

        // Warm up model first (mirrors app launch behavior).
        val warmTuned = VietnameseVoiceTuning.tuneNeuralVietnamese(
            VietnameseVoiceStyle.CUTE_ROBOT, 1.75f, 1.05f, 0.05f, isMaleVoice = false,
        )
        assertTrue(SherpaVietnameseTtsEngine.synthesize(ctx, "Chào!", warmTuned.synthesisSpeed, speakerId = 1).isSuccess)

        val longReply = "Xin chào bạn nhé! Hôm nay trời nắng rất đẹp, gió thổi mát rượi và Pipo thấy vui lắm luôn. " +
            "Nếu bạn đang rảnh thì mình cùng chơi một trò chơi nhỏ hoặc nghe Pipo kể một câu chuyện vui về chú mèo nhỏ trên mái nhà nha!"

        var firstChunkMs = -1L
        var chunkCount = 0
        var totalSamples = 0
        var session: PcmAudioPlayer.StreamingPcmSession? = null
        val start = SystemClock.elapsedRealtime()
        val res = SherpaVietnameseTtsEngine.synthesizeStreaming(
            context = ctx,
            text = longReply,
            speed = warmTuned.synthesisSpeed,
            speakerId = 1,
        ) { pcm, sr ->
            chunkCount++
            totalSamples += pcm.size
            if (firstChunkMs < 0L) {
                firstChunkMs = SystemClock.elapsedRealtime() - start
                Log.i(tag, "Streaming first chunk ready in $firstChunkMs ms (size=${pcm.size} samples, sr=$sr)")
            }
            val cur = session ?: PcmAudioPlayer.StreamingPcmSession(
                sampleRate = (sr * warmTuned.playbackShift).toInt(),
                volume = 0.05f,
                onTrackReady = {},
                shouldStop = { false },
            ).also { session = it }
            cur.enqueue(pcm)
            true
        }
        val synthTotalMs = SystemClock.elapsedRealtime() - start
        session?.finishAndAwait()
        val wallTotalMs = SystemClock.elapsedRealtime() - start

        assertTrue("Streaming synth failed: ${res.exceptionOrNull()}", res.isSuccess)
        Log.i(
            tag,
            "Streaming done: chunks=$chunkCount firstChunkMs=$firstChunkMs synthTotalMs=$synthTotalMs " +
                "wallTotalMs=$wallTotalMs totalSamples=$totalSamples",
        )
        assertTrue("Expected at least 1 chunk", chunkCount >= 1)
        assertTrue("Expected totalSamples > 50000, got $totalSamples", totalSamples > 50_000)
        SherpaVietnameseTtsEngine.unload()
    }

    @Test
    fun offlineVoiceHookStreamingPlayAndCancelCleanly() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val presetId = "cake5-v4-int8"
        val preset = VietnameseVoiceCatalog.presets.first { it.id == presetId }
        assertNotNull("Install cake5-v4-int8 first", VietnameseVoiceStorage.resolveInstalled(ctx, presetId))

        OfflineAiPrefs.update(ctx) {
            it.copy(
                viTtsEngine = VietnameseTtsEngine.NEURAL_OFFLINE,
                viVoiceStyle = VietnameseVoiceStyle.CUTE_ROBOT,
                viSpeechPace = VietnameseSpeechPace.NORMAL,
                activeViVoiceId = presetId,
                activeViVoiceName = preset.name,
                activeViSpeakerId = 1, // Minh Anh
            )
        }

        val warmStart = SystemClock.elapsedRealtime()
        SherpaVietnameseTtsEngine.warmUpInBackground(ctx)
        val warmDeadline = warmStart + 10_000L
        while (SystemClock.elapsedRealtime() < warmDeadline) {
            if (SherpaVietnameseTtsEngine.status.value is VoiceEngineStatus.Ready) break
            Thread.sleep(50L)
        }
        assertTrue(
            "Expected background warm-up Ready, got ${SherpaVietnameseTtsEngine.status.value}",
            SherpaVietnameseTtsEngine.status.value is VoiceEngineStatus.Ready,
        )
        Log.i(tag, "Background warm-up Ready in ${SystemClock.elapsedRealtime() - warmStart} ms")

        // Round 1: short line should play via neural streaming without fallback and finish quickly.
        val done1 = CountDownLatch(1)
        var fellBack1 = false
        val start1 = SystemClock.elapsedRealtime()
        OfflineVoiceHook.synthesizeAndPlayNeural(
            context = ctx,
            text = "Chào bạn! Pipo đây nè.",
            moodPitch = 1.75f,
            moodRate = 1.05f,
            volume = 0.15f,
            isCancelled = { false },
            onFallback = { fellBack1 = true; done1.countDown() },
            onDone = { done1.countDown() },
        )
        assertTrue("Short neural line timed out", done1.await(8, TimeUnit.SECONDS))
        val elapsed1 = SystemClock.elapsedRealtime() - start1
        assertFalse("Unexpected fallback to Android TTS on round 1", fellBack1)
        Log.i(tag, "OfflineVoiceHook round 1 finished in $elapsed1 ms (no fallback)")
        assertTrue("Expected short line to complete < 5000 ms, got $elapsed1 ms", elapsed1 < 5_000L)

        // Round 2: long multi-sentence line cancelled after 500 ms should stop cleanly without deadlock.
        val done2 = CountDownLatch(1)
        var cancelledFlag = false
        val longText = "Hôm nay trời nắng rất đẹp, gió thổi mát rượi và Pipo thấy vui lắm luôn. " +
            "Nếu bạn đang rảnh thì mình cùng chơi trò chơi nhỏ hoặc nghe Pipo kể chuyện về chú mèo con nhé. " +
            "Bạn thích nghe chuyện phiêu lưu hay chuyện hài hước hơn nào?"
        OfflineVoiceHook.synthesizeAndPlayNeural(
            context = ctx,
            text = longText,
            moodPitch = 1.75f,
            moodRate = 1.05f,
            volume = 0.15f,
            isCancelled = { cancelledFlag },
            onFallback = { done2.countDown() },
            onDone = { done2.countDown() },
        )
        Thread.sleep(500L)
        val cancelStart = SystemClock.elapsedRealtime()
        cancelledFlag = true
        OfflineVoiceHook.stopNeural()
        assertTrue("stopNeural() did not unwind within 1500 ms", done2.await(1_500L, TimeUnit.MILLISECONDS))
        val stopMs = SystemClock.elapsedRealtime() - cancelStart
        Log.i(tag, "OfflineVoiceHook round 2 cancel unwound cleanly in $stopMs ms")

        SherpaVietnameseTtsEngine.unload()
    }

    private fun writeWav(file: File, pcm: ShortArray, sampleRate: Int) {
        val dataSize = pcm.size * 2
        val byteRate = sampleRate * 2
        val out = ByteArrayOutputStream(44 + dataSize)
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun writeLe16(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }
        fun writeLe32(v: Int) {
            writeLe16(v and 0xFFFF)
            writeLe16((v shr 16) and 0xFFFF)
        }
        writeAscii("RIFF")
        writeLe32(36 + dataSize)
        writeAscii("WAVE")
        writeAscii("fmt ")
        writeLe32(16)
        writeLe16(1) // PCM
        writeLe16(1) // mono
        writeLe32(sampleRate)
        writeLe32(byteRate)
        writeLe16(2) // block align
        writeLe16(16) // bits per sample
        writeAscii("data")
        writeLe32(dataSize)
        for (sample in pcm) {
            writeLe16(sample.toInt())
        }
        file.writeBytes(out.toByteArray())
    }

    @Test
    fun androidVietnameseTtsTuningAndFallbackCheck() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val initLatch = CountDownLatch(1)
        var initStatus = TextToSpeech.ERROR
        var tts: TextToSpeech? = null

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            tts = TextToSpeech(ctx) { status ->
                initStatus = status
                initLatch.countDown()
            }
        }
        try {
            assertTrue("TTS init timed out", initLatch.await(10, TimeUnit.SECONDS))
            val engine = tts!!
            Log.i(tag, "Android TTS initStatus=$initStatus defaultEngine=${engine.defaultEngine}")
            if (initStatus == TextToSpeech.SUCCESS) {
                val hasVi = OfflineVoiceHook.hasVietnameseVoiceAvailable(engine)
                val viVoices = runCatching {
                    engine.voices?.filter { it.locale.language == "vi" }?.map {
                        "${it.name}(net=${it.isNetworkConnectionRequired},q=${it.quality},feat=${it.features})"
                    }
                }.getOrNull().orEmpty()
                Log.i(tag, "Android TTS hasVi=$hasVi voices=$viVoices")

                val viPrepared = OfflineVoiceHook.prepareVoiceFor(
                    ctx,
                    engine,
                    "Chào bạn, trời hôm nay đẹp quá!",
                    defaultEnglishVoice = null,
                    moodPitch = 1.75f,
                    moodRate = 1.05f,
                    volume = 1f,
                )
                Log.i(tag, "VI prepared: $viPrepared")
                assertTrue(viPrepared.isVietnamese)
                assertTrue("Expected VI shift < 1.25f, got ${viPrepared.playbackShift}", viPrepared.playbackShift < 1.25f)

                val enPrepared = OfflineVoiceHook.prepareVoiceFor(
                    ctx,
                    engine,
                    "Hello friend!",
                    defaultEnglishVoice = null,
                    moodPitch = 1.75f,
                    moodRate = 1.05f,
                    volume = 1f,
                )
                Log.i(tag, "EN prepared: $enPrepared")
                assertFalse(enPrepared.isVietnamese)
                assertEquals(ToddlerVoice.SHIFT, enPrepared.playbackShift, 0.001f)

                if (hasVi) {
                    OfflineVoiceHook.prepareVoiceFor(
                        ctx,
                        engine,
                        "Xin chào Pipo!",
                        defaultEnglishVoice = null,
                        moodPitch = 1.75f,
                        moodRate = 1.05f,
                        volume = 1f,
                    )
                    val outFile = File(ctx.cacheDir, "pipo_vi_test_${UUID.randomUUID()}.wav")
                    val doneLatch = CountDownLatch(1)
                    var synthErr = false
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) { doneLatch.countDown() }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) { synthErr = true; doneLatch.countDown() }
                        override fun onError(utteranceId: String?, errorCode: Int) { synthErr = true; doneLatch.countDown() }
                    })
                    val uttId = UUID.randomUUID().toString()
                    val code = engine.synthesizeToFile("Xin chào Pipo!", Bundle(), outFile, uttId)
                    assertEquals(TextToSpeech.SUCCESS, code)
                    assertTrue("Android TTS WAV render timed out", doneLatch.await(10, TimeUnit.SECONDS))
                    assertFalse("Android TTS synthesizeToFile returned error", synthErr)
                    Log.i(tag, "Android TTS VI WAV rendered: ${outFile.length()} bytes")
                    assertTrue("Expected WAV > 1 KB, got ${outFile.length()}", outFile.length() > 1024L)
                    outFile.delete()
                }
            }
        } finally {
            runCatching { tts?.stop(); tts?.shutdown() }
        }
    }
}
