# UI — màn hình phụ và mini-game

Bốn package phụ của `ui/`: màn hình ngoài phòng, khung game, widget chung, palette. Điểm đáng chú ý: **bốn file tự lấy repository**, không đi qua `HomeViewModel`.

## File chính — màn hình

- [Screens.kt:125](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L125) `JournalScreen`, [**:223**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L223) `CollectionScreen`, [**:455**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L455) `SettingsScreen`; widget riêng `ToggleRow` [**:424**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L424), `Section` [**:415**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L415), `Segmented` [**:432**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L432), `HourStepper` [**:445**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L445).
- [MapScreen.kt:96](../../../app/src/main/java/com/pipo/robot/ui/screens/MapScreen.kt#L96) `MapScreen`; [NibScreen.kt:52](../../../app/src/main/java/com/pipo/robot/ui/screens/NibScreen.kt#L52) `NibScreen`.
- [ui/common/Common.kt](../../../app/src/main/java/com/pipo/robot/ui/common/Common.kt#L41-L129) — `enum Glyph` [**:41**](../../../app/src/main/java/com/pipo/robot/ui/common/Common.kt#L41), `GlyphIcon` [**:45**](../../../app/src/main/java/com/pipo/robot/ui/common/Common.kt#L45), `DrawScope.drawGlyph` [**:49**](../../../app/src/main/java/com/pipo/robot/ui/common/Common.kt#L49), `RoundButton` [**:96**](../../../app/src/main/java/com/pipo/robot/ui/common/Common.kt#L96), `PipoTopBar` [**:106**](../../../app/src/main/java/com/pipo/robot/ui/common/Common.kt#L106), `relativeDay` [**:117**](../../../app/src/main/java/com/pipo/robot/ui/common/Common.kt#L117). Icon vẽ bằng path, không phải font icon.
- [ui/theme/Theme.kt:15](../../../app/src/main/java/com/pipo/robot/ui/theme/Theme.kt#L15) `PipoPalette`, [**:49**](../../../app/src/main/java/com/pipo/robot/ui/theme/Theme.kt#L49) `PipoTheme`.

## Màn hình tự ghi state và hook `:offline-ai`

`SettingsScreen` lấy repo ngay trong composable ([Screens.kt:457](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L457)) và toggle ghi thẳng: `edit { it.onlineAi = on }` ở [**:663**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L663), `edit { it.unityWorld = on }` ở [**:645**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L645). Các mục quyền Notification Access được ẩn tự động khi `PipoNotificationListener.isDeclared(ctx)` là `false` ([Screens.kt:588](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L588), [**:624-629**](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L624-L629)). Ngay phía trên mục Privacy, [Screens.kt:660](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L660) nhúng `com.pipo.offlineai.OfflineAiSettingsSection()` — thẻ này hiển thị cấu hình **Offline AI (LiteRT-LM)** và tự render thêm thẻ **Cập nhật ứng dụng (GitHub)** (`AppUpdateSettingsSection`, xem [offline-ai.md](offline-ai.md)).

Vì `HomeViewModel.onResume` mới là chỗ đọc lại settings ([HomeViewModel.kt:428](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L428)), cờ `onlineAi` đổi trong Settings **có độ trễ tới lần resume kế**. Riêng cấu hình Offline AI lưu trong `SharedPreferences` của `OfflineAiPrefs` và áp dụng ngay cho lượt chat kế tiếp.

## Game: điều hướng theo chuỗi, không registry

`GameHost(id, onExit)` ([GamesCommon.kt:255](../../../app/src/main/java/com/pipo/robot/ui/games/GamesCommon.kt#L255)) là một `when` trên chuỗi id — `rps`, `memory`, `reaction`, `flappy`, `shooter`, `cricket`, `pingpong`, `pattern`, còn lại rơi vào `TicTacToeGame`. Đường tới nó nằm ở [MainActivity.kt:76](../../../app/src/main/java/com/pipo/robot/MainActivity.kt#L76) với `screen == "game:<id>"`.

| id | Màn hình chơi | Mô phỏng engine |
| --- | --- | --- |
| `rps` / `reaction` | [RpsReaction.kt:78](../../../app/src/main/java/com/pipo/robot/ui/games/RpsReaction.kt#L78) / [**:160**](../../../app/src/main/java/com/pipo/robot/ui/games/RpsReaction.kt#L160) | `RpsMatch` [engine/RpsMatch.kt:26](../../../app/src/main/java/com/pipo/robot/engine/RpsMatch.kt#L26) |
| `memory` (và tic-tac-toe mặc định) | [MemoryTicTac.kt:55](../../../app/src/main/java/com/pipo/robot/ui/games/MemoryTicTac.kt#L55) / [**:187**](../../../app/src/main/java/com/pipo/robot/ui/games/MemoryTicTac.kt#L187) | `MemoryLevels` [engine/MemoryLevels.kt:7](../../../app/src/main/java/com/pipo/robot/engine/MemoryLevels.kt#L7) |
| `flappy` / `shooter` | [ArcadeGamesUi.kt:65](../../../app/src/main/java/com/pipo/robot/ui/games/ArcadeGamesUi.kt#L65) / [**:150**](../../../app/src/main/java/com/pipo/robot/ui/games/ArcadeGamesUi.kt#L150) | `FlappySim` / `ShooterSim` [engine/ArcadeGames.kt:12](../../../app/src/main/java/com/pipo/robot/engine/ArcadeGames.kt#L12) |
| `cricket` / `pingpong` | [SportGamesUi.kt:54](../../../app/src/main/java/com/pipo/robot/ui/games/SportGamesUi.kt#L54) / [**:249**](../../../app/src/main/java/com/pipo/robot/ui/games/SportGamesUi.kt#L249) | `CricketSim` / `PongSim` [engine/SportGames.kt:10](../../../app/src/main/java/com/pipo/robot/engine/SportGames.kt#L10) |
| `pattern` | [PatternGameUi.kt:51](../../../app/src/main/java/com/pipo/robot/ui/games/PatternGameUi.kt#L51) | `PatternRun` [engine/PatternRun.kt:10](../../../app/src/main/java/com/pipo/robot/engine/PatternRun.kt#L10) |
| `football` | [FootballGameUi.kt:48](../../../app/src/main/java/com/pipo/robot/ui/games/FootballGameUi.kt#L48) | `FootballSim` [engine/FootballSim.kt:14](../../../app/src/main/java/com/pipo/robot/engine/FootballSim.kt#L14) |

## Kit chung cho game

- `GamePipo(repo, gameId, voice)` ([GamesCommon.kt:66](../../../app/src/main/java/com/pipo/robot/ui/games/GamesCommon.kt#L66)), `MiniPipo` [**:200**](../../../app/src/main/java/com/pipo/robot/ui/games/GamesCommon.kt#L200), `GameScaffold` [**:220**](../../../app/src/main/java/com/pipo/robot/ui/games/GamesCommon.kt#L220), `PillButton` [**:235**](../../../app/src/main/java/com/pipo/robot/ui/games/GamesCommon.kt#L235), `GameOver` [**:243**](../../../app/src/main/java/com/pipo/robot/ui/games/GamesCommon.kt#L243).
- [GameLog.kt:15-40](../../../app/src/main/java/com/pipo/robot/ui/games/GameLog.kt#L15-L40) ghi kết quả vào state; phần thưởng truyền qua `HomeViewModel.gameSummary` [**:3881**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3881), lệnh mở game là `requestGame` [**:3893**](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3893).

## Quy ước riêng

- Cài đặt gốc mới dùng `ToggleRow`/`Segmented` trong `SettingsScreen` và field trong `PipoSettings` ([data/Models.kt:275](../../../app/src/main/java/com/pipo/robot/data/Models.kt#L275)).
- Cài đặt riêng của fork (AI offline, cập nhật GitHub) đặt trong module `:offline-ai` để tránh sửa nhiều trong `Screens.kt`.
