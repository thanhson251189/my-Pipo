# UI — màn hình phụ và mini-game

Bốn package phụ của `ui/`: màn hình ngoài phòng, khung game, widget chung, palette. Điểm đáng chú ý: **bốn file tự lấy repository**, không đi qua `HomeViewModel`.

## File chính — màn hình

- [Screens.kt:125](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L125) `JournalScreen`, [**:223**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L223) `CollectionScreen`, [**:455**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L455) `SettingsScreen`; widget riêng `ToggleRow` [**:424**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L424), `Section` [**:415**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L415), `Segmented` [**:432**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L432), `HourStepper` [**:445**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L445).
- [MapScreen.kt:96](../../../app/src/main/java/com/pipo/robot/ui/screens/MapScreen.kt#L96) `MapScreen`; [NibScreen.kt:52](../../../app/src/main/java/com/pipo/robot/ui/screens/NibScreen.kt#L52) `NibScreen`.
- [ui/common/Common.kt](../../../app/src/main/java/com/pipo/robot/ui/common/Common.kt#L41-L129) — `enum Glyph` [**:41**](../../../app/src/main/java/com/pipo/robot/ui/common/Common.kt#L41), `GlyphIcon` [**:45**](../../../app/src/main/java/com/pipo/robot/ui/common/Common.kt#L45), `DrawScope.drawGlyph` [**:49**](../../../app/src/main/java/com/pipo/robot/ui/common/Common.kt#L49), `RoundButton` [**:96**](../../../app/src/main/java/com/pipo/robot/ui/common/Common.kt#L96), `PipoTopBar` [**:106**](../../../app/src/main/java/com/pipo/robot/ui/common/Common.kt#L106), `relativeDay` [**:117**](../../../app/src/main/java/com/pipo/robot/ui/common/Common.kt#L117). Icon vẽ bằng path, không phải font icon.
- [ui/theme/Theme.kt:15](../../../app/src/main/java/com/pipo/robot/ui/theme/Theme.kt#L15) `PipoPalette`, [**:49**](../../../app/src/main/java/com/pipo/robot/ui/theme/Theme.kt#L49) `PipoTheme`.

## Màn hình tự ghi state

`SettingsScreen` lấy repo ngay trong composable ([Screens.kt:457](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L457)) và toggle ghi thẳng: `edit { it.onlineAi = on }` ở [**:660**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L660), `edit { it.unityWorld = on }` ở [**:643**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L643). Tương tự `MapScreen.kt:97` và `NibScreen.kt:53`. Tổng cộng 94 lần `repo.read`/`repo.mutate` trong `ui/`.

Vì `HomeViewModel.onResume` mới là chỗ đọc lại settings ([HomeViewModel.kt:428](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L428)), cờ đổi trong Settings **có độ trễ tới lần resume kế**. Đây là hành vi thật, không phải bug tẩu tán — nhưng phải nhớ khi nối AI offline vào một toggle mới.

## Game: điều hướng theo chuỗi, không registry

`GameHost(id, onExit)` ([GamesCommon.kt:255](../../../app/src/main/java/com/pipo/robot/ui/games/GamesCommon.kt#L255)) là một `when` trên chuỗi id — `rps`, `memory`, `reaction`, `flappy`, `shooter`, `cricket`, `pingpong`, `pattern`, còn lại rơi vào `TicTacToeGame`.Đường tới nó nằm ở [MainActivity.kt:76](../../../app/src/main/java/com/pipo/robot/MainActivity.kt#L76) với `screen == "game:<id>"`.

| id | Màn hình chơi | Mô phỏng engine |
| --- | --- | --- |
| `rps` / `reaction` | [RpsReaction.kt:78](../../../app/src/main/java/com/pipo/robot/ui/games/RpsReaction.kt#L78) / [**:160**](../../../app/src/main/java/com/pipo/robot/ui/games/RpsReaction.kt#L160) | `RpsMatch` [engine/RpsMatch.kt:26](../../../app/src/main/java/com/pipo/robot/engine/RpsMatch.kt#L26) |
| `memory` (và tic-tac-toe mặc định) | [MemoryTicTac.kt:55](../../../app/src/main/java/com/pipo/robot/ui/games/MemoryTicTac.kt#L55) / [**:187**](../../../app/src/main/java/com/pipo/robot/ui/games/MemoryTicTac.kt#L187) | `MemoryLevels` [engine/MemoryLevels.kt:7](../../../app/src/main/java/com/pipo/robot/engine/MemoryLevels.kt#L7) |
| `flappy` / `shooter` | [ArcadeGamesUi.kt:65](../../../app/src/main/java/com/pipo/robot/ui/games/ArcadeGamesUi.kt#L65) / [**:150**](../../../app/src/main/java/com/pipo/robot/ui/games/ArcadeGamesUi.kt#L150) | `FlappySim` / `ShooterSim` [engine/ArcadeGames.kt:12](../../../app/src/main/java/com/pipo/robot/engine/ArcadeGames.kt#L12) |
| `cricket` / `pingpong` | [SportGamesUi.kt:54](../../../app/src/main/java/com/pipo/robot/ui/games/SportGamesUi.kt#L54) / [**:249**](../../../app/src/main/java/com/pipo/robot/ui/games/SportGamesUi.kt#L249) | `CricketSim` / `PongSim` [engine/SportGames.kt:10](../../../app/src/main/java/com/pipo/robot/engine/SportGames.kt#L10) |
| `pattern` | [PatternGameUi.kt:51](../../../app/src/main/java/com/pipo/robot/ui/games/PatternGameUi.kt#L51) | `PatternRun` [engine/PatternRun.kt:10](../../../app/src/main/java/com/pipo/robot/engine/PatternRun.kt#L10) |
| `football` | [FootballGameUi.kt:48](../../../app/src/main/java/com/pipo/robot/ui/games/FootballGameUi.kt#L48) | `FootballSim` [engine/FootballSim.kt:14](../../../app/src/main/java/com/pipo/robot/engine/FootballSim.kt#L14) |

Thêm game mới = thêm nhánh `when` ở `GameHost` + một hàm composable, không có file đăng ký tập trung.

## Kit chung cho game

- `GamePipo(repo, gameId, voice)` ([GamesCommon.kt:66](../../../app/src/main/java/com/pipo/robot/ui/games/GamesCommon.kt#L66)) — Pipo thu nhỏ trong màn hình game; dựng qua `rememberGamePipo` [**:188**](../../../app/src/main/java/com/pipo/robot/ui/games/GamesCommon.kt#L188) bằng `PipoRepository.get(ctx)` + `PipoVoice(ctx)`.
- `MiniPipo` [**:200**](../../../app/src/main/java/com/pipo/robot/ui/games/GamesCommon.kt#L200) gọi thẳng `drawPipo` từ [ui-render.md](ui-render.md) — tức game dùng chung painter với phòng.
- `GameScaffold` [**:220**](../../../app/src/main/java/com/pipo/robot/ui/games/GamesCommon.kt#L220), `PillButton` [**:235**](../../../app/src/main/java/com/pipo/robot/ui/games/GamesCommon.kt#L235), `GameOver` [**:243**](../../../app/src/main/java/com/pipo/robot/ui/games/GamesCommon.kt#L243).
- [GameLog.kt:15-40](../../../app/src/main/java/com/pipo/robot/ui/games/GameLog.kt#L15-L40) — `Result` handed off in-memory qua `consume()` [**:19**](../../../app/src/main/java/com/pipo/robot/ui/games/GameLog.kt#L19); `record(repo, game, pipoWon, …)` [**:25**](../../../app/src/main/java/com/pipo/robot/ui/games/GameLog.kt#L25) thắng/thua → streak [**:33-36**](../../../app/src/main/java/com/pipo/robot/ui/games/GameLog.kt#L33-L36), `profile.favoriteGame` [**:37**](../../../app/src/main/java/com/pipo/robot/ui/games/GameLog.kt#L37), và ký ức `MemoryType.GAME` [**:40**](../../../app/src/main/java/com/pipo/robot/ui/games/GameLog.kt#L40). Pipo **chơi để thắng thật**: phần thưởng truyền qua `HomeViewModel.gameSummary` [**:3867**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3867), còn lệnh mở game là `requestGame` [**:3879**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3879).

## Quy ước riêng

- Muốn một cài đặt mới có UI: dùng `ToggleRow`/`Segmented` trong `SettingsScreen`, field nằm trong `PipoSettings` ([data/Models.kt:275](../../../app/src/main/java/com/pipo/robot/data/Models.kt#L275)) với giá trị mặc định — `sanitize()` chạy mỗi lần load sẽ chữa giá trị ngoài phạm vi.
- Text giải thích cho người dùng ở `SettingsScreen` dài và nói rõ điều gì được gửi đi cho AI (ví dụ [Screens.kt:653,661](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L653)) — nếu thêm AI offline, viết dòng mới trung thực về việc dữ liệu không rời máy.
