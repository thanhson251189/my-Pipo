# Tầng AI (seam ChatBrain)

Chứa hợp đồng lõi `ChatBrain` (4 file gốc của Pipo) cùng lớp adapter offline `com.pipo.robot.ai.offline/` (5 file mới của fork) nối `:app` với module [`:offline-ai`](offline-ai.md).

## File chính — seam gốc

- [ChatBrain.kt:42-44](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L42-L44) — `interface ChatBrain { suspend fun reply(userText: String, ctx: BrainContext): String? }`. Trả `null` = "không trả lời được", engine giữ lời offline.
- [ChatBrain.kt:22-36](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L22-L36) — `BrainContext`: mood, tính cách, tên user, hoạt động, `memories`, `localReply`, `history: List<Turn>`, `world`, `texting`.
- [ChatBrain.kt:46-92](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L46-L92) — `NoBrain`, `PipoPrompt` (`system`, `clean`, `guard`).
- [ChatBrain.kt:96-228](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L96-L228) — `post()` HTTP cooldown, `FallbackBrain` ([**:169-179**](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L169-L179)), `Research.ask` ([**:185-210**](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L185-L210)), `Brains.fromBuild()` ([**:212-228**](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L212-L228)).
- [AiEndpoints.kt:13-35](../../../app/src/main/java/com/pipo/robot/ai/AiEndpoints.kt#L13-L35) — proxy vs gọi thẳng; `installId` ngẫu nhiên lưu SharedPreferences `"pipo_install"`.
- [Vision.kt:26-102](../../../app/src/main/java/com/pipo/robot/ai/Vision.kt#L26-L102) — "Pipo, look!" online, trả `Sight(line, tags, summary)`.

## File chính — adapter offline (`ai/offline/`)

- [OfflineChatBrain.kt:179-357](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineChatBrain.kt#L179-L357) — `OfflineChatBrain` gọi `LiteRtLmEngine.generate` (prompt song ngữ EN/VI, `ENGLISH_TUTOR`, `kidFriendlyVoice`, gỡ markdown giữ nguyên từ vựng qua `stripMarkdownFormatting` ở [**:48**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineChatBrain.kt#L48), kiểm duyệt câu stream `isSafeStreamedSentence`, qua `PipoPrompt.guard()`), `OfflineWithOnlineFallbackBrain`, và `OfflineAiHook` ([**:281**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineChatBrain.kt#L281), bổ sung `canLookOffline` [**:329**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineChatBrain.kt#L329), kích hoạt `AppUpdater.checkInBackgroundIfDue`, warm-up `SherpaVietnameseTtsEngine` & `SherpaOfflineSttEngine`, giải phóng cả `TwoWayVoiceController`).
- [OfflineVisionBrain.kt:14-81](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVisionBrain.kt#L14-L81) — adapter xem ảnh offline cho "Pipo, look!", ưu tiên JSON `Vision.parse` rồi fallback về văn bản thuần an toàn.
- [OfflineVoiceHook.kt:50-554](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVoiceHook.kt#L50-L554) — điều phối giọng Việt/Anh cho Android TTS, chọn giọng Anh khớp giới tính giọng Việt ở `pickEnglishVoice` ([**:83**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVoiceHook.kt#L83)), tách đoạn song ngữ `splitBilingualSpeech` ([**:116**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVoiceHook.kt#L116)), chính sách thử lại `SpeechRecognizer` ở `decideSpeechRetry` ([**:122**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVoiceHook.kt#L122)), chuyển nhanh ngôn ngữ micro bất đồng bộ `cycleVoiceInputLanguage` ([**:148**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVoiceHook.kt#L148)), tổng hợp & phát PCM ghép `playStitchedPcm` ([**:363**](../../../app/src/main/java/com/pipo/robot/ai/offline/OfflineVoiceHook.kt#L363)), chạy Neural offline streaming kèm `intermediate` + `onStart` và cầu nối hội thoại 2 chiều offline.
- [TwoWayVoiceBar.kt:46-192](../../../app/src/main/java/com/pipo/robot/ai/offline/TwoWayVoiceBar.kt#L46-L192) — thanh hội thoại giọng nói 2 chiều thân thiện trẻ em (sóng âm, chấm màu trạng thái, chữ trạng thái 1 dòng kèm ellipsis, nút đổi nhanh `Auto`/`VN`/`EN`, nút **Ngắt lời** và **Dừng**).
- [VietnameseActionBridge.kt:7-102](../../../app/src/main/java/com/pipo/robot/ai/offline/VietnameseActionBridge.kt#L7-L102) — chuẩn hoá các câu hành động tiếng Việt (có/không dấu) sang trigger của `LocalBrain`/`PhoneCommands` mà không chặn câu hỏi kiến thức.

## Bất biến phải giữ

1. **AI không viết state.** `ChatBrain` chỉ trả `String?` ([ChatBrain.kt:38-41](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L38-L41)).
2. **Luôn có đường fallback.** Offline fail → online (nếu bật) → lời thoại offline sẵn có của engine.
3. **`guard()` là chốt kiểm duyệt.** Cả não online lẫn `OfflineChatBrain` đều qua `PipoPrompt.guard()` (thêm regex tiếng Việt ở `OfflineChatBrain.kt:107-115`).

## Điểm nối thật trong app

- [HomeViewModel.kt:440](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L440) — `OfflineAiHook.resolveBrain(getApplication(), settings.onlineAi, brain)`.
- [HomeViewModel.kt:571](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L571) — `OfflineAiHook.release()` khi dọn dẹp.
- [HomeViewModel.kt:3382](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3382) & [**:3394-3409**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3394-L3409) — chat trực tiếp có streaming token vào bong bóng thoại (timeout offline 60 s, online 14 s).
- [HomeViewModel.kt:3474](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3474) & [**:3485**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3485) — nhánh nhắn tin khi Pipo đi vắng.
- [HomeViewModel.kt:3505](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3505) — `brainContext()` dựng `world` + `memories` từ state thật.
- [HomeViewModel.kt:3606](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3606) — `Research.ask`; [**:3732**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3732) — `askToLook` (hỗ trợ Vision offline khi tắt mạng); [**:3776-3777**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3776-L3777) — `OfflineAiHook.look` (ưu tiên Vision offline rồi fallback `Vision.look`).
- [Screens.kt:658](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L658) — `OfflineAiSettingsSection()`; [**:661**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L661) — toggle `onlineAi`.

## Quy ước riêng

- Key provider **không bao giờ** biên dịch vào APK ([app/build.gradle.kts:30-32](../../../app/build.gradle.kts#L30-L32)); ảnh không lưu và cấm nhận diện người ([Vision.kt:21-25](../../../app/src/main/java/com/pipo/robot/ai/Vision.kt#L21-L25)).
- Unit test offline adapters: `app/src/test/java/com/pipo/robot/ai/offline/` (`OfflineChatBrainTest`, `VietnameseActionBridgeTest`, `OfflineVoiceHookTest`); instrumentation test trên máy thật: [VietnameseVoiceOnDeviceTest.kt](../../../app/src/androidTest/java/com/pipo/robot/ai/offline/VietnameseVoiceOnDeviceTest.kt), [TwoWayVoiceOnDeviceTest.kt](../../../app/src/androidTest/java/com/pipo/robot/ai/offline/TwoWayVoiceOnDeviceTest.kt).
