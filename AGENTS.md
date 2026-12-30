# my-Pipo — Hướng dẫn dự án cho Agent

## Bối cảnh
- Fork từ https://github.com/aspire488/Pipo (ứng dụng Android robot tự chủ bằng Kotlin + Jetpack Compose, `minSdk = 26`, `compileSdk = 35`, Java 17).
- Mục tiêu: Xây dựng bộ xử lý bằng **model AI offline (chạy trực tiếp trên thiết bị Android)** cho robot.

## Tài liệu kiến trúc (đọc trước khi grep toàn repo)
- Bản đồ repo, luồng chính, chiều phụ thuộc và lệnh build/test: `docs/wiki/ARCHITECTURE.md`.
- Mục lục 13 module: `docs/wiki/SUMMARY.md`; khi làm trong một package, đọc trước `docs/wiki/modules/<slug>.md` (ví dụ `ai.md`, `engine-core.md`, `ui-home.md`).
- Wiki chỉ dẫn chứng bằng link tới dòng nguồn thật — tin link hơn tin trí nhớ. Sau thay đổi đáng kể, chạy skill `repo-wiki-builder` chế độ `incremental` để cập nhật; không sửa `SUMMARY.md` tay.

## Định hướng bộ xử lý AI offline
- **Runtime:** Chạy cục bộ trên thiết bị (on-device, không phụ thuộc mạng hay cloud API). Khi chưa chốt runtime/model cụ thể, cần so sánh các lựa chọn mã nguồn mở phù hợp cho Android (`arm64-v8a`) trước khi triển khai.
- **Tài nguyên thiết bị:** Lưu ý giới hạn RAM, dung lượng APK/file model và pin/nhiệt trên điện thoại Android; luôn có cơ chế dự phòng (*fallback*) về lời thoại offline sẵn có của Pipo khi model chưa sẵn sàng hoặc lỗi.
- **Bảo mật & riêng tư:** Giữ đúng tinh thần local-first của Pipo — không thu thập dữ liệu, không nhúng API key vào APK.

## Chiến lược giữ tương thích với upstream (QUAN TRỌNG)
- **Đụng ít code gốc nhất có thể** để dễ `git fetch` / `merge` / `rebase` khi repo gốc `aspire488/Pipo` cập nhật.
- **Cô lập code mới:** Đặt toàn bộ mã nguồn bộ xử lý AI offline trong module Gradle riêng (ví dụ `:offline-ai`) hoặc package riêng (ví dụ `com.pipo.robot.ai.offline`), không nhồi logic mới vào file gốc.
- **Điểm nối tối thiểu:** Tận dụng tối đa các interface/seam sẵn có như `ChatBrain` (`app/src/main/java/com/pipo/robot/ai/ChatBrain.kt`). Nếu buộc phải sửa file gốc (như `settings.gradle.kts`, `app/build.gradle.kts`, nơi khởi tạo `ChatBrain` hoặc màn hình cài đặt), chỉ thêm móc nối (adapter/hook) thật ngắn gọn và đánh dấu chú thích `// my-Pipo:` để dễ giải quyết xung đột khi merge.
- **Không refactor hay format lại file gốc** ngoài những dòng bắt buộc phải sửa.

## Phạm vi thư mục
- Chỉ làm việc trong `app/` và module/thư mục mới dành cho bộ xử lý AI offline.
- Không chỉnh sửa các thư mục không liên quan từ bản gốc: `web/`, `unity/`, `launch/`, `launch_tracker/`, `simulation_1000/`, `simulation_25k_5yr/`, `server/`.

## Kiểm tra sau khi thay đổi
- Chạy unit test: `./gradlew testDebugUnitTest`
- Build thử debug APK: `./gradlew assembleDebug`
