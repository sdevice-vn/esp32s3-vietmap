# NavScreen

Ứng dụng dẫn đường trên điện thoại Android kết nối màn hình ESP32-S3 NavScreen qua Bluetooth LE. Điện thoại đảm nhiệm GPS, bản đồ VietMap, chọn điểm đến và tính lộ trình; ESP32 nhận gói JSON nhỏ để hiển thị mũi tên rẽ, khoảng cách, tốc độ và cảnh báo.

| Thư mục | Nội dung |
|---|---|
| `firmware/` | Firmware ESP32-S3 + LVGL + NimBLE. Xem `firmware/README.md`. |
| `android/` | App Android Kotlin/Compose, BLE, GPS, mô phỏng, VietMap map/navigation. Xem `android/README.md`. |
| `.github/workflows/android.yml` | GitHub Actions build APK debug. |

## Cách chạy

1. Nạp firmware tương ứng vào ESP32-S3.
2. Đẩy repo lên GitHub, vào **Actions → Build Android APK**, tải artifact `NavScreen-apk`.
3. Cài APK, bật Bluetooth và cấp quyền vị trí + thiết bị lân cận.
4. Bấm Kết nối để app tìm màn hình `NavScreen`.
5. Chạy mô phỏng để thử giao thức, hoặc nhập Services API key + Tile key VietMap rồi mở Bản đồ & dẫn đường.

## Phiên bản VietMap Android SDK

Dự án ghim bộ thư viện: Maps `4.1.0`, Navigation UI `2.4.1`, Navigation `2.6.0`; xem `android/app/build.gradle.kts`.

## Phạm vi hiện tại

Đã có khung app Android hoàn chỉnh cho kết nối BLE, màn hình chính, GPS, tìm địa điểm, xem tuyến, dẫn đường từng bước, giọng nói và định tuyến lại khi đi lệch. Chế độ mô phỏng hỗ trợ kiểm tra trường camera và quá tốc độ.

Cảnh báo camera/biển báo và giới hạn tốc độ tự động từ VietMap Traffic/Speed Alert chưa được bật; đây là dịch vụ cần thông tin xác thực riêng. Khi dẫn đường thật, tốc độ GPS được gửi sang ESP32 và giới hạn tốc độ hiện dùng giá trị thủ công. Cần build bằng GitHub Actions và thử nghiệm trên điện thoại/ESP32 thật trước khi phát hành.

Xem `android/README.md` để biết cách nhập key, build APK và các giới hạn kỹ thuật hiện tại. Thành phần bên thứ ba: `THIRD_PARTY.md`.
