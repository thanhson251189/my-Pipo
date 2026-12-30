# Data — state và lưu trữ

Toàn bộ đời sống của Pipo là **một object Kotlin serialize thành một file JSON**, không Room, không SQLite.

## File chính

- [Models.kt:317](../../../app/src/main/java/com/pipo/robot/data/Models.kt#L317) — `const val CURRENT_SCHEMA = 2`.
- [Models.kt:320-336](../../../app/src/main/java/com/pipo/robot/data/Models.kt#L320-L336) — `@Serializable data class PipoState`: `schema`, `idCounter`, `seed`, `profile`, `mood`, `memories`, `world`, `activity`, `projects`, `notifications`, `journal`, `events`, `settings`, `games`, `cooldowns`, `counters`.
- [Models.kt:24](../../../app/src/main/java/com/pipo/robot/data/Models.kt#L24) `PipoProfile`, [**:47**](../../../app/src/main/java/com/pipo/robot/data/Models.kt#L47) `PipoMood`, [**:71**](../../../app/src/main/java/com/pipo/robot/data/Models.kt#L71) `PipoMemory`, [**:104**](../../../app/src/main/java/com/pipo/robot/data/Models.kt#L104) `PipoWorld`, [**:155**](../../../app/src/main/java/com/pipo/robot/data/Models.kt#L155) `PipoActivity`, [**:275**](../../../app/src/main/java/com/pipo/robot/data/Models.kt#L275) `PipoSettings`.
- [LifeModels.kt:32](../../../app/src/main/java/com/pipo/robot/data/LifeModels.kt#L32) `PetState`, [**:61**](../../../app/src/main/java/com/pipo/robot/data/LifeModels.kt#L61) `TripState`, [**:120**](../../../app/src/main/java/com/pipo/robot/data/LifeModels.kt#L120) `Drawing`, [**:134**](../../../app/src/main/java/com/pipo/robot/data/LifeModels.kt#L134) `Photo`, [**:167**](../../../app/src/main/java/com/pipo/robot/data/LifeModels.kt#L167) `MysteryState` — mảng "đời sống bên ngoài bốn bức tường" của schema 2.
- [PipoRepository.kt:23-116](../../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L23-L116) — singleton và I/O.
- [Migrations.kt:15-34](../../../app/src/main/java/com/pipo/robot/data/Migrations.kt#L15-L34) — nâng cấp v1 → v2.

## State vs nội dung tĩnh

| File | Loại | Bằng chứng |
| --- | --- | --- |
| `Models.kt`, `LifeModels.kt` | State **được lưu** (`@Serializable`) | [LifeModels.kt:3-8](../../../app/src/main/java/com/pipo/robot/data/LifeModels.kt#L3-L8) |
| `Catalog.kt` | Bảng nội dung cứng trong code, tra theo id | [Catalog.kt:19](../../../app/src/main/java/com/pipo/robot/data/Catalog.kt#L19) `ItemDef`, [**:53**](../../../app/src/main/java/com/pipo/robot/data/Catalog.kt#L53) `object Catalog` |
| `WorldCatalog.kt` | Bảng tĩnh cho thế giới ngoài | [**:10**](../../../app/src/main/java/com/pipo/robot/data/WorldCatalog.kt#L10) `Place`, [**:36**](../../../app/src/main/java/com/pipo/robot/data/WorldCatalog.kt#L36) `Places`, [**:99**](../../../app/src/main/java/com/pipo/robot/data/WorldCatalog.kt#L99) `Npcs`, [**:157**](../../../app/src/main/java/com/pipo/robot/data/WorldCatalog.kt#L157) `Foods`, [**:213**](../../../app/src/main/java/com/pipo/robot/data/WorldCatalog.kt#L213) `Wildlife` |

Comment đầu [LifeModels.kt:5-8](../../../app/src/main/java/com/pipo/robot/data/LifeModels.kt#L5-L8) ghi rõ quy tắc thiết kế: *"Everything here is owned by the deterministic engine. The AI never writes any of it."* — thêm field cho AI offline vào đây là phá quy tắc đó.

## Repository: hợp đồng truy cập

- Đường dẫn: `File(ctx.filesDir, "pipo_state.json")`, lazy singleton double-checked `@Volatile` ([PipoRepository.kt:110-115](../../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L110-L115)).
- Chỉ 2 cổng ra ngoài, cả hai bọc trong `synchronized(lock)`: `read {}` ([**:68**](../../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L68)) và `mutate(notify, save) {}` ([**:71-76**](../../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L71-L76)).
- `version: StateFlow<Long>` tăng mỗi lần mutate có `notify = true` ([**:30-32**](../../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L30-L32), [**:73**](../../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L73)); tick tần suất cao truyền `notify = false` để không đánh thức UI.
- Ghi **debounce 1500 ms** ([**:78-84**](../../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L78-L84)); `saveNow()` ([**:88-91**](../../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L88-L91)) bỏ qua debounce, dùng khi app rời foreground ([PipoApp.kt:23](../../../app/src/main/java/com/pipo/robot/PipoApp.kt#L23)) và khi worker chạy xong ([PipoWorker.kt:61](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L61)).
- Ghi nguyên tử: temp file + `renameTo`, nếu rename fail thì ghi thẳng rồi xoá tmp ([**:93-102**](../../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L93-L102)).

## Load, migration, tự chữa

`load()` ([PipoRepository.kt:34-51](../../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L34-L51)) có 3 nhánh:

1. Chưa có file → `newState()` ([**:53-66**](../../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L53-L66)) gieo `createdAt`, `Personality.newTraits`, hoạt động `SLEEP`, `PetEngine.newTraits`.
2. `schema < CURRENT_SCHEMA` → **copy** file cũ thành `pipo_state.v<n>.bak.json` ([**:40**](../../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L40)) rồi mới migrate. Mục tiêu ghi ngay comment: nâng cấp không bao giờ được mất Pipo.
3. Decode lỗi → copy thành `pipo_state.corrupt.json` và bắt đầu lại, **không crash** ([**:46-50**](../../../app/src/main/java/com/pipo/robot/data/PipoRepository.kt#L46-L50)).

`Migrations.migrate` ([Migrations.kt:15-34](../../../app/src/main/java/com/pipo/robot/data/Migrations.kt#L15-L34)) chỉ có đúng một bước v1→v2: biến counter `"drawings"` cũ thành `Drawing` thật, và **trì hoãn** việc nhận Nib để Pipo đời trước "gặp Nib trong cốt truyện". `sanitize()` ([**:37-56**](../../../app/src/main/java/com/pipo/robot/data/Migrations.kt#L37-L56)) chạy ở **mọi** lần load, chặn `coins` âm, `trip` rác, `pantry` quá 24 món, `drawings` > 60, `photos` > 80, `mystery.stage` ngoài 0..5, ref đồ vật treo — tức save file sửa tay không làm app hỏng.

## `RealWeather` — ngoại lệ có mạng

[RealWeather.kt:19-56](../../../app/src/main/java/com/pipo/robot/data/RealWeather.kt#L19-L56): 2 HTTP call (`ipwho.is` [**:41**](../../../app/src/main/java/com/pipo/robot/data/RealWeather.kt#L41), `open-meteo.com` [**:46**](../../../app/src/main/java/com/pipo/robot/data/RealWeather.kt#L46)), vị trí cache 24 h trong SharedPreferences `"pipo_weather"` ([**:20**](../../../app/src/main/java/com/pipo/robot/data/RealWeather.kt#L20), [**:40**](../../../app/src/main/java/com/pipo/robot/data/RealWeather.kt#L40)), cách 30 phút mới refresh ([**:21**](../../../app/src/main/java/com/pipo/robot/data/RealWeather.kt#L21), [**:35**](../../../app/src/main/java/com/pipo/robot/data/RealWeather.kt#L35)), toàn bộ bọc `runCatching` nên không bao giờ ném. Header [**:17**](../../../app/src/main/java/com/pipo/robot/data/RealWeather.kt#L17): mất mạng thì khí hậu riêng của Pipo (`WeatherEngine`) tự chạy.

## Ranh giới

- **Không** serialize thêm thứ gì cần dung lượng lớn vào `PipoState`: cả state là một chuỗi JSON ghi lại nguyên vẹn mỗi 1.5 s debounce.
- Engine không import repository — nó nhận `PipoState` trực tiếp. AI offline cũng nên theo cùng quy tắc: nhận context, không tự mở file save.
- Test: [MigrationTest.kt](../../../app/src/test/java/com/pipo/robot/data/MigrationTest.kt), [WorldExportTest.kt](../../../app/src/test/java/com/pipo/robot/data/WorldExportTest.kt).
