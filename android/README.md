# NavScreen (Android)

App tìm địa chỉ trên bản đồ VietMap, tính đường, dẫn đường rồi gửi chỉ đường + tốc độ + cảnh báo sang màn hình NavScreen (ESP32-S3 4inch) qua BLE.
Giao thức BLE: xem `firmware/main/ble_nav.h` (service `5c1a0001-…`, ghi vào `5c1a0002-…`, mỗi gói là 1 dòng JSON kết thúc `\n`). Firmware không phải sửa.

## Cách hoạt động
```
Tab "Bản đồ":  gõ địa chỉ ─▶ Autocomplete v4 ─▶ chọn ─▶ Place v4 (toạ độ) ─▶ "Chỉ đường" ─▶ Route v4
NavService:    GPS ─▶ Navigator (bám tuyến, khoảng cách tới điểm rẽ, tính lại khi lạc) ─▶ NavHub ─▶ BLE ─▶ ESP32
```
- `VietMapApi.kt`: gọi REST (`/api/autocomplete/v4`, `/api/place/v4`, `/api/route/v4`).
- `RouteCore.kt`: phân tích Route v4, chiếu GPS lên tuyến, tính điểm rẽ kế tiếp. Không phụ thuộc Android, đã kiểm thử trên JVM.
- `Navigator.kt`: chạy trong `NavService` nên vẫn dẫn đường khi tắt màn hình hoặc chuyển app khác.
- `MapScreen.kt`: bản đồ bằng SDK chính thức của VietMap (Tile key; AAR trong app/libs), ô tìm kiếm, thẻ điều khiển.

## Nhập khoá VietMap
Tab **Màn hình** > thẻ "Khoá VietMap": nhập **API key** (services key, cho Autocomplete/Place/Route) và **Tile key** (cho bản đồ nền), bấm **Lưu**, rồi mở lại app để bản đồ nạp khoá mới.
Nhầm khoá sẽ báo lỗi 423. Khoá chỉ nằm trên điện thoại, không đưa vào repo.
Tài liệu VietMap khuyên giữ services key ở backend; app này lưu trên máy người dùng nên hãy giới hạn khoá trong Console của VietMap.

## Build APK bằng GitHub (không cần cài Android Studio)
1. Đẩy cả repo lên GitHub (nhánh `main`).
2. Vào **Actions** > **Build Android APK** > tải artifact **NavScreen-apk** (có `NavScreen.apk`). Có thể bấm **Run workflow** để chạy tay.
3. Muốn có link tải cố định: tạo tag, ví dụ `git tag v0.2.0 && git push origin v0.2.0`, APK nằm trong **Releases**.
4. Cài APK (cho phép nguồn không xác định). Đây là bản debug nên Play Protect có thể cảnh báo.

## Chạy thử
- **Không cần ra đường:** chọn điểm đến, bấm Chỉ đường, nếu chưa có GPS bấm **Thử trên bàn** (xuất phát từ giữa bản đồ), rồi bật **Chạy thử theo tuyến**: xe ảo chạy ~50 km/h dọc tuyến, màn hình ESP32 hiện đúng các lần rẽ.
- **Không cần khoá/bản đồ:** tab Màn hình > **Chế độ mô phỏng** (các kiểu rẽ, vượt tốc độ, camera có sẵn).

## Những điểm cần kiểm tra khi chạy thật
1. **Mã `sign` của Route v4** (`signToCode` trong `RouteCore.kt`): tài liệu VietMap không liệt kê giá trị, bảng hiện theo quy ước GraphHopper. Đối chiếu bảng ký hiệu VietMap, nếu khác chỉ sửa đúng hàm này.
2. **Giới hạn tốc độ và camera phạt nguội:** Route API không có hai thông tin này, nên vẫn đặt giới hạn tay (nút −/+); `NavHub.sdkLimit` và `NavHub.cameraM` là chỗ nối nguồn dữ liệu khác sau này.
3. **Hạn mức:** tài khoản dùng thử có giới hạn request mỗi ngày. Tìm địa chỉ chỉ gọi sau khi ngừng gõ 0,6 giây (≥3 ký tự); tính lại đường tối đa 1 lần / 8 giây.
4. **Phiên bản MapLibre** `org.maplibre.gl:android-sdk:11.5.2` (Maven Central): nếu Gradle báo không tìm thấy hoặc tên lớp khác, đổi sang bản mới hơn.
