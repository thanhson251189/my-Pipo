# Điểm vào ứng dụng

Chỉ có một `Application` và một `ComponentActivity`. Mọi thứ khác của app được khởi động từ đây hoặc được màn hình tự gọi.

## File chính

- [PipoApp.kt:11-34](../../../app/src/main/java/com/pipo/robot/PipoApp.kt#L11-L34) — `class PipoApp : Application()`. `onCreate` làm đúng 4 việc: `DebugFlags.load` ([**:14**](../../../app/src/main/java/com/pipo/robot/PipoApp.kt#L14)), `AiEndpoints.init` ([**:15**](../../../app/src/main/java/com/pipo/robot/PipoApp.kt#L15)), `Notifier.createChannel` ([**:16**](../../../app/src/main/java/com/pipo/robot/PipoApp.kt#L16)), `PipoWorker.schedule` ([**:17**](../../../app/src/main/java/com/pipo/robot/PipoApp.kt#L17)).
- [PipoApp.kt:18-27](../../../app/src/main/java/com/pipo/robot/PipoApp.kt#L18-L27) — observer trên `ProcessLifecycleOwner`: `ON_START` đặt `foreground = true` và gọi `PipoVoiceListener.resume`; `ON_STOP` đặt `foreground = false` rồi `PipoRepository.get(this).saveNow()` — tức rời foreground là flush record ngay, không chờ debounce 1.5 s.
- [PipoApp.kt:30-33](../../../app/src/main/java/com/pipo/robot/PipoApp.kt#L30-L33) — `@Volatile var foreground`: cờ toàn cục, "Pipo không bao giờ notification khi bạn đang nhìn anh ta".
- [MainActivity.kt:28-59](../../../app/src/main/java/com/pipo/robot/MainActivity.kt#L28-L59) — Activity duy nhất, `exported="true"` vì có LAUNCHER.
- [MainActivity.kt:61-79](../../../app/src/main/java/com/pipo/robot/MainActivity.kt#L61-L79) — `PipoRoot`: bảng điều hướng theo chuỗi.
- [DebugFlags.kt:18-31](../../../app/src/main/java/com/pipo/robot/DebugFlags.kt#L18-L31) — cờ debug đọc từ file.

## Điều hướng

`screen` là một `String` trong `rememberSaveable` ([MainActivity.kt:64](../../../app/src/main/java/com/pipo/robot/MainActivity.kt#L64)), không có Navigation library:

| Giá trị `screen` | Màn hình |
| --- | --- |
| `"home"` (mặc định) | `HomeScreen` — [MainActivity.kt:70](../../../app/src/main/java/com/pipo/robot/MainActivity.kt#L70) |
| `journal` / `collection` / `map` / `nib` / `settings` | [MainActivity.kt:71-75](../../../app/src/main/java/com/pipo/robot/MainActivity.kt#L71-L75) |
| `"game:<id>"` | `GameHost(<id>)` — [MainActivity.kt:76](../../../app/src/main/java/com/pipo/robot/MainActivity.kt#L76) |

Nhấn notification luôn kéo bạn về phòng: [MainActivity.kt:67](../../../app/src/main/java/com/pipo/robot/MainActivity.kt#L67).

## Ranh giới an toàn ở cổng vào

`launchInfo()` ([MainActivity.kt:44-58](../../../app/src/main/java/com/pipo/robot/MainActivity.kt#L44-L58)) là **chỗ duy nhất** chấp nhận input từ ngoài app, và nó chặn hai loại:

- Action notification chỉ được nhận `"open" | "see" | "play"` ([**:49**](../../../app/src/main/java/com/pipo/robot/MainActivity.kt#L49)); còn lại bỏ.
- Câu lệnh giọng nói chỉ được nhận nếu `EXTRA_VOICE_TOKEN` khớp `PipoVoiceListener.handoffToken` — UUID sinh mỗi tiến trình — và cắt 200 ký tự ([**:54-55**](../../../app/src/main/java/com/pipo/robot/MainActivity.kt#L54-L55)). Không khớp nghĩa là app khác đang cố bảo Pipo chạy lệnh điện thoại → ignoring.

Vì vậy: **mọi hook mới cho AI offline phải đi qua `HomeViewModel`, không tự thêm nhánh vào `launchInfo`** — đó là chốt bảo mật của app `exported`.

## Debug flags và source set debug

`DebugFlags` chỉ nạp khi `BuildConfig.DEBUG` ([DebugFlags.kt:22](../../../app/src/main/java/com/pipo/robot/DebugFlags.kt#L22)); release luôn rỗng. File đọc là `debug_flags` trong external files dir, format `key=v1,v2` ([**:23-27**](../../../app/src/main/java/com/pipo/robot/DebugFlags.kt#L23-L27)). Ba khoá: `skip` (bỏ lớp vẽ để đo giá tiền render), `nobrain` (giả Gemini/Groq chết để test fallback — dùng ở [ChatBrain.kt:219](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L219)), `notifshell` (coi notification do ADB gửi là của app này).

Source set `debug/` có 3 `BroadcastReceiver` để test trên máy thật không cần người:

- [DebugSayReceiver.kt:17](../../../app/src/debug/java/com/pipo/robot/DebugSayReceiver.kt#L17) — TTS đọc một câu qua loa điện thoại để test chuỗi loa → mic → nhận dạng.
- `DebugEarsReceiver.kt`, `DebugWorkerReceiver.kt` — chạy thử tai nghe và worker (`DebugWorkerReceiver.kt:25` gọi thẳng `PipoRepository`).

## Lệnh đặc thù

Push cờ debug lên thiết bị rồi bật lại app ([DebugFlags.kt:10-11](../../../app/src/main/java/com/pipo/robot/DebugFlags.kt#L10-L11)):

```bash
echo "nobrain=gemini" > flags
adb push flags /sdcard/Android/data/com.pipo.robot/files/debug_flags
```
