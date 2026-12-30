# Tầng AI (seam ChatBrain)

Chứa hợp đồng lõi `ChatBrain` (4 file gốc của Pipo) cùng lớp adapter offline `com.pipo.robot.ai.offline/` (4 file mới của fork) nối `:app` với module [`:offline-ai`](offline-ai.md).

## File chính — seam gốc

- [ChatBrain.kt:42-44](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L42-L44) — `interface ChatBrain { suspend fun reply(userText: String, ctx: BrainContext): String? }`. Trả `null` = "không trả lời được", engine giữ lời offline.
- [ChatBrain.kt:22-36](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L22-L36) — `BrainContext`: mood, tính cách, tên user, hoạt động, `memories`, `localReply`, `history: List<Turn>`, `world`, `texting`.
- [ChatBrain.kt:46-92](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L46-L92) — `NoBrain`, `PipoPrompt` (`system`, `clean`, `guard`).
- [ChatBrain.kt:96-228](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L96-L228) — `post()` HTTP cooldown, `FallbackBrain` ([**:169-179**](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L169-L179)), `Research.ask` ([**:185-210**](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L185-L210)), `Brains.fromBuild()` ([**:212-228**](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L212-L228)).
- [AiEndpoints.kt:13-35](../../../app/src/main/java/com/pipo/robot/ai/AiEndpoints.kt#L13-L35) — proxy vs gọi thẳng; `installId` ngẫu nhiên lưu SharedPreferences `"pipo_install"`.
- [Vision.kt:26-102](../../../app/src/main/java/com/pipo/robot/ai/Vision.kt#L26-L102) — "Pipo, look!" online, trả `Sight(line, tags, summary)`.

## File chính — adapter offline (`ai/offline/`)

- [OfflineChatBrain.kt:118-273](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineChatBrain.kt#L118-L273) — `OfflineChatBrain` gọi `LiteRtLmEngine.generate` (prompt song ngữ EN/VI & chế độ `ENGLISH_TUTOR` ở [**:41**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineChatBrain.kt#L41), lọc `<think>` ở [**:98-115**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineChatBrain.kt#L98-L115), đi qua `PipoPrompt.guard()`), `OfflineWithOnlineFallbackBrain` ([**:188**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineChatBrain.kt#L188)), và `OfflineAiHook` ([**:206**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineChatBrain.kt#L206)) cung cấp điểm nối tối thiểu cho `HomeViewModel` (đồng thời kích hoạt `AppUpdater.checkInBackgroundIfDue` và giải phóng `SherpaVietnameseTtsEngine` ở [**:268-271**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineChatBrain.kt#L268-L271)).
- [OfflineVisionBrain.kt:14-81](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVisionBrain.kt#L14-L81) — adapter xem ảnh offline cho "Pipo, look!", ưu tiên JSON `Vision.parse` rồi fallback về văn bản thuần an toàn.
- [OfflineVoiceHook.kt:33-241](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVoiceHook.kt#L33-L241) — điều phối giọng Việt/Anh cho Android TTS (`hasVietnameseVoiceAvailable` [**:74**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVoiceHook.kt#L74), `prepareVoiceFor` [**:81**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVoiceHook.kt#L81)), chạy Neural offline qua `SherpaVietnameseTtsEngine` (`shouldUseNeuralVietnamese` [**:78**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVoiceHook.kt#L78), `synthesizeAndPlayNeural` [**:153**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVoiceHook.kt#L153) truyền `speakerId`/`isMaleVoice`/`viSpeechPace` và phát bằng `PcmAudioPlayer` [**:231**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVoiceHook.kt#L231), `watchdogMs` [**:210**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVoiceHook.kt#L210), `stopNeural` [**:213**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVoiceHook.kt#L213)) kèm fallback về Android TTS, và cấu hình ngôn ngữ cho `RecognizerIntent` ([**:68**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVoiceHook.kt#L68)).
- [VietnameseActionBridge.kt:7-102](../../../app/src/main/java/com/pipo/robot/ai/offline/VietnameseActionBridge.kt#L7-L102) — chuẩn hoá các câu hành động tiếng Việt (có/không dấu) sang trigger của `LocalBrain`/`PhoneCommands` mà không chặn câu hỏi kiến thức.

## Bất biến phải giữ

1. **AI không viết state.** `ChatBrain` chỉ trả `String?` ([ChatBrain.kt:38-41](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L38-L41)).
2. **Luôn có đường fallback.** Offline fail → online (nếu bật) → lời thoại offline sẵn có của engine.
3. **`guard()` là chốt kiểm duyệt.** Cả não online lẫn `OfflineChatBrain` đều qua `PipoPrompt.guard()` (thêm regex tiếng Việt ở `OfflineChatBrain.kt:107-115`).

## Điểm nối thật trong app

- [HomeViewModel.kt:435](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L435) — `OfflineAiHook.resolveBrain(getApplication(), settings.onlineAi, brain)`.
- [HomeViewModel.kt:565](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L565) — `OfflineAiHook.release()` khi dọn dẹp.
- [HomeViewModel.kt:3347](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3347) & [**:3359-3365**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3359-L3365) — chat trực tiếp có streaming token vào bong bóng thoại (timeout offline 60 s, online 14 s).
- [HomeViewModel.kt:3403](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3403) & [**:3414**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3414) — nhánh nhắn tin khi Pipo đi vắng.
- [HomeViewModel.kt:3434](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3434) — `brainContext()` dựng `world` + `memories` từ state thật.
- [HomeViewModel.kt:3535](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3535) — `Research.ask`; [**:3701-3702**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3701-L3702) — `OfflineAiHook.look` (ưu tiên Vision offline rồi fallback `Vision.look`).
- [Screens.kt:658](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L658) — `OfflineAiSettingsSection()`; [**:661**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L661) — toggle `onlineAi`.

## Quy ước riêng

- Key provider **không bao giờ** biên dịch vào APK ([app/build.gradle.kts:30-32](../../../app/build.gradle.kts#L30-L32)); ảnh không lưu và cấm nhận diện người ([Vision.kt:21-25](../../../app/src/main/java/com/pipo/robot/ai/Vision.kt#L21-L25)).
- Unit test offline adapters: `app/src/test/java/com/pipo/robot/ai/offline/` (`OfflineChatBrainTest`, `VietnameseActionBridgeTest`, `OfflineVoiceHookTest`); instrumentation test trên máy thật: [VietnameseVoiceOnDeviceTest.kt](../../../app/src/androidTest/java/com/pipo/robot/ai/offline/VietnameseVoiceOnDeviceTest.kt).
