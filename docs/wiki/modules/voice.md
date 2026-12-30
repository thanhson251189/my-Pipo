# Voice — nghe và nói trên thiết bị

Pipo nói và nghe **hoàn toàn trên máy**, không cloud STT/TTS. 12 file, ~1980 dòng. Phần nhận dạng dùng Vosk (Apache 2.0) với model tải một lần, khoá SHA-256.

## File chính

- [PipoVoiceService.kt:53](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L53) — `class PipoVoiceService : Service()`, foreground service loại `microphone`, `exported="false"` ([AndroidManifest.xml](../../../app/src/main/AndroidManifest.xml)).
- [WakeModel.kt:21-29](../../../app/src/main/java/com/pipo/robot/voice/WakeModel.kt#L21-L29) — `URL_ZIP` [**:22**](../../../app/src/main/java/com/pipo/robot/voice/WakeModel.kt#L22), `SHA256` [**:23**](../../../app/src/main/java/com/pipo/robot/voice/WakeModel.kt#L23), trần dung lượng 60 MB zip / 120 MB sau giải nén [**:25-27**](../../../app/src/main/java/com/pipo/robot/voice/WakeModel.kt#L25-L27); file bị **từ chối** nếu checksum lệch ([**:68**](../../../app/src/main/java/com/pipo/robot/voice/WakeModel.kt#L68)).
- [PipoVoiceService.kt:213](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L213) — `inner class Ears : Thread("pipo-ears")`: `AudioRecord` nguồn `VOICE_RECOGNITION`, không giành audio focus.
- [CallAssembler.kt:26](../../../app/src/main/java/com/pipo/robot/voice/CallAssembler.kt#L26) — [**:91**](../../../app/src/main/java/com/pipo/robot/voice/CallAssembler.kt#L91) `poll(now)`; [WakeCommands.kt:88](../../../app/src/main/java/com/pipo/robot/voice/WakeCommands.kt#L88) `bestWake`.
- [Voice.kt:330](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L330) — `class PipoVoice(ctx, focus)`: cổng duy nhất để Pipo nói.
- [VoicePolicy.kt:13](../../../app/src/main/java/com/pipo/robot/voice/VoicePolicy.kt#L13) — ma trận "có được cầm mic không".
- [PipoVoiceListener.kt:27](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceListener.kt#L27) — trạng thái + token bàn giao.

## Chuỗi nghe: 3 recogniser chạy song song

Model Vosk nạp ở [PipoVoiceService.kt:167](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L167) (`Model(WakeModel.dir(this))`), rồi [**:224-226**](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L224-L226) mở **ba** `Recognizer` trên cùng một luồng audio:

| Recognizer | Grammar | Vai trò |
| --- | --- | --- |
| `name` | `SPOTTER_GRAMMAR`, `setMaxAlternatives(3)` | Chấm câu nào có "Pipo" — top-3 để "Pipo, lock" xếp thứ hai vẫn tính |
| `commands` | `commandGrammar(apps)` [WakeCommands.kt:139](../../../app/src/main/java/com/pipo/robot/voice/WakeCommands.kt#L139) | Bắt lệnh, gồm cả tên app cài trên máy |
| `words` | không grammar | Lời tự do, dùng cho tên người và sửa lỗi |

`CallAssembler.poll(now)` ([CallAssembler.kt:91](../../../app/src/main/java/com/pipo/robot/voice/CallAssembler.kt#L91)) chỉ chốt một utterance khi **hai trong ba** recogniser đồng ý trong cùng cửa sổ thời gian — gọi ở [PipoVoiceService.kt:268](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L268). Đây là lý do cần tới 3 model nhỏ chạy song song: Vosk một mình nhận dạng sai quá nhiều để bật mic 24/7.

Sau đó `WakeCommands.interpret` ([WakeCommands.kt:46](../../../app/src/main/java/com/pipo/robot/voice/WakeCommands.kt#L46)) / `command` ([**:111**](../../../app/src/main/java/com/pipo/robot/voice/WakeCommands.kt#L111)) / `matchApp` ([**:160**](../../../app/src/main/java/com/pipo/robot/voice/WakeCommands.kt#L160)) dịch văn bản thành `WakeAction`; `act` ([PipoVoiceService.kt:185](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L185)) thực thi, `bringUp` ([**:200**](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L200)) mở Pipo qua `PipoPopUp.open` ([PipoPopUp.kt:40](../../../app/src/main/java/com/pipo/robot/voice/PipoPopUp.kt#L40)) — bubble overlay, nếu không được thì notification.

## Chuỗi nói: hai engine, một cổng

`PipoVoice.speak` ([Voice.kt:350-376](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L350-L376)) chọn engine ngay trong lambda `play` ([**:371-372**](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L371-L372)):

```kotlin
if (mode == VoiceMode.SPOKEN && (tts.available || !tts.ready)) tts.speak(text, mood, done)
else babble.speak(text, mood, done)
```

- `AndroidTtsVoice` ([Voice.kt:93](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L93)) — system `TextToSpeech`.
- `BabbleVoice` ([Voice.kt:281](../../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L281)) — tiếng "bíp bíp" phát âm theo âm tiết, **không cần TTS và không cần file audio**.
- `SoundSynth` ([SoundSynth.kt:18](../../../app/src/main/java/com/pipo/robot/voice/SoundSynth.kt#L18)) sinh PCM bằng toán học rồi `AudioTrack` phát (`render` [**:52**](../../../app/src/main/java/com/pipo/robot/voice/SoundSynth.kt#L52), `play` [**:104**](../../../app/src/main/java/com/pipo/robot/voice/SoundSynth.kt#L104), `sfx` [**:161**](../../../app/src/main/java/com/pipo/robot/voice/SoundSynth.kt#L161), `babble` [**:212**](../../../app/src/main/java/com/pipo/robot/voice/SoundSynth.kt#L212)). Đây là lớp phi-ngôn-ngữ (bíp, tiếng thở dài, cười khúc khích), không phải bản thay thế TTS.
- `ToddlerVoice` ([ToddlerVoice.kt:13](../../../app/src/main/java/com/pipo/robot/voice/ToddlerVoice.kt#L13)) nắn lại PCM của nhánh TTS cho ra giọng trẻ con (render chậm + cao, phát lại nhanh 1.45×), `parseWav` [**:31**](../../../app/src/main/java/com/pipo/robot/voice/ToddlerVoice.kt#L31) — chỉ áp dụng cho `AndroidTtsVoice`.
- `SpeechController` ([SpeechController.kt:32](../../../app/src/main/java/com/pipo/robot/voice/SpeechController.kt#L32), `speak` [**:57**](../../../app/src/main/java/com/pipo/robot/voice/SpeechController.kt#L57)) lo audio focus + watchdog, nên Pipo nói đè được nhưng nhường khi có media.

Rào tai nghe: `VoiceTrigger` ([VoiceTrigger.kt:9](../../../app/src/main/java/com/pipo/robot/voice/VoiceTrigger.kt#L9)) khớp regex "Pipo …" — hàm `isInvocation`/`command` **không có chỗ gọi production nào** (chỉ test + [lock/PipoLock.kt:59-60](../../../app/src/main/java/com/pipo/robot/lock/PipoLock.kt#L59-L60) dùng lại hằng `PIPO`).

## Tiết kiệm pin/nhiệt

`VoicePolicy.blocked` ([VoicePolicy.kt:44](../../../app/src/main/java/com/pipo/robot/voice/VoicePolicy.kt#L44)) trả một trong `BlockReason { OFF, NO_MIC, SCREEN_OFF, LOCKED, PIPO_OPEN, CALL }` ([**:4**](../../../app/src/main/java/com/pipo/robot/voice/VoicePolicy.kt#L4)); `gapAfterSession` [**:62**](../../../app/src/main/java/com/pipo/robot/voice/VoicePolicy.kt#L62) và `gapFor` [**:69**](../../../app/src/main/java/com/pipo/robot/voice/VoicePolicy.kt#L69) nới khoảng nghỉ khi nhận dạng trượt nhiều lần liên tiếp; `busyGap` [**:37**](../../../app/src/main/java/com/pipo/robot/voice/VoicePolicy.kt#L37) lùi phiên kế tiếp. Nhịp mic được đọc ở [PipoVoiceService.kt:64,142,157,160,162](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L142).

## Bàn giao an toàn cho MainActivity

`handoffToken` là UUID sinh mỗi tiến trình ([PipoVoiceListener.kt:42](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceListener.kt#L42)); service đóng dấu vào Intent ([PipoVoiceService.kt:203](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L203)) với khoá `EXTRA_VOICE_COMMAND`/`EXTRA_VOICE_TOKEN` ([**:290-292**](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L290-L292)); `MainActivity` so khớp trước khi chạy lệnh ([MainActivity.kt:54-55](../../../app/src/main/java/com/pipo/robot/MainActivity.kt#L54-L55)). **Giữ nguyên cơ chế này nếu thêm đường vào cho AI offline.**

## Lệnh đặc thù

Test thuần, không cần thiết bị: [WakeModelTest.kt](../../../app/src/test/java/com/pipo/robot/voice/WakeModelTest.kt), [WakeCommandsTest.kt](../../../app/src/test/java/com/pipo/robot/voice/WakeCommandsTest.kt), [VoicePolicyTest.kt](../../../app/src/test/java/com/pipo/robot/voice/VoicePolicyTest.kt), [CallAssemblerTest.kt](../../../app/src/test/java/com/pipo/robot/voice/CallAssemblerTest.kt), [ToddlerVoiceTest.kt](../../../app/src/test/java/com/pipo/robot/voice/ToddlerVoiceTest.kt). Đường mic đầu-cuối chỉ test được trên máy thật — dùng `DebugSayReceiver` ([app-entry.md](app-entry.md)).
