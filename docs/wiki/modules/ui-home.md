# UI — HomeViewModel và HomeScreen

Trái tim của tầng giao diện, và là file lớn nhất repo: [HomeViewModel.kt](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt) dài **4045 dòng**, một class duy nhất mở ở [**:178**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L178) và đóng ở dòng cuối. Đây cũng là chỗ **duy nhất** nối `engine/`, `ai/`, `voice/`, `phone/` với nhau.

## Bản đồ bên trong HomeViewModel

File có các banner `/* Section */` thật; cộng thêm chỗ khai báo quan trọng:

| Dòng | Mục | Móc ngoàm chính |
| --- | --- | --- |
| [**:179-400**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L179-L400) | Field: `repo` [**:179**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L179), `beats` [**:240**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L240), `brain` [**:265**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L265) | state quan sát được + director |
| [**:402**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L402) | `/* Lifecycle */` — `onResume` [**:415**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L415), `onPause` [**:541**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L541) | đọc settings [**:428**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L428), đổi não [**:435**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L435), `Simulator.catchUp` [**:445**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L445) |
| [**:613**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L613) | `/* Frame loop */` — `frame(dtIn)` [**:616**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L616), `visualFrame()` [**:784**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L784) | đẩy `rig.update(dt)` [**:630**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L630) |
| [**:921-1100**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L921-L1100) | Beat director — `enqueue` [**:923**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L923), `beatDone` [**:998**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L998), `idle` [**:1024**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L1024), `chooseNext` [**:1044**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L1044) | `Beat` là sealed class ở [**:137**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L137) |
| [**:1868**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L1868) | `/* Nib */` — thú cưng mô phỏng realtime (`pet.update` [**:1976**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L1976)) | |
| [**:2230**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L2230) | Cầu 3D — `stageState()`, `stageAction`, `stageTap`, `onUnityEvent` [**:2305**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L2305) | xem [stage-3d.md](stage-3d.md) |
| [**:2862**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L2862) | `/* Touch */` — chạm, kéo, flick, trốn-tìm | |
| [**:3333**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3333) | Chat/voice/phone — `sendChat`, `handlePhone` [**:3501**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3501), `requestGame` [**:3879**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3879) | chỗ `ChatBrain` được gọi |
| [**:3897**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3897) | `/* Phone awareness */` | |
| [**:3989**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3989) | `resolveRig()` — chốt `AnimState`/`Expr` cho khung hình | cầu nối engine → [ui-render.md](ui-render.md) |

`sendChat` chứa luồng AI thật: `LocalBrain.respond` trước ([**:3346**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3346)), `brain.reply` trong `withTimeoutOrNull(14_000)` sau ([**:3363**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3363)) — chi tiết ở [ai.md](ai.md).

## HomeScreen: ba đường render, một VM

[HomeScreen.kt:191](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L191) quyết định:

```kotlin
val useUnity = use3d && vm.unityWorld && UnityBridge.available && !unityFailed
```

rồi [**:196-198**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L196-L198) rẽ `UnityStage` → `Stage3D` → `Canvas`. Nhánh `Canvas` ([**:198**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L198)) là phòng 2D/2.5D gốc, vẽ bằng `DrawScope`: [**:145**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L145) `vm.frame(dt)` theo `withFrameNanos`, [**:232**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L232) giữ `tick` để bắt redraw mỗi khung, [**:242**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L242) `drawRoom`, [**:270**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L270) `drawPipo`, [**:274**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L274) `drawPet`; gương/nền ướt vẽ thêm `drawPipo` ở [**:251**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L251) và [**:263**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeScreen.kt#L263).

Mỗi lời vẽ bọc trong `if ("room" !in skip)` / `if ("pipo" !in skip)` — đó là cờ debug `skip` ([app-entry.md](app-entry.md)) để đo chi phí từng lớp.

## Chỗ dễ vấp khi sửa

- **`HomeViewModel` không thuần UI**: nó import 51 dòng từ `engine/`, 23 từ `data/`, 5 từ `ai/`, 3 từ `voice/` và tự gọi `repo.mutate` để ghi settings ([**:1692-1701**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L1692-L1701)). Muốn thêm tính năng AI, sửa `brain` + `brainContext`, đừng thêm vòng state mới vào đây nếu đẩy vào engine được.
- **`PerfProbe.kt:6`** ([PerfProbe.kt](../../../app/src/main/java/com/pipo/robot/ui/home/PerfProbe.kt#L6)) là probe 8 dòng để đo frame, không phải hệ thống metrics.
- `chatHistory` là session-only, tối đa 6 lượt, cắt bằng `remember` ([**:3417-3420**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3417-L3420)) — cố đưa ký ức dài hạn vào đây sẽ không được lưu.
- File dài tới mức không nên sửa bằng replace toàn file; tìm theo banner mục ở bảng trên.

## Lệnh đặc thù

Instrumented test duy nhất cho render: [PoseGalleryTest.kt](../../../app/src/androidTest/java/com/pipo/robot/ui/render/PoseGalleryTest.kt) (cần thiết bị).
