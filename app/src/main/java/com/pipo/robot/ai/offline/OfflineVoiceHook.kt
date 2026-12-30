package com.pipo.robot.ai.offline

import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.util.Log
import com.pipo.offlineai.ChatMode
import com.pipo.offlineai.OfflineAiPrefs
import com.pipo.offlineai.OfflineAiSettings
import com.pipo.offlineai.ResponseLanguage
import java.util.Locale

/** Switches Android TTS between Vietnamese and Pipo's default English voice safely per spoken line. */
object OfflineVoiceHook {
    private const val TAG = "PipoOfflineAI"
    private val LOCALE_VI = Locale.forLanguageTag("vi-VN")

    @Volatile
    private var activeLang: String = "en"

    @Volatile
    private var loggedMissingViVoice = false

    internal fun pickVietnameseVoice(voices: List<Voice>): Voice? =
        voices
            .filter { it.locale.language == "vi" && "notInstalled" !in it.features.orEmpty() }
            .sortedWith(compareBy({ it.isNetworkConnectionRequired }, { -it.quality }))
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

    fun prepareVoiceFor(tts: TextToSpeech, text: String, defaultEnglishVoice: Voice?) {
        val wantVietnamese = isVietnameseText(text)
        runCatching {
            if (wantVietnamese) {
                val availability = tts.isLanguageAvailable(LOCALE_VI)
                if (availability >= TextToSpeech.LANG_AVAILABLE) {
                    if (activeLang != "vi") {
                        tts.language = LOCALE_VI
                        val voices = runCatching { tts.voices?.toList() }.getOrNull().orEmpty()
                        pickVietnameseVoice(voices)?.let { tts.voice = it }
                        activeLang = "vi"
                    }
                } else if (!loggedMissingViVoice) {
                    loggedMissingViVoice = true
                    Log.i(TAG, "Vietnamese TTS voice data not installed on device (code=$availability)")
                }
            } else if (activeLang == "vi") {
                tts.language = Locale.US
                defaultEnglishVoice?.let { tts.voice = it }
                activeLang = "en"
            }
        }.onFailure { e ->
            Log.w(TAG, "TTS language switch failed: ${e.javaClass.simpleName}")
        }
    }
}
