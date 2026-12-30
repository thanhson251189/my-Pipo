# Voice — nghe và nói trên thiết bị

Pipo nói và nghe **hoàn toàn trên máy**, không cloud STT/TTS. Phần wake word dùng Vosk (Apache 2.0) với model tải một lần, khoá SHA-256; phần TTS và micro chat có hook song ngữ Việt/Anh qua `OfflineVoiceHook`.

## File chính

- [PipoVoiceService.kt:53](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L53) — `class PipoVoiceService : Service()`, foreground service loại `microphone`, `exported="false"` ([AndroidManifest.xml](../../../app/src/main/AndroidManifest.xml)).
- [WakeModel.kt:21-29](../../../app/src/main/java/com/pipo/robot/voice/WakeModel.kt#L21-L29) — `URL_ZIP` [**:22**](../../../app/src/main/java/com/pipo/robot/voice/WakeModel.kt#L22), `SHA256` [**:23**](../../../app/src/main/java/com/pipo/robot/voice/WakeModel.kt#L23), trần dung lượng 60 MB zip / 120 MB sau giải nén; từ chối nếu checksum lệch ([**:68**](../../../app/src/main/java/com/pipo/robot/voice/WakeModel.kt#L68)).
- [PipoVoiceService.kt:213](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L213) — `inner class Ears : Thread("pipo-ears")`: `AudioRecord` nguồn `VOICE_RECOGNITION`.
- [CallAssembler.kt:26](../../../app/src/main/java/com/pipo/robot/voice/CallAssembler.kt#L26) — `poll(now)` ([**:91**](../../../app/src/main/java/com/pipo/robot/voice/CallAssembler.kt#L91)); [WakeCommands.kt:88](../../../app/src/main/java/com/pipo/robot/voice/WakeCommands.kt#L88) `bestWake`.
- [Voice.kt:445](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L445) — `class PipoVoice(ctx, focus)`: cổng duy nhất để Pipo nói; [SpeechInput](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L500) cho micro chat.
- [VoicePolicy.kt:13](../../../app/src/main/java/com/pipo/robot/voice/VoicePolicy.kt#L13) — ma trận "có được cầm mic không".
- [PipoVoiceListener.kt:27](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceListener.kt#L27) — trạng thái + token bàn giao.

## Chuỗi nghe: 3 recogniser chạy song song

Model Vosk nạp ở [PipoVoiceService.kt:167](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L167), rồi [**:224-226**](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L224-L226) mở ba `Recognizer` trên cùng một luồng audio: `name` (top-3 cho "Pipo"), `commands` (grammar lệnh + tên app), và `words` (lời tự do). `CallAssembler.poll(now)` ([PipoVoiceService.kt:268](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L268)) chỉ chốt utterance khi 2/3 recogniser đồng ý.

Riêng micro bấm tay trong khung chat (`SpeechInput`, [Voice.kt:500](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L500)), [Voice.kt:579](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L579) gọi `OfflineVoiceHook.configureRecognizerIntent(ctx, intent)` để đặt ngôn ngữ theo `voiceInputLanguage` / `language`.

## Chuỗi nói: hai engine, một cổng (+ hook song ngữ & Neural offline)

`PipoVoice.speak` ([Voice.kt:465-490](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L465-L490)) nhận `onStart` để đồng bộ bóng chữ/miệng với lúc phát tiếng thật, dùng `OfflineVoiceHook.watchdogMs` ([**:478**](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L478)) và chọn engine:

```kotlin
if (mode == VoiceMode.SPOKEN && (tts.available || !tts.ready)) tts.speak(text, mood, onStart, done)
else babble.speak(text, mood, onStart, done)
```

- `AndroidTtsVoice` ([Voice.kt:93](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L93)) — chấp nhận máy sẵn sàng nếu có `Locale.US` hoặc `vi-VN` qua `OfflineVoiceHook.hasVietnameseVoiceAvailable` ([**:165**](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L165)). Khi câu pha Anh/Việt, `speakBilingualSegments` ([**:301**](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L301)) phát nối tiếp từng đoạn với khoảng lặng đuôi ngắn (`intermediate`) qua Piper VI và Android TTS `en-US`. Nhánh tiếng Việt ưu tiên `OfflineVoiceHook.synthesizeAndPlayNeural` và tự rơi về `speakWithAndroidTts` ([**:335**](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L335)) nếu lỗi, gọi `OfflineVoiceHook.prepareVoiceFor` ([**:350**](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L350)) và ngắt luồng Neural khi `stop()` ([**:376**](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L376)).
- `BabbleVoice` ([Voice.kt:394](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L394)) — tiếng "bíp bíp" theo âm tiết không cần TTS.
- `SoundSynth` ([SoundSynth.kt:18](../../../app/src/main/java/com/pipo/robot/voice/SoundSynth.kt#L18)) và `ToddlerVoice` ([ToddlerVoice.kt:13](../../../app/src/main/java/com/pipo/robot/voice/ToddlerVoice.kt#L13)) xử lý hiệu ứng và giọng trẻ con cho nhánh TTS.
- `SpeechController` ([SpeechController.kt:32](../../../app/src/main/java/com/pipo/robot/voice/SpeechController.kt#L32)) lo audio focus + watchdog.

## Tiết kiệm pin và bàn giao an toàn

- `VoicePolicy.blocked` ([VoicePolicy.kt:44](../../../app/src/main/java/com/pipo/robot/voice/VoicePolicy.kt#L44)) trả lý do chặn mic; `gapAfterSession` [**:62**](../../../app/src/main/java/com/pipo/robot/voice/VoicePolicy.kt#L62) và `gapFor` [**:69**](../../../app/src/main/java/com/pipo/robot/voice/VoicePolicy.kt#L69) nới khoảng nghỉ khi trượt nhiều lần.
- `handoffToken` ([PipoVoiceListener.kt:42](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceListener.kt#L42)) được đóng dấu vào Intent ở [PipoVoiceService.kt:203](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L203) và kiểm tra tại [MainActivity.kt:54-55](../../../app/src/main/java/com/pipo/robot/MainActivity.kt#L54-L55).

## Lệnh đặc thù

Test thuần, không cần thiết bị: [WakeModelTest.kt](../../../app/src/test/java/com/pipo/robot/voice/WakeModelTest.kt), [WakeCommandsTest.kt](../../../app/src/test/java/com/pipo/robot/voice/WakeCommandsTest.kt), [VoicePolicyTest.kt](../../../app/src/test/java/com/pipo/robot/voice/VoicePolicyTest.kt), [CallAssemblerTest.kt](../../../app/src/test/java/com/pipo/robot/voice/CallAssemblerTest.kt), [ToddlerVoiceTest.kt](../../../app/src/test/java/com/pipo/robot/voice/ToddlerVoiceTest.kt).
