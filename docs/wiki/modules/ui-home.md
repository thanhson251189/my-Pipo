# UI — HomeViewModel và HomeScreen

Trái tim của tầng giao diện, và là file lớn nhất repo: [HomeViewModel.kt](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt) dài **4260 dòng**, một class duy nhất mở ở [**:178**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L178). Đây cũng là chỗ **duy nhất** nối `engine/`, `ai/`, `voice/`, `phone/` với nhau.

## Bản đồ bên trong HomeViewModel

| Dòng | Mục | Móc ngoàm chính |
| --- | --- | --- |
| [**:179-400**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L179-L400) | Field: `repo` [**:179**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L179), `beats` [**:240**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L240), `bubbleSeq` [**:263**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L263), `brain` [**:265**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L265), `chatHistory` [**:267**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L267) | state quan sát được + director |
| [**:420**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L420) | `/* Lifecycle */` — `onResume` [**:420**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L420), `onPause` [**:546**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L546) | `OfflineAiHook.resolveBrain` [**:440**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L440), `Simulator.catchUp` [**:450**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L450), `OfflineAiHook.release` [**:571**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L571) |
| [**:623**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L623) | `/* Frame loop */` — `frame(dtIn)` [**:623**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L623), `visualFrame()` [**:791**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L791) | đẩy `rig.update(dt)` [**:637**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L637) |
| [**:930-1100**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L930-L1100) | Beat director — `enqueue` [**:930**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L930), `beatDone` [**:1030**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L1030) (giữ `Beat.Say` khi `voice.speaking` [**:1035**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L1035)), `idle` [**:1056**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L1056), `chooseNext` [**:1076**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L1076) | `Beat` là sealed class ở [**:137**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L137) |
| [**:1900**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L1900) | `/* Nib */` — thú cưng mô phỏng realtime | |
| [**:2230**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L2230) | Cầu 3D — `stageState()`, `stageAction`, `stageTap`, `onUnityEvent` | xem [stage-3d.md](stage-3d.md) |
| [**:2894**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L2894) | `/* Touch */` — chạm, kéo, flick, trốn-tìm | |
| [**:3365**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3365) | Chat/voice/phone — `sendChat`, `handlePhone` [**:3584**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3584), `askToLook` [**:3732**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3732), `requestGame` [**:4094**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L4094) | điểm nối `OfflineAiHook` & `VietnameseActionBridge` |
| [**:4204**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L4204) | `resolveRig()` — chốt `AnimState`/`Expr` cho khung hình | cầu nối engine → [ui-render.md](ui-render.md) |

`sendChat` chạy `VietnameseActionBridge.normalizeForLocalBrain` → `LocalBrain.respond` trước ([**:3382**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3382)), rồi `OfflineAiHook.reply` (stream token vào bong bóng preview `previewId` [**:3409**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3409)) — chi tiết ở [ai.md](ai.md). Nhánh "look" gọi `OfflineAiHook.look` ở [**:3776-3777**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3776-L3777), mở cả khi offline nếu `OfflineAiHook.canLookOffline` trả `true`.

## HomeScreen: ba đường render, một VM

[HomeScreen.kt:191](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L191) tính `useUnity = use3d && vm.unityWorld && UnityBridge.available && !unityFailed`, rồi [**:196-198**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L196-L198) rẽ `UnityStage` → `Stage3D` → `Canvas`. Nhánh `Canvas` vẽ bằng `DrawScope` (`drawRoom` [**:242**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L242), `drawPipo` [**:270**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L270), `drawPet` [**:274**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L274)).

Ở chế độ 2D (`!webHud`), [HomeScreen.kt:394](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L394) gắn thêm `com.pipo.offlineai.OfflineAiStatusPill` ở góc trên trái (hiển thị trạng thái nạp/nghĩ model hoặc nhãn có bản cập nhật mới từ GitHub). Khi hội thoại giọng nói đang bật, [HomeScreen.kt:415](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L415) hiển thị `TwoWayVoiceBar` (che nền 3D composer khi `webHud`, gọi `vm.interruptAndListen()`, `vm.cycleVoiceInputLanguage()` / `vm.stopListening()` tại [HomeViewModel.kt:4010-4042](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L4010-L4042)).

## Chỗ dễ vấp khi sửa

- **`HomeViewModel` không thuần UI**: gom cả `engine/`, `data/`, `ai/`, `voice/`. Khi mở rộng AI offline, giữ logic trong `:offline-ai` / `ai/offline/` và chỉ để hook 1 dòng `// my-Pipo:` ở đây.
- **`PerfProbe.kt:6`** ([PerfProbe.kt](../../../app/src/main/java/com/pipo/robot/ui/home/PerfProbe.kt#L6)) là probe 8 dòng đo frame.
- `chatHistory` chỉ giữ trong phiên, tối đa 6 lượt ([**:3501-3502**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3501-L3502)) — không dùng để lưu ký ức dài hạn.

## Lệnh đặc thù

Instrumented test duy nhất cho render: [PoseGalleryTest.kt](../../../app/src/androidTest/java/com/pipo/robot/ui/render/PoseGalleryTest.kt) (cần thiết bị).
