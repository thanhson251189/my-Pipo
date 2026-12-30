# Tầng AI (seam ChatBrain)

Chỗ nối duy nhất để thêm bộ xử lý AI offline. 4 file, ~365 dòng, và nó **cố ý bị nhỏ**: AI chỉ được quyền nói, không được quyền quyết.

## File chính

- [ChatBrain.kt:42-44](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L42-L44) — `interface ChatBrain { suspend fun reply(userText: String, ctx: BrainContext): String? }`. Trả `null` = "không trả lời được", engine giữ lời offline.
- [ChatBrain.kt:22-36](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L22-L36) — `BrainContext`: mood, tính cách, tên user, hoạt động, `memories`, `localReply` (câu engine đã chốt), `history: List<Turn>`, `world` (sự thật về thế giới lúc này), `texting`.
- [ChatBrain.kt:46-48](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L46-L48) — `NoBrain`: luôn trả `null`, là giá trị mặc định và là trạng thái "tắt AI".
- [ChatBrain.kt:51-92](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L51-L92) — `PipoPrompt`: `system(ctx)` dựng system prompt, `clean()` gộp star-direction/emoji và cắt 400 ký tự, `guard()` từ chối câu trả lời hỏng.
- [ChatBrain.kt:96-120](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L96-L120) — `coolUntil` + `post()`: HTTP POST `HttpURLConnection`, cooldown theo tag khi gặp 429 (60 s) hoặc ≥500 (15 s).
- [ChatBrain.kt:212-228](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L212-L228) — `Brains.fromBuild()` chọn não theo BuildConfig.
- [AiEndpoints.kt:13-35](../../../app/src/main/java/com/pipo/robot/ai/AiEndpoints.kt#L13-L35) — proxy vs gọi thẳng.
- [Vision.kt:26-102](../../../app/src/main/java/com/pipo/robot/ai/Vision.kt#L26-L102) — "Pipo, look!": một tấm ảnh, model thị giác, trả `Sight(line, tags, summary)`.

## Bất biến phải giữ

1. **AI không viết state.** `ChatBrain` chỉ nhận context và trả `String?`. Header nói thẳng: "The AI only voices Pipo. It never decides his state or actions" ([ChatBrain.kt:38-41](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L38-L41)).
2. **Luôn có đường fallback.** `FallbackBrain` thử tuần tự, não đầu tiên trả khác `null` thắng ([ChatBrain.kt:169-179](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L169-L179)). Nếu tất cả fail, caller dùng lại `res.text` của engine.
3. **`guard()` là chốt kiểm duyệt.** Loại câu nghe như trợ lý (`assistanty`, [**:78**](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L78)) và câu bịa ký ức khi `ctx.memories` rỗng (`claimsMemory`, [**:79**](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L79)) — trả `null` để engine dùng lời offline ([**:86-91**](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L86-L91)). Có test riêng: [GuardTest.kt:10-43](../../../app/src/test/java/com/pipo/robot/ai/GuardTest.kt#L10-L43). Model offline mới **phải** đi qua `guard()` hoặc `clean()`.

## Chỗ nó được gọi (điểm nối thật)

Toàn bộ app chỉ đụng tầng này ở 2 file:

- [HomeViewModel.kt:265](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L265) — `private var brain: ChatBrain = NoBrain`.
- [HomeViewModel.kt:435](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L435) — bật/tắt theo cài đặt: `brain = if (settings.onlineAi) (brain.takeIf { it !== NoBrain } ?: Brains.fromBuild()) else NoBrain`. Cờ `onlineAi` định nghĩa ở [Models.kt:290](../../../app/src/main/java/com/pipo/robot/data/Models.kt#L290), toggle ở [Screens.kt:660](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L660).
- [HomeViewModel.kt:3357-3383](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3357-L3383) — luồng chat: `LocalBrain.respond` trước, rồi `b.reply` trong `withTimeoutOrNull(14_000)`; 3 nhánh fallback ở [**:3365-3370**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3365-L3370).
- [HomeViewModel.kt:3398-3408](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3398-L3408) — bản nhắn tin khi Pipo đang ra ngoài (timeout 12 s).
- [HomeViewModel.kt:3422-3447](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3422-L3447) — `brainContext()`: dựng `world` + `memories` từ state thật qua `repo.read`.
- Ngoài ra `Research.ask` ([ChatBrain.kt:185-210](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L185-L210)) gọi ở [HomeViewModel.kt:3523](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3523) cho lệnh "find out", và `Vision.look` ở [HomeViewModel.kt:3689](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3689) cho "look".

## Quy ước riêng

- Key provider **không bao giờ** được biên dịch vào APK: `GEMINI_API_KEY`/`GROQ_API_KEY` là `BuildConfig` rỗng có chủ đích ([app/build.gradle.kts:30-32](../../../app/build.gradle.kts#L30-L32)); bản store đi qua proxy riêng (`server/`) qua `PIPO_PROXY_URL` ([AiEndpoints.kt:25-34](../../../app/src/main/java/com/pipo/robot/ai/AiEndpoints.kt#L25-L34)).
- `AiEndpoints.init` sinh `installId` UUID ngẫu nhiên lưu SharedPreferences `"pipo_install"` để proxy rate-limit theo máy, không gắn với danh tính người dùng ([AiEndpoints.kt:20-23](../../../app/src/main/java/com/pipo/robot/ai/AiEndpoints.kt#L20-L23)).
- Prompt ép trả lời 1–3 câu, không emoji, không markdown; `Vision` ép JSON `{line, summary, tags}` và chỉ nhận tag nằm trong `vocabulary` ([Vision.kt:30-31](../../../app/src/main/java/com/pipo/robot/ai/Vision.kt#L30-L31), [**:86**](../../../app/src/main/java/com/pipo/robot/ai/Vision.kt#L86)).
- Ảnh không lưu, gửi một lần; cấm nhận diện người ([Vision.kt:21-25](../../../app/src/main/java/com/pipo/robot/ai/Vision.kt#L21-L25), [**:36**](../../../app/src/main/java/com/pipo/robot/ai/Vision.kt#L36)).

## Thêm não offline (theo AGENTS.md)

`BrainContext` đã đủ ngữ cảnh cho một model cục bộ — nó không chứa gì cần mạng. Hướng ít đụng code gốc nhất: tạo `class OfflineBrain : ChatBrain` trong module/package riêng, rồi chèn nó vào `FallbackBrain` ngay **trước** `NoBrain` trong `Brains.fromBuild()` — chữ ký interface không đổi nên `HomeViewModel` không phải sửa. Cần nhớ: model offline phải tự lo timeout (caller đang chặn ở 14 s), và vẫn phải đi qua `PipoPrompt.guard()`. Nếu buộc sửa [ChatBrain.kt:217-225](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L217-L225), đánh dấu dòng thêm bằng `// my-Pipo:`.
