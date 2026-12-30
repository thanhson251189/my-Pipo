# my-Pipo — Repo Wiki

_Chế độ: `lite` · Modules: 14/14._

- [Kiến trúc tổng quan](ARCHITECTURE.md)

## Modules

- [Điểm vào ứng dụng](modules/app-entry.md) — Application + Activity duy nhất, bảng điều hướng màn hình và cờ debug nạp từ file.
- [Tầng AI (seam ChatBrain)](modules/ai.md) — Interface ChatBrain, prompt + guard, adapter offline (OfflineChatBrain, OfflineVisionBrain, OfflineVoiceHook, TwoWayVoiceBar, VietnameseActionBridge), não Gemini/Groq và Vision.
- [Offline AI (:offline-ai) và tự cập nhật](modules/offline-ai.md) — Runtime Google LiteRT-LM chạy model .litertlm trên máy (chat, Vision, Luyện tiếng Anh), giọng đọc & nghe 2 chiều offline Sherpa-ONNX (Silero VAD, Whisper, Zipformer), lưu trữ model, sổ từ vựng và tự cập nhật qua GitHub Releases.
- [Data — state và lưu trữ](modules/data.md) — PipoState serialize JSON một file, repository một khoá, migration và bảng nội dung tĩnh.
- [Engine — vòng mô phỏng và tự chủ](modules/engine-core.md) — Hằng số thời gian, tính cách, tâm trạng, Chronicle và vòng catchUp dẫn state Pipo theo thời gian.
- [Engine — hội thoại và lời thoại offline](modules/engine-conversation.md) — LocalBrain rẽ nhánh theo luật cho chat, kho lời thoại offline Dialogue, Grounding neo sự thật.
- [Engine — đời sống và điện thoại](modules/engine-life.md) — Ăn uống, kinh tế, Nib, ký ức chung, ảnh vẽ, sáng chế, app điện thoại và lệnh điện thoại.
- [Engine — thế giới bên ngoài và mini-game](modules/engine-world.md) — Dạo phố, thời tiết, lễ hội, đồ chơi trong phòng và các mô phỏng game tất định.
- [Voice — nghe và nói trên thiết bị](modules/voice.md) — Wake word Vosk offline, hợp nhất 3 recogniser, chính sách mic, tiếng bíp tự tổng hợp và TTS.
- [Platform — notification, device admin, quyền Android](modules/platform.md) — Worker mỗi giờ quyết notification, device admin khoá màn hình, lớp bọc API điện thoại thật.
- [UI — HomeViewModel và HomeScreen](modules/ui-home.md) — ViewModel 4000+ dòng: loop khung hình, director beat, chạm, chat, cầu 3D và resolve rig.
- [UI — pipeline vẽ Compose Canvas](modules/ui-render.md) — PipoRig giữ tư thế; các hàm DrawScope vẽ phòng, nhân vật, đồ vật, ngoài trời và ánh sáng.
- [UI — màn hình phụ và mini-game](modules/ui-screens-games.md) — Journal/Collection/Settings/Map/Nib và khung game + host điều hướng theo id chuỗi.
- [Sân khấu 3D — WebView và Unity](modules/stage-3d.md) — Ba cách dựng cùng một căn phòng: Canvas 2D, WebView chạy Three.js, hoặc Unity as a Library tuỳ chọn.

_Tự sinh bằng `scripts/sync_index.py` — không sửa tay._
