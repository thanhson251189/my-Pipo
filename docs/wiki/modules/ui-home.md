# UI — HomeViewModel và HomeScreen

Trái tim của tầng giao diện, và là file lớn nhất repo: [HomeViewModel.kt](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt) dài **4233 dòng**, một class duy nhất mở ở [**:178**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L178). Đây cũng là chỗ **duy nhất** nối `engine/`, `ai/`, `voice/`, `phone/` với nhau.

## Bản đồ bên trong HomeViewModel

| Dòng | Mục | Móc ngoàm chính |
| --- | --- | --- |
| [**:179-400**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L179-L400) | Field: `repo` [**:179**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L179), `beats` [**:240**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L240), `bubbleSeq` [**:263**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L263), `brain` [**:265**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L265), `chatHistory` [**:267**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L267) | state quan sát được + director |
| [**:402**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L402) | `/* Lifecycle */` — `onResume` [**:415**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L415), `onPause` [**:541**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L541) | đọc settings [**:428**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L428), `OfflineAiHook.resolveBrain` [**:435**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L435), `Simulator.catchUp` [**:445**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L445), `OfflineAiHook.release` [**:565**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L565) |
| [**:613**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L613) | `/* Frame loop */` — `frame(dtIn)` [**:616**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L616), `visualFrame()` [**:784**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L784) | đẩy `rig.update(dt)` [**:630**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L630) |
| [**:921-1100**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L921-L1100) | Beat director — `enqueue` [**:923**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L923), `beatDone` [**:998**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L998) (giữ `Beat.Say` khi `voice.speaking` [**:1004**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L1004)), `idle` [**:1024**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L1024), `chooseNext` [**:1044**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L1044) | `Beat` là sealed class ở [**:137**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L137) |
| [**:1868**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L1868) | `/* Nib */` — thú cưng mô phỏng realtime | |
| [**:2230**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L2230) | Cầu 3D — `stageState()`, `stageAction`, `stageTap`, `onUnityEvent` | xem [stage-3d.md](stage-3d.md) |
| [**:2862**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L2862) | `/* Touch */` — chạm, kéo, flick, trốn-tìm | |
| [**:3334**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3334) | Chat/voice/phone — `sendChat`, `handlePhone` [**:3513**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3513), `requestGame` [**:3893**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3893) | điểm nối `OfflineAiHook` & `VietnameseActionBridge` |
| [**:4003**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L4003) | `resolveRig()` — chốt `AnimState`/`Expr` cho khung hình | cầu nối engine → [ui-render.md](ui-render.md) |

`sendChat` chạy `VietnameseActionBridge.normalizeForLocalBrain` → `LocalBrain.respond` trước ([**:3347**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3347)), rồi `OfflineAiHook.reply` (stream token vào bong bóng preview `previewId` [**:3364-3365**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3364-L3365)) — chi tiết ở [ai.md](ai.md). Nhánh "look" gọi `OfflineAiHook.look` ở [**:3701-3702**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3701-L3702).

## HomeScreen: ba đường render, một VM

[HomeScreen.kt:191](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L191) tính `useUnity = use3d && vm.unityWorld && UnityBridge.available && !unityFailed`, rồi [**:196-198**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L196-L198) rẽ `UnityStage` → `Stage3D` → `Canvas`. Nhánh `Canvas` vẽ bằng `DrawScope` (`drawRoom` [**:242**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L242), `drawPipo` [**:270**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L270), `drawPet` [**:274**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L274)).

Ở chế độ 2D (`!webHud`), [HomeScreen.kt:394](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L394) gắn thêm `com.pipo.offlineai.OfflineAiStatusPill` ở góc trên trái (hiển thị trạng thái nạp/nghĩ model hoặc nhãn có bản cập nhật mới từ GitHub). Khi hội thoại giọng nói đang bật, [HomeScreen.kt:411](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L411) hiển thị `TwoWayVoiceBar` (gọi `vm.interruptAndListen()`, `vm.cycleVoiceInputLanguage()` / `vm.stopListening()` tại [HomeViewModel.kt:3996-4025](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3996-L4025)).

## Chỗ dễ vấp khi sửa

- **`HomeViewModel` không thuần UI**: gom cả `engine/`, `data/`, `ai/`, `voice/`. Khi mở rộng AI offline, giữ logic trong `:offline-ai` / `ai/offline/` và chỉ để hook 1 dòng `// my-Pipo:` ở đây.
- **`PerfProbe.kt:6`** ([PerfProbe.kt](../../../app/src/main/java/com/pipo/robot/ui/home/PerfProbe.kt#L6)) là probe 8 dòng đo frame.
- `chatHistory` chỉ giữ trong phiên, tối đa 6 lượt ([**:3430-3431**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3430-L3431)) — không dùng để lưu ký ức dài hạn.

## Lệnh đặc thù

Instrumented test duy nhất cho render: [PoseGalleryTest.kt](../../../app/src/androidTest/java/com/pipo/robot/ui/render/PoseGalleryTest.kt) (cần thiết bị).
