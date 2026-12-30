# UI — pipeline vẽ Compose Canvas

Phòng của Pipo **không** dùng asset ảnh: mỗi pixel là `DrawScope` gọi trực tiếp. 12 file, ~4300 dòng, chia làm tầng dữ liệu, tầng tư thế và tầng vẽ.

## File chính — dữ liệu và tư thế

- [Scene.kt](../../../app/src/main/java/com/pipo/robot/ui/render/Scene.kt#L13-L98) — **chỉ dữ liệu, không vẽ gì**: `SceneGeo` hình học thế giới→màn hình [**:13**](../../../app/src/main/java/com/pipo/robot/ui/render/Scene.kt#L13), `WallDrawing` [**:90**](../../../app/src/main/java/com/pipo/robot/ui/render/Scene.kt#L90), `PinnedPhoto` [**:93**](../../../app/src/main/java/com/pipo/robot/ui/render/Scene.kt#L93), `HideSpot` [**:96**](../../../app/src/main/java/com/pipo/robot/ui/render/Scene.kt#L96), `RoomState` [**:98**](../../../app/src/main/java/com/pipo/robot/ui/render/Scene.kt#L98), `dayFactor()` [**:180**](../../../app/src/main/java/com/pipo/robot/ui/render/Scene.kt#L180), `Critters` [**:193**](../../../app/src/main/java/com/pipo/robot/ui/render/Scene.kt#L193).
- [Rig.kt](../../../app/src/main/java/com/pipo/robot/ui/render/Rig.kt#L24-L295) — **state animation**: `Pose` [**:24**](../../../app/src/main/java/com/pipo/robot/ui/render/Rig.kt#L24), `Face` [**:54**](../../../app/src/main/java/com/pipo/robot/ui/render/Rig.kt#L54), `FaceLibrary` [**:93**](../../../app/src/main/java/com/pipo/robot/ui/render/Rig.kt#L93), `PoseLibrary` [**:119**](../../../app/src/main/java/com/pipo/robot/ui/render/Rig.kt#L119), `Fidget` [**:279**](../../../app/src/main/java/com/pipo/robot/ui/render/Rig.kt#L279), `PipoRig` [**:295**](../../../app/src/main/java/com/pipo/robot/ui/render/Rig.kt#L295) với `update(dt)` [**:552**](../../../app/src/main/java/com/pipo/robot/ui/render/Rig.kt#L552).
- [VisualFrame.kt:19-54](../../../app/src/main/java/com/pipo/robot/ui/render/VisualFrame.kt#L19-L54) — hợp đồng biên renderer: `VisualFrame`, `PipoVisual` [**:28**](../../../app/src/main/java/com/pipo/robot/ui/render/VisualFrame.kt#L28), `NibVisual` [**:48**](../../../app/src/main/java/com/pipo/robot/ui/render/VisualFrame.kt#L48), `AssetNames` [**:54**](../../../app/src/main/java/com/pipo/robot/ui/render/VisualFrame.kt#L54) nối enum sang tên clip Blender.

## File chính — painter (toàn bộ là extension `DrawScope`)

| File | Hàm vào | Dòng |
| --- | --- | --- |
| `RoomPainter.kt` (1065) | `drawRoom` — **điểm vào căn phòng** | [**:41**](../../../app/src/main/java/com/pipo/robot/ui/render/RoomPainter.kt#L41) |
| | `drawOccluder` / `drawBlanket` / `drawForeground` / `pipoLight` / `drawLighting` | [**:880**](../../../app/src/main/java/com/pipo/robot/ui/render/RoomPainter.kt#L880) / [**:906**](../../../app/src/main/java/com/pipo/robot/ui/render/RoomPainter.kt#L906) / [**:945**](../../../app/src/main/java/com/pipo/robot/ui/render/RoomPainter.kt#L945) / [**:968**](../../../app/src/main/java/com/pipo/robot/ui/render/RoomPainter.kt#L968) / [**:998**](../../../app/src/main/java/com/pipo/robot/ui/render/RoomPainter.kt#L998) |
| `PipoPainter.kt` (687) | `drawPipo` | [**:66**](../../../app/src/main/java/com/pipo/robot/ui/render/PipoPainter.kt#L66) |
| | `PipoColors` / `PipoLight` / `drawEmote` | [**:28**](../../../app/src/main/java/com/pipo/robot/ui/render/PipoPainter.kt#L28) / [**:44**](../../../app/src/main/java/com/pipo/robot/ui/render/PipoPainter.kt#L44) / [**:495**](../../../app/src/main/java/com/pipo/robot/ui/render/PipoPainter.kt#L495) |
| `ItemPainter.kt` (389) | `drawItem(shape, c, s)` | [**:61**](../../../app/src/main/java/com/pipo/robot/ui/render/ItemPainter.kt#L61) |
| `OutsidePainter.kt` (622) | `OutsideDirector` / `drawOutside` | [**:30**](../../../app/src/main/java/com/pipo/robot/ui/render/OutsidePainter.kt#L30) / [**:240**](../../../app/src/main/java/com/pipo/robot/ui/render/OutsidePainter.kt#L240) |
| `PetPainter.kt` (267) | `PetRig` / `drawPet` | [**:29**](../../../app/src/main/java/com/pipo/robot/ui/render/PetPainter.kt#L29) / [**:132**](../../../app/src/main/java/com/pipo/robot/ui/render/PetPainter.kt#L132) |
| `ArtPainter.kt` (182) | `drawDoodle` / `drawPinnedPhoto` | [**:33**](../../../app/src/main/java/com/pipo/robot/ui/render/ArtPainter.kt#L33) / [**:115**](../../../app/src/main/java/com/pipo/robot/ui/render/ArtPainter.kt#L115) |
| `FestivalPainter.kt` (270) | `drawHat` / `drawFestivalRoom` / `drawFestivalOutside` | [**:42**](../../../app/src/main/java/com/pipo/robot/ui/render/FestivalPainter.kt#L42) / [**:127**](../../../app/src/main/java/com/pipo/robot/ui/render/FestivalPainter.kt#L127) / [**:243**](../../../app/src/main/java/com/pipo/robot/ui/render/FestivalPainter.kt#L243) |
| `NpcPainter.kt` (123) | `drawNpc` | [**:45**](../../../app/src/main/java/com/pipo/robot/ui/render/NpcPainter.kt#L45) |
| `ColorMath.kt` (20) | `lerp(Color, Color, Float)` | [**:12**](../../../app/src/main/java/com/pipo/robot/ui/render/ColorMath.kt#L12) |

## Chiều gọi

`HomeScreen` (Compose) → `drawRoom` → `drawItem`/`drawDoodle`/`drawPinnedPhoto`/`drawBlanket` → `drawPipo` → `drawHat`/`drawEye`/`drawMouth`/`drawEmote`. `RoomPainter` cũng là chỗ suy ánh sáng (`pipoLight` [**:968**](../../../app/src/main/java/com/pipo/robot/ui/render/RoomPainter.kt#L968)) rồi truyền `PipoLight` xuống painter nhân vật. `OutsidePainter.drawOutside` gọi ngược `drawPipo` [**:417**](../../../app/src/main/java/com/pipo/robot/ui/render/OutsidePainter.kt#L417) và `drawPet` [**:389**](../../../app/src/main/java/com/pipo/robot/ui/render/OutsidePainter.kt#L389) cho cảnh đi phố.

Painter **chỉ đọc** rig; người tiến triển animation là VM: [HomeViewModel.kt:630](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L630) `rig.update(dt)` và [**:3989**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3989) `resolveRig()`.

## Hợp đồng VisualFrame

Doc [VisualFrame.kt:8-18](../../../app/src/main/java/com/pipo/robot/ui/render/VisualFrame.kt#L8-L18) định nghĩa một renderer thay thế "chỉ được *đọc* frame này"; `HomeViewModel.visualFrame()` [**:784**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L784) là nhà sản xuất. Tuy nhiên **trong `ui/` chưa có ai tiêu thụ `VisualFrame`** — `Stage3D` tự dựng JSON riêng qua `stageState()` (đã grep; xem [stage-3d.md](stage-3d.md)). Nói cách khác: đây là seam được thiết kế trước nhưng chưa dùng.

## Quy ước riêng

- Painter phụ thuộc `engine/`/`data/` **chỉ để lấy enum và type** (`AnimState`, `Expr`, `EmoteKind`, `DrawSubject`, `ItemShape`, `Festival`) — không chứa logic nghiệp vụ. Ví dụ [OutsidePainter.kt:16](../../../app/src/main/java/com/pipo/robot/ui/render/OutsidePainter.kt#L16), [Scene.kt:3](../../../app/src/main/java/com/pipo/robot/ui/render/Scene.kt#L3), [VisualFrame.kt:3-6](../../../app/src/main/java/com/pipo/robot/ui/render/VisualFrame.kt#L3-L6).
- Muốn Pipo có hình dạng mới thì sửa `PipoPainter`/`Rig`, không đụng `HomeViewModel`.
- Không thêm asset ảnh cho phòng: mọi thứ vẽ bằng toán, nên APK không phình — và đây là điểm phải giữ nếu AI offline cần thêm tài nguyên model.

## Lệnh đặc thù

```bash
./gradlew :app:testDebugUnitTest --tests "com.pipo.robot.ui.render.*"
```

Hai test: [ColorMathTest.kt](../../../app/src/test/java/com/pipo/robot/ui/render/ColorMathTest.kt), [RigPolishTest.kt](../../../app/src/test/java/com/pipo/robot/ui/render/RigPolishTest.kt).
