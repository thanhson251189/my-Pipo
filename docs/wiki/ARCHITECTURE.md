# my-Pipo — Kiến trúc tổng quan

**My Pipo** là ứng dụng Android: một robot nhỏ sống trong căn phòng riêng trên điện thoại, có tính cách, tâm trạng, ký ức, thú cưng tên Nib và một thế giới vẫn chạy khi bạn không mở app — offline-first, không quảng cáo, không analytics ([README.md:56](../../README.md#L56)). Đây là bản fork của `aspire488/Pipo` (đổi tên hiển thị ở [strings.xml:2](../../app/src/main/res/values/strings.xml#L2)): bổ sung module `:offline-ai` chạy **Google LiteRT-LM** trên thiết bị và bộ tự cập nhật GitHub Releases, giữ điểm nối tối thiểu đánh dấu `// my-Pipo:` ở code gốc để dễ đồng bộ upstream.

Điểm cốt lõi cần hiểu: **engine tất định là nguồn sự thật duy nhất về state**. AI chỉ được quyền *diễn đạt lại* lời thoại, không được quyết định hành động ([ChatBrain.kt:38-44](../../app/src/main/java/com/pipo/robot/ai/ChatBrain.kt#L38-L44), [Conversation.kt:48](../../app/src/main/java/com/pipo/robot/engine/Conversation.kt#L48)).

## Bản đồ module

| Module | Nhiệm vụ | Phụ thuộc | Chi tiết |
| --- | --- | --- | --- |
| Điểm vào ứng dụng | `PipoApp` + `MainActivity`, bảng điều hướng, cờ debug | (không) | [app-entry.md](modules/app-entry.md) |
| Tầng AI | Seam `ChatBrain`, prompt + guard, adapter offline, Gemini/Groq, Vision | `app-entry`, `offline-ai` | [ai.md](modules/ai.md) |
| Offline AI (`:offline-ai`) | LiteRT-LM trên máy (chat, Vision, Luyện tiếng Anh), giọng đọc & nghe 2 chiều offline Sherpa-ONNX, tải model, sổ từ vựng, GitHub updater | (không) | [offline-ai.md](modules/offline-ai.md) |
| Data | `PipoState`, file JSON đơn chiếc, migration, catalog tĩnh | `engine-core` | [data.md](modules/data.md) |
| Engine — mô phỏng | Vòng `catchUp`, tính cách, tâm trạng, chọn hoạt động | `data` | [engine-core.md](modules/engine-core.md) |
| Engine — hội thoại | `LocalBrain` theo luật, kho lời thoại offline | `data` | [engine-conversation.md](modules/engine-conversation.md) |
| Engine — đời sống | Ăn uống, kinh tế, Nib, ảnh/vẽ, app & lệnh điện thoại | `data` | [engine-life.md](modules/engine-life.md) |
| Engine — thế giới | Dạo phố, thời tiết, lễ hội, mô phỏng mini-game | `data` | [engine-world.md](modules/engine-world.md) |
| Voice | Wake word Vosk offline, chính sách mic, TTS + tiếng bíp | `engine-*`, `data` | [voice.md](modules/voice.md) |
| Platform | Worker notification, device admin, API điện thoại thật | `engine-*`, `data` | [platform.md](modules/platform.md) |
| UI — Home | `HomeViewModel` (4260 dòng) + `HomeScreen` | gần như tất cả | [ui-home.md](modules/ui-home.md) |
| UI — Render | `PipoRig` + các hàm `DrawScope` | `data`, `engine-*` | [ui-render.md](modules/ui-render.md) |
| UI — Màn hình & game | Journal/Settings/Map, khung game, `GameHost` | `data`, `engine-world`, `ui-render`, `offline-ai` | [ui-screens-games.md](modules/ui-screens-games.md) |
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
    VM --> BRIDGE["VietnameseActionBridge"] --> ENG
    VM --> HOOK["OfflineAiHook"]
    HOOK --> LITE[":offline-ai (LiteRT-LM)"]
    HOOK --> BRAIN["ChatBrain (online fallback)"]
    LITE -->|stream| VM
    BRAIN -->|rephrase| VM
    VM --> RIG["PipoRig"] --> CANVAS["Compose Canvas"]
    VM --> STAGE["Stage3D / Unity"]
```

Người dùng gõ/nói → `HomeViewModel.sendChat` ([HomeViewModel.kt:3365](../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3365)) chuẩn hoá câu lệnh tiếng Việt qua `VietnameseActionBridge.normalizeForLocalBrain` trước khi gọi `LocalBrain.respond` ([HomeViewModel.kt:3382](../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3382)). Khi `b !== NoBrain && !res.locked` và có mạng hoặc não offline chạy không cần mạng ([HomeViewModel.kt:3394](../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3394)), `OfflineAiHook.reply` stream token trực tiếp vào bong bóng thoại (fallback sang não online hoặc lời offline của engine). Lệnh xem ảnh đi qua `OfflineAiHook.look` ([HomeViewModel.kt:3776-3777](../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3776-L3777)), hỗ trợ cả khi tắt mạng qua `OfflineAiHook.canLookOffline`. State tiến bằng `Simulator.catchUp` bước 40 phút, gọi từ VM khi resume ([HomeViewModel.kt:450](../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L450)) và từ worker hàng giờ ([PipoWorker.kt:51](../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L51)).

## Chiều phụ thuộc (đã kiểm chứng)

- `:offline-ai` độc lập hoàn toàn, được `:app` khai báo ở [settings.gradle.kts:28](../../settings.gradle.kts#L28) và [app/build.gradle.kts:133](../../app/build.gradle.kts#L133).
- `engine/` → `ui/` và `ai/`: **0 import**; engine nhận thẳng `PipoState` (ví dụ [BehaviorEngine.kt:289](../../app/src/main/java/com/pipo/robot/engine/BehaviorEngine.kt#L289)).
- Vòng thật duy nhất: [PipoRepository.kt:4-5](../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L4-L5) import `engine.DAY`/`engine.Personality` nên `data ↔ engine-core` hai chiều.
- `voice/`, `notify/`, `lock/`, `phone/` không import `ui/`; `Voice.kt` chỉ gọi sang `OfflineVoiceHook` ([Voice.kt:179](../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L179), [**:292**](../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L292), [**:302-304**](../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L302-L304), [**:383**](../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L383), [**:503**](../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L503), [**:529**](../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L529), [**:634**](../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L634), [**:753**](../../app/src/main/java/com/pipo/robot/voice/Voice.kt#L753)).

## Điểm vào và lệnh

- Khởi tạo app: [PipoApp.kt:12-28](../../app/src/main/java/com/pipo/robot/PipoApp.kt#L12-L28) — nạp debug flags, `AiEndpoints.init`, tạo kênh notification, schedule worker, theo dõi foreground.
- Activity duy nhất: [MainActivity.kt:28](../../app/src/main/java/com/pipo/robot/MainActivity.kt#L28); bảng màn hình ở [MainActivity.kt:69-78](../../app/src/main/java/com/pipo/robot/MainActivity.kt#L69-L78).
- Test: `./gradlew :offline-ai:testDebugUnitTest :app:testDebugUnitTest` (341 test: 56 ở `:offline-ai`, 285 ở `:app`) — [README.md:286](../../README.md#L286), CI [.github/workflows/build-apk.yml:31](../../.github/workflows/build-apk.yml#L31).
- Build debug: `./gradlew assembleDebug` — [README.md:287](../../README.md#L287), CI [**:28**](../../.github/workflows/build-apk.yml#L28). Java 17 ([app/build.gradle.kts:78](../../app/build.gradle.kts#L78)).
- Build release **từ chối chạy** nếu thiếu `keystore.properties` (git-ignored, trỏ tới keystore ngoài repo), trừ khi xin rõ `-Ppipo.unsignedRelease=true` ([app/build.gradle.kts:90-104](../../app/build.gradle.kts#L90-L104)). Trên máy dùng JDK 25, bỏ qua `lintVital*` của AGP 8.7.3 bằng `-x lintVitalAnalyzeRelease -x lintVitalReportRelease -x lintVitalRelease`.

## Ngoài phạm vi `app/` và `:offline-ai`

Theo [AGENTS.md](../../AGENTS.md), fork chỉ làm việc trong `app/` và `:offline-ai`. Các thư mục sau của repo gốc giữ nguyên:

| Thư mục | Nội dung |
| --- | --- |
| `server/` | Worker Cloudflare giữ API key Gemini/Groq thay cho APK |
| `web/` | Bản Three.js chạy trình duyệt của thế giới Pipo ([web/index.html:7](../../web/index.html#L7)) |
| `unity/` | Project Unity xuất `:unityLibrary` tuỳ chọn ([settings.gradle.kts:31-34](../../settings.gradle.kts#L31-L34)) |
| `tools/` | `stage-preview`: chạy `assets/stage/` trên trình duyệt desktop |
| `art/` | Model Blender nguồn cho `assets/stage/` |
| `launch/`, `launch_tracker/`, `simulation_1000/`, `simulation_25k_5yr/` | Tài liệu launch, tracker Python, mô phỏng |
| `security/`, `fastlane/`, `docs/` | Audit bảo mật, pipeline store, tài liệu dài |
