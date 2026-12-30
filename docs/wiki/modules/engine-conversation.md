# Engine — hội thoại và lời thoại offline

Bộ não thật của Pipo khi nói chuyện: luật rẽ nhánh cho chat, kho câu thoại, và lớp neo sự thật. Đây là thứ mà `ChatBrain` chỉ được phép **viết lại câu chữ**, không được phép thay thế.

## File chính

- [Conversation.kt:49](../../../app/src/main/java/com/pipo/robot/engine/Conversation.kt#L49) `object LocalBrain` — comment đầu [**:48**](../../../app/src/main/java/com/pipo/robot/engine/Conversation.kt#L48): *"Rule-based conversation. Always runs (it owns the state effects); AI may only rephrase."*
- [Conversation.kt:54](../../../app/src/main/java/com/pipo/robot/engine/Conversation.kt#L54) `respond(st, raw, now, rng, awaitingName): ChatResult` — hàm vào duy nhất của chat, gọi từ [HomeViewModel.kt:3346](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3346) và [**:3391**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3391).
- [Conversation.kt:15-34](../../../app/src/main/java/com/pipo/robot/engine/Conversation.kt#L15-L34) `enum ChatAction` — 21 hành động Pipo có thể làm từ chat (`DANCE`, `SLEEP`, `PHONE`, `LOCK_PHONE`, `BUILD_THIS`, `MOVIE`, `TEXT`…).
- [Conversation.kt:36-46](../../../app/src/main/java/com/pipo/robot/engine/Conversation.kt#L36-L46) `data class ChatResult` — hai cờ quyết định số phận câu trả lời AI: `locked` (không được sửa câu chữ) và `unmatched` (luật không khớp → AI **phải** trả lời thật).
- [Conversation.kt:423](../../../app/src/main/java/com/pipo/robot/engine/Conversation.kt#L423) `MemoryLookup`; [**:442**](../../../app/src/main/java/com/pipo/robot/engine/Conversation.kt#L442) `NotificationPolicy` với `decide` ở [**:459**](../../../app/src/main/java/com/pipo/robot/engine/Conversation.kt#L459).
- [Dialogue.kt:16](../../../app/src/main/java/com/pipo/robot/engine/Dialogue.kt#L16) `object Dialogue` — mọi kho lời thoại offline; [**:19**](../../../app/src/main/java/com/pipo/robot/engine/Dialogue.kt#L19) `pick(pool, rng)`.
- [Grounding.kt:17](../../../app/src/main/java/com/pipo/robot/engine/Grounding.kt#L17) `object Grounding` — [**:85**](../../../app/src/main/java/com/pipo/robot/engine/Grounding.kt#L85) `facts`, [**:117**](../../../app/src/main/java/com/pipo/robot/engine/Grounding.kt#L117) `memoriesFor`.
- [Vocabulary.kt](../../../app/src/main/java/com/pipo/robot/engine/Vocabulary.kt#L7-L39) — từ vựng hình ảnh/lời: `AnimState` [**:7**](../../../app/src/main/java/com/pipo/robot/engine/Vocabulary.kt#L7), `Expr` [**:22**](../../../app/src/main/java/com/pipo/robot/engine/Vocabulary.kt#L22), `EmoteKind` [**:28**](../../../app/src/main/java/com/pipo/robot/engine/Vocabulary.kt#L28), `Sfx` [**:31**](../../../app/src/main/java/com/pipo/robot/engine/Vocabulary.kt#L31), `Vocab` [**:39**](../../../app/src/main/java/com/pipo/robot/engine/Vocabulary.kt#L39), `SpeechStyle` [**:133**](../../../app/src/main/java/com/pipo/robot/engine/Vocabulary.kt#L133).

## Nguyên tắc thiết kế

`LocalBrain.respond` **luôn chạy trước**, vì nó là chỗ state bị biến đổi thật: [Conversation.kt:59-62](../../../app/src/main/java/com/pipo/robot/engine/Conversation.kt#L59-L62) tăng `interactions`, cộng `relationship`, giảm `loneliness`/`boredom` qua `MoodEngine.bump`. Nếu bỏ qua nó để AI trả lời thẳng, Pipo mất hiệu ứng tâm lý của cuộc trò chuyện.

Phân loại `unmatched` là mắt xích quan trọng nhất với AI: khi không luật nào khớp, `res.text` chỉ là câu phỏng theo tính cách, nên [ChatBrain.kt:68-69](../../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L68-L69) nhắc model rằng đó chỉ là đoán, và [HomeViewModel.kt:3362](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3362) truyền `localReply = ""` khi `unmatched` để không neo AI vào câu đoán sai.

## Khi AI fail thì nói gì

Ba nhánh fallback đều lấy từ `Dialogue`, không hardcode trong UI:

| Tình huống | Nguồn câu |
| --- | --- |
| Não không với tới được | `Dialogue.brainUnreachable` — [Dialogue.kt:220](../../../app/src/main/java/com/pipo/robot/engine/Dialogue.kt#L220), dùng ở [HomeViewModel.kt:3367](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3367) |
| Não trả lời lạ (lần đầu) | `Dialogue.brainWeird` — [**:218**](../../../app/src/main/java/com/pipo/robot/engine/Dialogue.kt#L218), dùng ở [HomeViewModel.kt:3368](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3368) |
| Pipo ra ngoài, nhắn tin | `res.text` thẳng — [HomeViewModel.kt:3404](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3404) |

Header [Dialogue.kt:13-14](../../../app/src/main/java/com/pipo/robot/engine/Dialogue.kt#L13-L14) nêu ràng buộc: *"Everything Pipo says offline. Never assistant language."* — và `pick()` giữ `ArrayDeque` 40 câu gần nhất để không lặp ([**:19-25**](../../../app/src/main/java/com/pipo/robot/engine/Dialogue.kt#L19-L25)).

## Notification policy cùng file

`NotificationPolicy.decide` ([Conversation.kt:459](../../../app/src/main/java/com/pipo/robot/engine/Conversation.kt#L459)) nằm trong engine chứ không ở `notify/`: giờ im lặng, ≥90 phút kể từ tương tác cuối, khoảng cách tối thiểu 3/7/20 giờ theo `Frequency`, phạt ×2.5 nếu bạn lơ nhiều lần, trần 1/2/4 notification/ngày, ngưỡng quan trọng. `PipoWorker` chỉ là kẻ thực thi ([platform.md](platform.md)).

## Ranh giới

- Chỉ đọc/ghi `PipoState` được truyền vào; không import repository, không import `ai/`.
- Test rẽ nhánh chat: [ChatRoutingTest.kt:68-78](../../../app/src/test/java/com/pipo/robot/engine/ChatRoutingTest.kt#L68-L78) — dựng `BrainContext` ngay trong test engine, chứng tỏ hợp đồng này được giữ.
