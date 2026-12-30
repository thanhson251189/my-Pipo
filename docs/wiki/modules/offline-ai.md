# Offline AI (`:offline-ai`) và tự cập nhật

Module Gradle thư viện độc lập (`com.pipo.offlineai`), cô lập toàn bộ runtime **Google LiteRT-LM** chạy model `.litertlm` ngay trên thiết bị Android (`arm64-v8a`), quản lý lưu trữ model, sổ từ vựng Luyện tiếng Anh và bộ tự cập nhật qua GitHub Releases. Không phụ thuộc vào `:app` nên giữ diff với repo gốc tối thiểu.

## File chính — AI offline

- [offline-ai/build.gradle.kts:35](../../../offline-ai/build.gradle.kts#L35) — ghim `litertlm-android:0.19.1` (bản 0.20+ dùng bytecode Java 25 mà D8 của AGP 8.7.3 chưa hỗ trợ); bật `kotlinx-serialization-json:1.7.3` ([**:45**](../../../offline-ai/build.gradle.kts#L45)).
- [AndroidManifest.xml:2-9](../../../offline-ai/src/main/AndroidManifest.xml#L2-L9) — khai báo `REQUEST_INSTALL_PACKAGES`, `<uses-native-library>` cho `libOpenCL.so` / `libOpenCL-pixel.so` (`required="false"` để chạy GPU trên Android 12+), và `UpdateFileProvider` riêng.
- [OfflineAiConfig.kt:9-105](../../../offline-ai/src/main/java/com/pipo/offlineai/OfflineAiConfig.kt#L9-L105) — enum `Accelerator`, `ResponseLanguage`, `ChatMode`, `EnglishLevel`, danh mục `OfflineModelCatalog` (gồm Qwen 3 0.6B/1.7B 4-bit, Qwen 2.5 1.5B, LFM 2.5 VL 450M, Gemma 4 E2B), `OfflineAiPrefs` (`SharedPreferences`), và interface `OfflineTextEngine`.
- [LiteRtLmEngine.kt:47-292](../../../offline-ai/src/main/java/com/pipo/offlineai/LiteRtLmEngine.kt#L47-L292) — singleton chạy suy luận `generate` ([**:75**](../../../offline-ai/src/main/java/com/pipo/offlineai/LiteRtLmEngine.kt#L75)) và `generateWithImage` ([**:124**](../../../offline-ai/src/main/java/com/pipo/offlineai/LiteRtLmEngine.kt#L124)), tái sử dụng phiên KV-cache, giới hạn `MAX_CONTEXT_TOKENS = 2048` ([**:49**](../../../offline-ai/src/main/java/com/pipo/offlineai/LiteRtLmEngine.kt#L49)), chặn GPU cho model > 1,1 GB trên máy < 10 GB RAM qua `shouldAllowGpu` ([**:292**](../../../offline-ai/src/main/java/com/pipo/offlineai/LiteRtLmEngine.kt#L292)), `warmUpInBackground` ([**:217**](../../../offline-ai/src/main/java/com/pipo/offlineai/LiteRtLmEngine.kt#L217)), `inspectModel` ([**:270**](../../../offline-ai/src/main/java/com/pipo/offlineai/LiteRtLmEngine.kt#L270)), `unload` ([**:255**](../../../offline-ai/src/main/java/com/pipo/offlineai/LiteRtLmEngine.kt#L255)).
- [ModelStorage.kt:43-183](../../../offline-ai/src/main/java/com/pipo/offlineai/ModelStorage.kt#L43-L183) — tải preset HTTPS (`downloadPreset` [**:89**](../../../offline-ai/src/main/java/com/pipo/offlineai/ModelStorage.kt#L89)), nhập file từ bộ nhớ qua SAF (`importFromUri` [**:133**](../../../offline-ai/src/main/java/com/pipo/offlineai/ModelStorage.kt#L133)), liệt kê (`listInstalled` [**:64**](../../../offline-ai/src/main/java/com/pipo/offlineai/ModelStorage.kt#L64)) và xóa (`deleteModel` [**:183**](../../../offline-ai/src/main/java/com/pipo/offlineai/ModelStorage.kt#L183)) trong `filesDir/offline-models/`.
- [VocabNotebook.kt:16-70](../../../offline-ai/src/main/java/com/pipo/offlineai/VocabNotebook.kt#L16-L70) — sổ tay cục bộ lưu tối đa 50 ghi chú sửa lỗi/từ vựng của chế độ `ENGLISH_TUTOR`.
- [OfflineAiSettingsSection.kt:48](../../../offline-ai/src/main/java/com/pipo/offlineai/OfflineAiSettingsSection.kt#L48) — thẻ Cài đặt AI offline (kèm icon `ⓘ` giải thích, dùng chung `InfoBadge` [**:487**](../../../offline-ai/src/main/java/com/pipo/offlineai/OfflineAiSettingsSection.kt#L487)) và nhúng luôn `AppUpdateSettingsSection`.
- [OfflineAiStatusPill.kt:33](../../../offline-ai/src/main/java/com/pipo/offlineai/OfflineAiStatusPill.kt#L33) — nhãn trạng thái góc trên trái ở chế độ 2D khi model đang nạp/nghĩ, hoặc báo khi có bản cập nhật mới.

## File chính — tự cập nhật GitHub Releases

- [AppUpdater.kt:32-300](../../../offline-ai/src/main/java/com/pipo/offlineai/AppUpdater.kt#L32-L300) — kiểm tra `DEFAULT_GITHUB_REPO = "thanhson251189/my-Pipo"` ([**:32**](../../../offline-ai/src/main/java/com/pipo/offlineai/AppUpdater.kt#L32)), `UpdateState` ([**:73**](../../../offline-ai/src/main/java/com/pipo/offlineai/AppUpdater.kt#L73)), `UpdatePrefs` ([**:87**](../../../offline-ai/src/main/java/com/pipo/offlineai/AppUpdater.kt#L87)), so sánh phiên bản `isNewerVersion` ([**:125**](../../../offline-ai/src/main/java/com/pipo/offlineai/AppUpdater.kt#L125)), lọc tên file `sanitizeApkName` ([**:144**](../../../offline-ai/src/main/java/com/pipo/offlineai/AppUpdater.kt#L144)), đọc JSON `parseLatestReleaseJson` ([**:152**](../../../offline-ai/src/main/java/com/pipo/offlineai/AppUpdater.kt#L152)) kèm kiểm tra SHA-256 tùy chọn. `AppUpdater` ([**:197**](../../../offline-ai/src/main/java/com/pipo/offlineai/AppUpdater.kt#L197)) có `checkInBackgroundIfDue` ([**:214**](../../../offline-ai/src/main/java/com/pipo/offlineai/AppUpdater.kt#L214), tối đa mỗi 6 giờ), `checkForUpdates` ([**:223**](../../../offline-ai/src/main/java/com/pipo/offlineai/AppUpdater.kt#L223)), `downloadAndInstall` ([**:258**](../../../offline-ai/src/main/java/com/pipo/offlineai/AppUpdater.kt#L258)), `cancelDownload` ([**:296**](../../../offline-ai/src/main/java/com/pipo/offlineai/AppUpdater.kt#L296)), `launchInstaller` ([**:300**](../../../offline-ai/src/main/java/com/pipo/offlineai/AppUpdater.kt#L300)).
- [AppUpdateSettingsSection.kt:34](../../../offline-ai/src/main/java/com/pipo/offlineai/AppUpdateSettingsSection.kt#L34) — giao diện thẻ **Cập nhật ứng dụng (GitHub)** trong Cài đặt.
- [UpdateFileProvider.kt:6](../../../offline-ai/src/main/java/com/pipo/offlineai/UpdateFileProvider.kt#L6) — subclass riêng của `FileProvider` trỏ tới `@xml/offline_ai_update_paths` để không xung đột manifest merger với `FileProvider` gốc của `:app`.

## Ranh giới và luồng

- Module `:offline-ai` **không import** bất kỳ class nào từ `:app`; lớp nối (`OfflineChatBrain`, `OfflineVisionBrain`, `OfflineVoiceHook`, `VietnameseActionBridge`) nằm ở `app/src/main/java/com/pipo/robot/ai/offline/` — xem [ai.md](ai.md).
- Chỉ tải model và APK cập nhật qua **HTTPS**, có giới hạn redirect (`MAX_REDIRECTS = 5`), kiểm tra định dạng APK (`PK\x03\x04`) và SHA-256 (nếu mô tả release có dòng `SHA256: <hex>`).
- Khi model offline chưa sẵn sàng hoặc lỗi, caller luôn fallback về lời thoại offline gốc của Pipo.

## Lệnh đặc thù

Chạy unit test riêng cho module (13 test: `ModelStorageTest`, `VocabNotebookTest`, `AppUpdaterTest`):

```bash
./gradlew :offline-ai:testDebugUnitTest
```
