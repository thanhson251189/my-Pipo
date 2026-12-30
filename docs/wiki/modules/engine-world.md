# Engine — thế giới bên ngoài và mini-game

Pipo ra phố, phòng có thời tiết/lễ hội, và các mô phỏng game tất định. Nhóm file này tách rõ làm hai loại: **nội dung đời sống** (được engine-core gọi) và **mô phỏng game độc lập** (chỉ UI gọi).

## File chính — thế giới

- [Trips.kt:32](../../../app/src/main/java/com/pipo/robot/engine/Trips.kt#L32) `Trips` — [**:25**](../../../app/src/main/java/com/pipo/robot/engine/Trips.kt#L25) `TripIdea`, [**:218**](../../../app/src/main/java/com/pipo/robot/engine/Trips.kt#L218) `best(s, env, now)`.
- [WorldEngine.kt](../../../app/src/main/java/com/pipo/robot/engine/WorldEngine.kt#L17-L98) — `Pranks` [**:17**](../../../app/src/main/java/com/pipo/robot/engine/WorldEngine.kt#L17), `Discovery` [**:40**](../../../app/src/main/java/com/pipo/robot/engine/WorldEngine.kt#L40), `Projects` [**:98**](../../../app/src/main/java/com/pipo/robot/engine/WorldEngine.kt#L98).
- [WeatherEngine.kt:30](../../../app/src/main/java/com/pipo/robot/engine/WeatherEngine.kt#L30) `WeatherEngine` — `enum Weather` [**:6**](../../../app/src/main/java/com/pipo/robot/engine/WeatherEngine.kt#L6), `WeatherNow` [**:8**](../../../app/src/main/java/com/pipo/robot/engine/WeatherEngine.kt#L8), `describe` [**:82**](../../../app/src/main/java/com/pipo/robot/engine/WeatherEngine.kt#L82).
- [Festivals.kt](../../../app/src/main/java/com/pipo/robot/engine/Festivals.kt#L6-L117) — `enum Festival` [**:6**](../../../app/src/main/java/com/pipo/robot/engine/Festivals.kt#L6), `Festivals` [**:16**](../../../app/src/main/java/com/pipo/robot/engine/Festivals.kt#L16), `enum Season` [**:115**](../../../app/src/main/java/com/pipo/robot/engine/Festivals.kt#L115), `Seasons` [**:117**](../../../app/src/main/java/com/pipo/robot/engine/Festivals.kt#L117).
- [Talks.kt:19](../../../app/src/main/java/com/pipo/robot/engine/Talks.kt#L19) `Talks` — hội thoại NPC khi đi phố.
- [Sports.kt](../../../app/src/main/java/com/pipo/robot/engine/Sports.kt#L10-L16) — `enum Sport` [**:10**](../../../app/src/main/java/com/pipo/robot/engine/Sports.kt#L10), `Sports` [**:16**](../../../app/src/main/java/com/pipo/robot/engine/Sports.kt#L16).

## File chính — mini-game (tất định, không state ngoài)

| File | Lớp mô phỏng | Dòng |
| --- | --- | --- |
| `ArcadeGames.kt` | `FlappySim` / `ShooterSim` / `ArcadePractice` | [**:12**](../../../app/src/main/java/com/pipo/robot/engine/ArcadeGames.kt#L12) / [**:68**](../../../app/src/main/java/com/pipo/robot/engine/ArcadeGames.kt#L68) / [**:146**](../../../app/src/main/java/com/pipo/robot/engine/ArcadeGames.kt#L146) |
| `SportGames.kt` | `CricketSim` / `PongSim` | [**:10**](../../../app/src/main/java/com/pipo/robot/engine/SportGames.kt#L10) / [**:146**](../../../app/src/main/java/com/pipo/robot/engine/SportGames.kt#L146) |
| `FootballSim.kt` | `FootballSim` | [**:14**](../../../app/src/main/java/com/pipo/robot/engine/FootballSim.kt#L14) |
| `RpsMatch.kt` | `RpsMatch` (máy trạng thái 6 pha) | [**:26**](../../../app/src/main/java/com/pipo/robot/engine/RpsMatch.kt#L26), `RpsPhase` [**:13**](../../../app/src/main/java/com/pipo/robot/engine/RpsMatch.kt#L13) |
| `PatternRun.kt` | `PatternRun` (Simon-style) | [**:10**](../../../app/src/main/java/com/pipo/robot/engine/PatternRun.kt#L10) |
| `MemoryLevels.kt` | `MemoryLevels` — cỡ bàn theo cấp độ | [**:7**](../../../app/src/main/java/com/pipo/robot/engine/MemoryLevels.kt#L7) |

## Hai nhóm có khách hàng khác nhau

`HomeViewModel` import hơn 20 symbol engine ([ui-home.md](ui-home.md)), nhưng **không** import 6 file mô phỏng game ở trên — chúng được khởi tạo thẳng từ UI game, ví dụ `FlappySim` ở [ArcadeGamesUi.kt:68](../../../app/src/main/java/com/pipo/robot/ui/games/ArcadeGamesUi.kt#L68) hay `RpsMatch` ở [RpsReaction.kt:86](../../../app/src/main/java/com/pipo/robot/ui/games/RpsReaction.kt#L86). Vì vậy mô phỏng game là chỗ an toàn nhất để thử nghiệm: đổi chúng không đụng vòng đời của Pipo.

Ngược lại, `Festivals` và `WeatherEngine` được cả UI render (`FestivalPainter`, `OutsidePainter`) lẫn engine-core dùng.

## Tính tất định

Mọi mô phỏng nhận `seed` trong constructor — `CricketSim(seed: Int, pipoSkill: Float)` [SportGames.kt:10](../../../app/src/main/java/com/pipo/robot/engine/SportGames.kt#L10), `FootballSim(seed: Int, …)` [FootballSim.kt:14](../../../app/src/main/java/com/pipo/robot/engine/FootballSim.kt#L14), `PatternRun(rng, pipoRecall, pads)` [PatternRun.kt:10](../../../app/src/main/java/com/pipo/robot/engine/PatternRun.kt#L10). `RpsMatch` thậm chí nhận `picker: (List<RpsHand>) -> RpsHand` ([RpsMatch.kt:26](../../../app/src/main/java/com/pipo/robot/engine/RpsMatch.kt#L26)) để test cấy chiến lược chọn tay của Pipo — đây chính là chỗ một bộ não AI tương lai có thể cắm vào để chơi oẳn tù tì mà không sửa UI.

`WeatherEngine` cũng tự sinh thời tiết theo seed cho khí hậu trong phòng; chỉ khi có mạng thì `RealWeather` mới ghi đè (`WeatherEngine.live`) — xem [data.md](data.md#realweather--ngoại-lệ-có-mạng).

## Ranh giới

- `Trips` được engine-core gọi trong `Simulator` và từ lệnh chat `COME_HOME` ([HomeViewModel.kt:3395](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3395)).
- `Projects` (WorldEngine) đọc bảng blueprint tĩnh `ProjectDef` ([Catalog.kt:40](../../../app/src/main/java/com/pipo/robot/data/Catalog.kt#L40)) — không tự thêm item mới vào save.
- Test: [FootballSimTest.kt](../../../app/src/test/java/com/pipo/robot/engine/FootballSimTest.kt), [RpsMatchTest.kt](../../../app/src/test/java/com/pipo/robot/engine/RpsMatchTest.kt), [PatternRunTest.kt](../../../app/src/test/java/com/pipo/robot/engine/PatternRunTest.kt), [WorldLifeTest.kt](../../../app/src/test/java/com/pipo/robot/engine/WorldLifeTest.kt). `Trips` không có file test riêng nhưng được 8 file test khác gọi thẳng, gồm `Trips.forUser` ở [ForestHillsTest.kt:34-37](../../../app/src/test/java/com/pipo/robot/engine/ForestHillsTest.kt#L34-L37).
