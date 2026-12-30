# my-Pipo — Kiến trúc tổng quan

Pipo là ứng dụng Android: một robot nhỏ sống trong căn phòng riêng trên điện thoại, có tính cách, tâm trạng, ký ức, một thú cưng tên Nib và một thế giới vẫn chạy khi bạn không mở app — offline-first, không quảng cáo, không analytics ([README.md:56](../../README.md#L56)). Đây là bản fork của `aspire488/Pipo`; toàn bộ `app/` là code gốc chưa sửa — `grep "my-Pipo:"` trong `app/` trả 0 kết quả.

Điểm cốt lõi cần hiểu: **engine tất định là nguồn sự thật duy nhất về state**. AI chỉ được quyền *diễn đạt lại* lời thoại, không được quyết định hành động ([ChatBrain.kt:38-44](../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L38-L44), [Conversation.kt:48](../../app/src/main/java/com/pipo/robot/engine/Conversation.kt#L48)).

## Bản đồ module

| Module | Nhiệm vụ | Phụ thuộc | Chi tiết |
| --- | --- | --- | --- |
| Điểm vào ứng dụng | `PipoApp` + `MainActivity`, bảng điều hướng, cờ debug | (không) | [app-entry.md](modules/app-entry.md) |
| Tầng AI | Seam `ChatBrain`, prompt + guard, Gemini/Groq, Vision | `app-entry` | [ai.md](modules/ai.md) |
| Data | `PipoState`, file JSON đơn chiếc, migration, catalog tĩnh | `engine-core` | [data.md](modules/data.md) |
| Engine — mô phỏng | Vòng `catchUp`, tính cách, tâm trạng, chọn hoạt động | `data` | [engine-core.md](modules/engine-core.md) |
| Engine — hội thoại | `LocalBrain` theo luật, kho lời thoại offline | `data` | [engine-conversation.md](modules/engine-conversation.md) |
| Engine — đời sống | Ăn uống, kinh tế, Nib, ảnh/vẽ, app & lệnh điện thoại | `data` | [engine-life.md](modules/engine-life.md) |
| Engine — thế giới | Dạo phố, thời tiết, lễ hội, mô phỏng mini-game | `data` | [engine-world.md](modules/engine-world.md) |
| Voice | Wake word Vosk offline, chính sách mic, TTS + tiếng bíp | `engine-*`, `data` | [voice.md](modules/voice.md) |
| Platform | Worker notification, device admin, API điện thoại thật | `engine-*`, `data` | [platform.md](modules/platform.md) |
| UI — Home | `HomeViewModel` (4045 dòng) + `HomeScreen` | gần như tất cả | [ui-home.md](modules/ui-home.md) |
| UI — Render | `PipoRig` + các hàm `DrawScope` | `data`, `engine-*` | [ui-render.md](modules/ui-render.md) |
| UI — Màn hình & game | Journal/Settings/Map, khung game, `GameHost` | `data`, `engine-world`, `ui-render` | [ui-screens-games.md](modules/ui-screens-games.md) |
| Sân khấu 3D | WebView Three.js / Unity as a Library | `ui-home`, `ui-render` | [stage-3d.md](modules/stage-3d.md) |

## Luồng chính

```mermaid
graph LR
    SVC["Voice service"] --> VM["HomeViewModel"]
    WORKER["PipoWorker"] --> SIM["Simulator.catchUp"]
    VM --> SIM
    SIM --> ENG["Engine (state)"]
    ENG --> REPO["PipoRepository"]
    REPO --> DATA["PipoState JSON"]
    VM --> BRAIN["ChatBrain (AI)"]
    BRAIN -->|rephrase| VM
    VM --> RIG["PipoRig"] --> CANVAS["Compose Canvas"]
    VM --> STAGE["Stage3D / Unity"]
```

Người dùng gõ/nói → `HomeViewModel.sendChat` ([HomeViewModel.kt:3333](../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3333)) gọi `LocalBrain.respond` trước để lấy câu trả lời offline **và** hiệu ứng state ([HomeViewModel.kt:3346](../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3346)); chỉ khi não online bật và `res.locked == false` thì `brain.reply` mới được chạy và thay câu chữ ([HomeViewModel.kt:3357-3383](../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3357-L3383)). State tiến bằng `Simulator.catchUp` bước 40 phút, gọi từ VM khi resume ([HomeViewModel.kt:445](../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L445)) và từ worker hàng giờ ([PipoWorker.kt:51](../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L51)).

## Chiều phụ thuộc (đã kiểm chứng bằng grep)

- `engine/` → `ui/` và `ai/`: **0 import**; → `data/`: 173 dòng import. Engine không bao giờ chạm `PipoRepository` — nó nhận thẳng `PipoState` (ví dụ [BehaviorEngine.kt:289](../../app/src/main/java/com/pipo/robot/engine/BehaviorEngine.kt#L289)).
- `ui/` → `engine/`: 124 import, → `data/`: 71. `ai/`: 6.
- Vòng thật duy nhất: [PipoRepository.kt:4-5](../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L4-L5) import `engine.DAY`/`engine.Personality` nên `data ↔ engine-core` hai chiều.
- `voice/`, `notify/`, `lock/`, `phone/` không import `ui/` hay `ai/`; nhưng `voice ↔ lock` và `phone → notify` chéo nhau (xem [platform.md](modules/platform.md)).

## Điểm vào và lệnh

- Khởi tạo app: [PipoApp.kt:12-28](../../app/src/main/java/com/pipo/robot/PipoApp.kt#L12-L28) — nạp debug flags, `AiEndpoints.init`, tạo kênh notification, schedule worker, theo dõi foreground.
- Activity duy nhất: [MainActivity.kt:28](../../app/src/main/java/com/pipo/robot/MainActivity.kt#L28); bảng màn hình ở [MainActivity.kt:69-78](../../app/src/main/java/com/pipo/robot/MainActivity.kt#L69-L78).
- Test: `./gradlew testDebugUnitTest` (38 file test, tập trung ở `engine/` — 23 file) — [README.md:286](../../README.md#L286), CI [.github/workflows/build-apk.yml:31](../../.github/workflows/build-apk.yml#L31).
- Build debug: `./gradlew assembleDebug` — [README.md:287](../../README.md#L287), CI [:28](../../.github/workflows/build-apk.yml#L28). Java 17 ([app/build.gradle.kts:77-79](../../app/build.gradle.kts#L77-L79)).
- Build release **từ chối chạy** nếu thiếu `keystore.properties`, trừ khi xin rõ `-Ppipo.unsignedRelease=true` cho F-Droid ([app/build.gradle.kts:94-104](../../app/build.gradle.kts#L94-L104)).

## Ngoài phạm vi `app/`

Theo [AGENTS.md](../../AGENTS.md), fork chỉ làm việc trong `app/` và module AI offline mới. Các thư mục sau của repo gốc không liên quan tới bộ xử lý:

| Thư mục | Nội dung |
| --- | --- |
| `server/` | Worker Cloudflare giữ API key Gemini/Groq thay cho APK |
| `web/` | Bản Three.js chạy trình duyệt của thế giới Pipo ([web/index.html:7](../../web/index.html#L7)) |
| `unity/` | Project Unity xuất `:unityLibrary` tuỳ chọn ([settings.gradle.kts:21-23](../../settings.gradle.kts#L21-L23)) |
| `tools/` | `stage-preview`: chạy `assets/stage/` trên trình duyệt desktop |
| `art/` | Model Blender nguồn cho `assets/stage/` |
| `launch/`, `launch_tracker/`, `simulation_1000/`, `simulation_25k_5yr/` | Tài liệu launch, tracker Python, nghiên giả mô phỏng |
| `security/`, `fastlane/`, `docs/` | Audit bảo mật, pipeline store, tài liệu dài |

## Chưa tồn tại trong repo

`AGENTS.md` đề xuất module `:offline-ai`, nhưng tới commit hiện tại **chưa có**: `settings.gradle.kts:18` chỉ `include(":app")`, và grep `offline-ai|litert|ggml|tflite|onnx` trong `app/` không có runtime suy luận cục bộ nào (chỉ có tên model cloud `llama-3.3-70b-versatile` ở [app/build.gradle.kts:33](../../app/build.gradle.kts#L33)). Chỗ nối duy nhất để thêm là `ChatBrain` — xem [ai.md](modules/ai.md).
