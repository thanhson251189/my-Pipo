# Platform — notification, device admin, quyền Android

Ba package mỏng (233 dòng) bọc toàn bộ chỗ app chạm hệ thống: worker đẩy notification, device admin khoá màn hình, và lớp gọi API điện thoại thật.

## File chính

- [notify/PipoWorker.kt:34](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L34) — `class PipoWorker : CoroutineWorker`; [**:43-69**](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L43-L69) `runOnce`; [**:81-93**](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L81-L93) `NotificationActionReceiver`.
- [notify/Notifier.kt:20](../../../app/src/main/java/com/pipo/robot/notify/Notifier.kt#L20) — `canPost` [**:34**](../../../app/src/main/java/com/pipo/robot/notify/Notifier.kt#L34), `post` [**:51**](../../../app/src/main/java/com/pipo/robot/notify/Notifier.kt#L51), `EXTRA_ACTION` [**:24**](../../../app/src/main/java/com/pipo/robot/notify/Notifier.kt#L24).
- [notify/PipoNotificationListener.kt:25](../../../app/src/main/java/com/pipo/robot/notify/PipoNotificationListener.kt#L25) — tai nghe notification của app khác.
- [phone/Phone.kt:47](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L47) `PhoneAwareness`, [**:76**](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L76) `PhoneActions` (`execute` [**:356**](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L356)), `PhoneState` [**:37**](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L37).
- [lock/PipoLock.kt:24](../../../app/src/main/java/com/pipo/robot/lock/PipoLock.kt#L24) — `canLock` [**:28-29**](../../../app/src/main/java/com/pipo/robot/lock/PipoLock.kt#L28-L29), `lockNow` [**:46**](../../../app/src/main/java/com/pipo/robot/lock/PipoLock.kt#L46), `matches` [**:58**](../../../app/src/main/java/com/pipo/robot/lock/PipoLock.kt#L58); [**:71**](../../../app/src/main/java/com/pipo/robot/lock/PipoLock.kt#L71) `PipoDeviceAdmin` (rỗng, chỉ để khai báo).

## Notification: engine quyết, platform phát

`PipoWorker.schedule` đặt `PeriodicWorkRequestBuilder<PipoWorker>(1, TimeUnit.HOURS)` với ràng buộc pin không yếu, unique work `"pipo_life"` ([PipoWorker.kt:72-75](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L72-L75)); gọi một lần từ [PipoApp.kt:17](../../../app/src/main/java/com/pipo/robot/PipoApp.kt#L17).

Thứ tự trong `runOnce` ([PipoWorker.kt:43-69](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L43-L69)) — chú ý **mọi quyết định nằm trong engine**:

1. Bỏ qua nếu app đang foreground ([**:48**](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L48) đọc `PipoApp.foreground`, guard [**:36**](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L36)).
2. `repo.mutate { Simulator.catchUp(...) }` [**:51**](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L51) → `MoodEngine.derive` [**:52**](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L52) — đời sống chạy tiếp khi app bị đóng.
3. `NotificationPolicy.decide` [**:55**](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L55) — giờ im lặng, trần/ngày, khoảng cách tối thiểu (xem [engine-conversation.md](engine-conversation.md)).
4. Ghi `NotificationRecord` vào state, cắt list còn 60 ([**:56-59**](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L56-L59)), rồi `saveNow()` [**:61**](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L61) và chỉ sau cùng mới `Notifier.post` [**:67**](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L67).

Nhấn "NOT NOW" → `NotificationActionReceiver` trừ sociability và ghi ký ức ([PipoWorker.kt:81-93](../../../app/src/main/java/com/pipo/robot/notify/PipoWorker.kt#L81-L93)) — phản ứng của bạn thực sự đổi tính cách anh ta.

## Notification của app khác: chỉ lấy nhãn app

`PipoNotificationListener` từng khai báo `BIND_NOTIFICATION_LISTENER_SERVICE` ([AndroidManifest.xml:96-107](../../../app/src/main/AndroidManifest.xml#L96-L107)) nhưng đã được gỡ (comment bỏ) ở bản fork để APK sideload không bị Google Play Protect chặn cứng (Enhanced Fraud Protection). `isDeclared(ctx)` ([PipoNotificationListener.kt:67-70](../../../app/src/main/java/com/pipo/robot/notify/PipoNotificationListener.kt#L67-L70)) kiểm tra service trong manifest và `hasAccess(ctx)` ([**:72**](../../../app/src/main/java/com/pipo/robot/notify/PipoNotificationListener.kt#L72)) trả về `false` sớm khi đã gỡ; `PhoneActions.nowPlaying` cũng bỏ qua sớm để không mở trang cài đặt trống ([Phone.kt:279](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L279)). Khi được bật lại, nó chỉ đẩy lên bus cặp `(app, kind)` ([PipoNotificationListener.kt:42-44](../../../app/src/main/java/com/pipo/robot/notify/PipoNotificationListener.kt#L42-L44), [**:64**](../../../app/src/main/java/com/pipo/robot/notify/PipoNotificationListener.kt#L64)) rồi bỏ nội dung.

## `Phone.kt` bọc API thật, không phải mô phỏng

`PhoneAwareness` lấy system service trực tiếp: `CameraManager` [**:77**](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L77), `AudioManager` [**:78**](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L78), `PackageManager` [**:79**](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L79); đèn pin `setTorchMode` [**:105**](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L105); media key `dispatchMediaKeyEvent` [**:169**](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L169); độ sáng `Settings.System.putInt` [**:305**](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L305); DND `setInterruptionFilter` [**:323**](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L323); hẹn giờ/báo thức và `ACTION_DIAL` [**:399-421**](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L399-L421).

Điểm thiết kế đáng chú ý cho AI offline: thay vì thực thi bừa, mỗi API cần quyền mà thất bại thì **ghi lại quyền còn thiếu** vào `needsAccess` ([Phone.kt:222](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L222), đặt ở [**:279,290,316**](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L279)) để UI hướng dẫn người dùng bật. `PhoneActions.execute(PhoneRequest)` nhận lệnh đã qua `LocalBrain`, không nhận chuỗi tự do — xem [engine-life.md](engine-life.md).

## `PipoLock` — device admin

`canLock` = `isAdminActive` ([PipoLock.kt:28-29](../../../app/src/main/java/com/pipo/robot/lock/PipoLock.kt#L28-L29)); enroll qua `ACTION_ADD_DEVICE_ADMIN` [**:36-38**](../../../app/src/main/java/com/pipo/robot/lock/PipoLock.kt#L36-L38); `lockNow` gọi `DevicePolicyManager.lockNow()` [**:46-52**](../../../app/src/main/java/com/pipo/robot/lock/PipoLock.kt#L46-L52). Receiver khai báo ở [AndroidManifest.xml:119-129](../../../app/src/main/AndroidManifest.xml#L119-L129). Caller: [voice/PipoVoiceService.kt:190](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L190), [HomeViewModel.kt:3451,3459](../../../app/src/main/java/com/pipo/robot/ui/home/HomeViewModel.kt#L3451), [Screens.kt:563-584](../../../app/src/main/java/com/pipo/robot/ui/screens/Screens.kt#L563-L584).

## Ranh giới (và hai vòng cần biết)

- Bốn package này **không** import `com.pipo.robot.ui` hay `com.pipo.robot.ai` — đã grep, 0 kết quả.
- Nhưng chúng chéo nhau: `voice ↔ lock` ([PipoVoiceService.kt:33](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L33) ↔ [PipoLock.kt:9](../../../app/src/main/java/com/pipo/robot/lock/PipoLock.kt#L9)) và `phone → notify` ([Phone.kt:33](../../../app/src/main/java/com/pipo/robot/phone/Phone.kt#L33)).
- `Notifier` và `PipoVoiceService` import `MainActivity` (package gốc, không phải `ui/`): [Notifier.kt:15](../../../app/src/main/java/com/pipo/robot/notify/Notifier.kt#L15), [PipoVoiceService.kt:30](../../../app/src/main/java/com/pipo/robot/voice/PipoVoiceService.kt#L30).
- Quyền khai báo gọn: `RECORD_AUDIO`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE_MICROPHONE`, `SYSTEM_ALERT_WINDOW`, `INTERNET`, `SET_ALARM`, `WRITE_SETTINGS`, `ACCESS_NOTIFICATION_POLICY` ([AndroidManifest.xml:6-26](../../../app/src/main/AndroidManifest.xml#L6-L26)). **Không có** quyền đọc SMS/danh bạ/vị trí GPS.
