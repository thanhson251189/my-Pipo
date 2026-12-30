# Sân khấu 3D — WebView và Unity

Cùng một căn phòng có **ba cách dựng**: `DrawScope` 2D/2.5D gốc (mặc định, luôn biên dịch), Three.js chạy trong WebView, và Unity as a Library tuỳ chọn. Cả ba đọc cùng một `HomeViewModel`.

## File chính

- [Stage3D.kt:34](../../../app/src/main/java/com/pipo/robot/ui/home/Stage3D.kt#L34) — `@Composable fun Stage3D(vm, onMenu, onMic, onGames, onFailed)` (annotation tại [**:33**](../../../app/src/main/java/com/pipo/robot/ui/home/Stage3D.kt#L33)).
- [unity/UnityBridge.kt:16](../../../app/src/main/java/com/pipo/robot/unity/UnityBridge.kt#L16) — `object UnityBridge`: `available` [**:27**](../../../app/src/main/java/com/pipo/robot/unity/UnityBridge.kt#L27), `stateMessage` [**:30**](../../../app/src/main/java/com/pipo/robot/unity/UnityBridge.kt#L30), `onUnityEvent(raw)` [**:40**](../../../app/src/main/java/com/pipo/robot/unity/UnityBridge.kt#L40).
- [unity/UnityStage.kt:23](../../../app/src/main/java/com/pipo/robot/unity/UnityStage.kt#L23) `UnityHost` (`frame` [**:28**](../../../app/src/main/java/com/pipo/robot/unity/UnityStage.kt#L28), `resume`/`pause` [**:45-46**](../../../app/src/main/java/com/pipo/robot/unity/UnityStage.kt#L45-L46)), [**:50**](../../../app/src/main/java/com/pipo/robot/unity/UnityStage.kt#L50) `@Composable fun UnityStage`.
- `app/src/main/assets/stage/` — `index.html`, `src/`, `models/`, `vendor/`, `stage.css`, `utils/`.

## Chọn đường nào

[HomeScreen.kt:191](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L191) tính `useUnity = use3d && vm.unityWorld && UnityBridge.available && !unityFailed`, rồi [**:196-198**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L196-L198) rẽ: `UnityStage` → `else if (use3d) Stage3D` → `else Canvas`. `UnityBridge.available` chỉ là `Class.forName(PLAYER)` ([UnityBridge.kt:27](../../../app/src/main/java/com/pipo/robot/unity/UnityBridge.kt#L27)) — tức không có AAR Unity thì app tự về đường cũ, không crash.

## Đường WebView: cầu nối JS hai chiều

1. `AndroidView` ([Stage3D.kt:56](../../../app/src/main/java/com/pipo/robot/ui/home/Stage3D.kt#L56)) dựng `WebView` ([**:59**](../../../app/src/main/java/com/pipo/robot/ui/home/Stage3D.kt#L59)) và `loadUrl("https://$HOST/stage/index.html")` ([**:81**](../../../app/src/main/java/com/pipo/robot/ui/home/Stage3D.kt#L81)) với `HOST = "pipo.app.local"` ([**:106**](../../../app/src/main/java/com/pipo/robot/ui/home/Stage3D.kt#L106)) — host giả, không có request mạng thật.
2. `shouldInterceptRequest` ([**:71**](../../../app/src/main/java/com/pipo/robot/ui/home/Stage3D.kt#L71)) chuyển mọi asset sang `serveAsset()` ([**:113**](../../../app/src/main/java/com/pipo/robot/ui/home/Stage3D.kt#L113)), chặn đường dẫn ra ngoài `stage/` và mọi chuỗi `..` ([**:116**](../../../app/src/main/java/com/pipo/robot/ui/home/Stage3D.kt#L116)).
3. State đi ra: vòng lặp `PipoStage.apply(${vm.stageState()})` ([**:93**](../../../app/src/main/java/com/pipo/robot/ui/home/Stage3D.kt#L93)), bỏ qua 1 trên 2 khung ([**:92**](../../../app/src/main/java/com/pipo/robot/ui/home/Stage3D.kt#L92)); `stageState()` dựng JSON ở [HomeViewModel.kt:2230](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L2230).
4. Lệnh đi về: `StageBridge` ([**:128**](../../../app/src/main/java/com/pipo/robot/ui/home/Stage3D.kt#L128)) expose `send`/`action`/`tap`/`ready`/`lowEnd` [**:135-139**](../../../app/src/main/java/com/pipo/robot/ui/home/Stage3D.kt#L135-L139), **mọi input đều cắt độ dài** (500/320/64 ký tự) rồi nối vào `vm.sendChat`, `vm.stageAction`, `vm.stageTap`.

## Đường Unity: phản chiếu, không link trực tiếp

`unity/` không import lớp Unity nào — `UnityHost.frame()` lấy `FrameLayout` bằng reflection và `call()` gọi method theo tên ([UnityStage.kt:28-46](../../../app/src/main/java/com/pipo/robot/unity/UnityStage.kt#L28-L46)). Nhờ vậy app biên dịch được khi chưa export AAR: [settings.gradle.kts:31-34](../../../settings.gradle.kts#L31-L34) chỉ `include(":unityLibrary")` nếu thư mục `unity/export/android/unityLibrary` tồn tại, và dependency cũng điều kiện hoá ở [app/build.gradle.kts:140](../../../app/build.gradle.kts#L140).

## Lệnh đặc thù

Xem phòng 3D trên desktop, không cần điện thoại — `tools/stage-preview/` phục vụ đúng `app/src/main/assets/stage/` ([README](../../../tools/stage-preview/README.md)):

```bash
node tools/stage-preview/server.mjs
```

Test cầu nối Unity (không cần Unity): [UnityBridgeTest.kt](../../../app/src/test/java/com/pipo/robot/unity/UnityBridgeTest.kt). Quy trình export AAR nằm ở [docs/UNITY_MIGRATION.md](../../../docs/UNITY_MIGRATION.md).

## Lưu ý cho AI offline

Model ngôn ngữ **không** nên phát sinh chuỗi JS hay JSON của `stageState()` — bề mặt nối đúng là `HomeViewModel` (`sendChat`, `stageAction`, `stageTap`) và `VisualFrame`. WebView là code chạy được trên máy người dùng, giữ nguyên mọi chốt cắt chuỗi ở `StageBridge`.
