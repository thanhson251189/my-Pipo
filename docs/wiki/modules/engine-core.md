# Engine — vòng mô phỏng và tự chủ

Ba file (~1180 dòng) dựng nên "người thật" của Pipo: thời gian, tính cách, tâm trạng, và quyết định tự làm gì tiếp theo. Đây là **nguồn sự thật** mà tầng AI chỉ được phép diễn đạt lại.

## File chính

- [CoreEngines.kt:21-23](../../../app/src/main/java/com/pipo/robot/engine/CoreEngines.kt#L21-L23) — `HOUR`, `MINUTE`, `DAY`; [**:27**](../../../app/src/main/java/com/pipo/robot/engine/CoreEngines.kt#L27) `isNight(hour)`; [**:33**](../../../app/src/main/java/com/pipo/robot/engine/CoreEngines.kt#L33) `enum Trait` (10 nét tính cách).
- [CoreEngines.kt:35](../../../app/src/main/java/com/pipo/robot/engine/CoreEngines.kt#L35) `Personality` — gieo và tiến hoá nét tính cách.
- [CoreEngines.kt:85](../../../app/src/main/java/com/pipo/robot/engine/CoreEngines.kt#L85) `Env` — môi trường một tick (giờ, đêm, thời tiết…).
- [CoreEngines.kt:95](../../../app/src/main/java/com/pipo/robot/engine/CoreEngines.kt#L95) `MoodEngine` — `tick` và `derive` tâm trạng.
- [CoreEngines.kt:181](../../../app/src/main/java/com/pipo/robot/engine/CoreEngines.kt#L181) `Chronicle` — chữ ký chung cho ký ức + journal.
- [Simulator.kt:20-22](../../../app/src/main/java/com/pipo/robot/engine/Simulator.kt#L20-L22) — `object Simulator`, `STEP = 40 * MINUTE`, `MAX_CATCH_UP = 3 * DAY`.
- [Simulator.kt:69](../../../app/src/main/java/com/pipo/robot/engine/Simulator.kt#L69) `catchUp(s, now, rng): Report` — **vòng lặp trung tâm**.
- [BehaviorEngine.kt:67](../../../app/src/main/java/com/pipo/robot/engine/BehaviorEngine.kt#L67) `BehaviorEngine` — [**:189**](../../../app/src/main/java/com/pipo/robot/engine/BehaviorEngine.kt#L189) `choose`, [**:253**](../../../app/src/main/java/com/pipo/robot/engine/BehaviorEngine.kt#L253) `start`, [**:289**](../../../app/src/main/java/com/pipo/robot/engine/BehaviorEngine.kt#L289) `complete`, [**:596**](../../../app/src/main/java/com/pipo/robot/engine/BehaviorEngine.kt#L596) `describe`.

## Vòng catchUp chạy thế nào

Không có loop per-frame cho mô phỏng. Pipo **bù đắp thời gian đã trôi qua** theo bước 40 phút, tối đa 3 ngày ([Simulator.kt:21-22](../../../app/src/main/java/com/pipo/robot/engine/Simulator.kt#L21-L22)), rồi ghi lại `s.lastSimulatedAt`. Trong mỗi bước nó gọi `MoodEngine.tick`, `PetEngine.offlineStep`, và bộ ba `BehaviorEngine.choose` / `start` / `complete`.

Hai chỗ gọi `catchUp` trong production:

| Chỗ gọi | Bối cảnh |
| --- | --- |
| [HomeViewModel.kt:445](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L445) | Mở app / resume — kèm `MoodEngine.derive` ngay sau đó [**:446**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L446) |
| [PipoWorker.kt:51](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L51) | Worker mỗi 1 giờ, để đời sống chạy khi app bị đóng |

## Tự chủ thật nằm ở đâu

`BehaviorEngine.choose` chọn `ActivityType` từ `Env` + tính cách + nhu cầu; `start` dựng hoạt động (đài, bếp, bàn làm việc, trốn trong thùng — xem `enum Station`/`ActivityType` ở [Models.kt:116-118](../../../app/src/main/java/com/pipo/robot/data/Models.kt#L116-L118)); `complete` trả về `List<Outcome>` — phần thưởng, ký ức, journal entry. Kết quả **tất định theo seed**: `PipoState.seed` ([Models.kt:323](../../../app/src/main/java/com/pipo/robot/data/Models.kt#L323)) và `Random` luôn truyền từ ngoài vào, không có `Random()` ẩn bên trong.

Loop hình ảnh (60 fps) là chuyện riêng của UI — `HomeViewModel.frame` ([HomeViewModel.kt:616](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L616)) — chỉ đọc state engine đã quyết.

## Ai dùng `Chronicle`

`Chronicle` là điểm ghi ký ức/journal duy nhất: **16/31 file** trong `engine/` tham chiếu nó (ArcadeGames, Artifacts, BehaviorEngine, Conversation, Experience, Grounding, Inventor, Life, Mystery, NibLife, PetEngine, PhoneLife, Simulator, Sports, Trips, WorldEngine). Muốn một model AI offline "kể lại" một sự kiện, hãy để engine ghi qua `Chronicle`, đừng để AI tự ghi.

## Ranh giới và chỗ cấm

- `engine/` **không import** `com.pipo.robot.ui` hay `com.pipo.robot.ai` — đã grep, 0 kết quả trên cả 31 file. Thêm import ngược chiều vào engine là phá vỡ kiến trúc.
- Engine không chạm `PipoRepository`: hàm engine nhận `PipoState` trực tiếp, ví dụ [BehaviorEngine.kt:289](../../../app/src/main/java/com/pipo/robot/engine/BehaviorEngine.kt#L289). Chỉ UI/worker gọi repository.
- `engine/` phụ thuộc `data/` ở mức rộng (173 dòng import) — chủ yếu là các enum/model, không phải I/O.

## Lệnh đặc thù

Engine là nơi test dày nhất repo: 23/38 file test trong `app/src/test/` nhắm vào `engine/`, gồm cả [LongLifeSimulationTest.kt](../../../app/src/test/java/com/pipo/robot/engine/LongLifeSimulationTest.kt) chạy mô phỏng dài ngày. Chạy riêng:

```bash
./gradlew :app:testDebugUnitTest --tests "com.pipo.robot.engine.*"
```
