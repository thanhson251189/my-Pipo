# Engine — đời sống và điện thoại

Chín domain content cho hoạt động hằng ngày của Pipo: ăn, mua, đồ đạc, Nib, ảnh/vẽ, sáng chế, và việc anh ta tự dùng điện thoại. Tất cả là hàm thuần trên `PipoState`, được [engine-core](engine-core.md) gọi.

## File chính

| File | Đối tượng | Dòng |
| --- | --- | --- |
| `Life.kt` | `FoodLife` / `Economy` / `Inventory` | [**:20**](../../../app/src/main/java/com/pipo/robot/engine/Life.kt#L20) / [**:169**](../../../app/src/main/java/com/pipo/robot/engine/Life.kt#L169) / [**:179**](../../../app/src/main/java/com/pipo/robot/engine/Life.kt#L179) |
| `Experience.kt` | `Likes` / `Experience` / `Rituals` / `Links` | [**:28**](../../../app/src/main/java/com/pipo/robot/engine/Experience.kt#L28) / [**:67**](../../../app/src/main/java/com/pipo/robot/engine/Experience.kt#L67) / [**:94**](../../../app/src/main/java/com/pipo/robot/engine/Experience.kt#L94) / [**:148**](../../../app/src/main/java/com/pipo/robot/engine/Experience.kt#L148) |
| `Artifacts.kt` | `WildlifeLife` / `PhotoLife` / `DrawingLife` / `FeedLife` / `FootballLife` | [**:22**](../../../app/src/main/java/com/pipo/robot/engine/Artifacts.kt#L22) / [**:81**](../../../app/src/main/java/com/pipo/robot/engine/Artifacts.kt#L81) / [**:107**](../../../app/src/main/java/com/pipo/robot/engine/Artifacts.kt#L107) / [**:163**](../../../app/src/main/java/com/pipo/robot/engine/Artifacts.kt#L163) / [**:226**](../../../app/src/main/java/com/pipo/robot/engine/Artifacts.kt#L226) |
| `PetEngine.kt` | `PetEngine` — vòng đời Nib | [**:21**](../../../app/src/main/java/com/pipo/robot/engine/PetEngine.kt#L21), `tick` [**:27**](../../../app/src/main/java/com/pipo/robot/engine/PetEngine.kt#L27), `offlineStep` [**:119**](../../../app/src/main/java/com/pipo/robot/engine/PetEngine.kt#L119) |
| `NibLife.kt` | `NibLife` — nội dung riêng của Nib | [**:14**](../../../app/src/main/java/com/pipo/robot/engine/NibLife.kt#L14) |
| `Inventor.kt` | `Inventor` — ý tưởng sáng chế/dự án | [**:16**](../../../app/src/main/java/com/pipo/robot/engine/Inventor.kt#L16) |
| `Mystery.kt` | `Mystery` — chuỗi bí ẩn ban đêm | [**:26**](../../../app/src/main/java/com/pipo/robot/engine/Mystery.kt#L26) |
| `PhoneLife.kt` | `PhoneApp` / `PhoneLife` — Pipo tự dùng app | [**:12**](../../../app/src/main/java/com/pipo/robot/engine/PhoneLife.kt#L12) / [**:20**](../../../app/src/main/java/com/pipo/robot/engine/PhoneLife.kt#L20) |
| `PhoneNotifs.kt` | `PhoneNotifs` — phản ứng với tin nhắn của bạn | [**:13**](../../../app/src/main/java/com/pipo/robot/engine/PhoneNotifs.kt#L13) |
| `PhoneCommands.kt` | `PhoneCmd` / `PhoneRequest` / `PhoneCommands` / `MiniCalc` / `Units` | [**:10**](../../../app/src/main/java/com/pipo/robot/engine/PhoneCommands.kt#L10) / [**:43**](../../../app/src/main/java/com/pipo/robot/engine/PhoneCommands.kt#L43) / [**:74**](../../../app/src/main/java/com/pipo/robot/engine/PhoneCommands.kt#L74) / [**:484**](../../../app/src/main/java/com/pipo/robot/engine/PhoneCommands.kt#L484) / [**:539**](../../../app/src/main/java/com/pipo/robot/engine/PhoneCommands.kt#L539) |
| `MediaApps.kt` | `MediaApps` — tên app media cài trên máy | [**:7**](../../../app/src/main/java/com/pipo/robot/engine/MediaApps.kt#L7) |

## Tách rời: mô tả lệnh ≠ thực thi lệnh

`PhoneCommands.kt` (590 dòng) chỉ **dịch câu chữ thành `PhoneRequest` mang `PhoneCmd`**. Việc chạm Android API thật nằm ở [phone/Phone.kt:356](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L356) `PhoneActions.execute` — xem [platform.md](platform.md). Nhờ lớp chặn này, một model AI offline có thể tự tin sinh `PhoneCmd` mà không có đường nào chạm hệ thống nếu engine chưa cho phép.

## Nib là một agent phụ

`PetEngine.tick` chạy theo từng khung hình từ UI, còn `PetEngine.offlineStep` chạy trong [Simulator.kt:82](../../../app/src/main/java/com/pipo/robot/engine/Simulator.kt#L82) khi bù thời gian. `NibLife.kt:14` lo phần "đời riêng" (Nib tự làm gì khi bạn không nhìn). State của Nib là `PetState` ([LifeModels.kt:32](../../../app/src/main/java/com/pipo/robot/data/LifeModels.kt#L32)), tính cách gieo bởi `PetEngine.newTraits` ngay trong [PipoRepository.kt:63](../../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L63).

## Nghệ thuật và ký ức

`PhotoLife` / `DrawingLife` / `WildlifeLife` sinh ra các bản ghi mà UI vẽ lại bằng seed (`Drawing.seed`, `Photo.seed` → painter nhận `WallDrawing`/`PinnedPhoto`, xem [ui-render.md](ui-render.md)) — app **không lưu file ảnh** cho phần này.

`Experience.kt` sở hữu ba thứ chữ ký "quan hệ": `Likes` (sở thích học được), `Rituals` (nghi thức chung, ví dụ bộ đếm `texts` tăng ở [HomeViewModel.kt:3391](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3391)), `Links` (liên tưởng). Đây là dữ liệu mà `BrainContext.world` và `Grounding.memoriesFor` đưa lên cho AI.

## Ranh giới

- Không import `ui/`, không import `ai/` (0 kết quả grep trên toàn `engine/`).
- Nội dung tĩnh (món ăn, địa điểm, loài) nằm ở [data/WorldCatalog.kt](../../../app/src/main/java/com/pipo/robot/data/WorldCatalog.kt#L10-L36), không nằm trong các file engine này — engine chỉ tra theo id.
- Test liên quan: [NibAndInventorTest.kt](../../../app/src/test/java/com/pipo/robot/engine/NibAndInventorTest.kt), [PetAndMysteryTest.kt](../../../app/src/test/java/com/pipo/robot/engine/PetAndMysteryTest.kt), [GroundedLifeTest.kt](../../../app/src/test/java/com/pipo/robot/engine/GroundedLifeTest.kt), [PhoneNotifsTest.kt](../../../app/src/test/java/com/pipo/robot/engine/PhoneNotifsTest.kt), [PhoneSearchAiTest.kt](../../../app/src/test/java/com/pipo/robot/engine/PhoneSearchAiTest.kt), [ScreenTimeTest.kt](../../../app/src/test/java/com/pipo/robot/engine/ScreenTimeTest.kt).
