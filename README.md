# NavScreen

Màn hình chỉ đường + cảnh báo tốc độ cho xe, gồm 2 phần trong một repo:

| Thư mục | Nội dung |
|---|---|
| `firmware/` | Firmware ESP32-S3 (board ES3C40P 4.0"), ESP-IDF 5.5 + LVGL + NimBLE. Xem `firmware/README.md` |
| `android/` | App Android (Kotlin/Compose): bản đồ VietMap, tìm địa chỉ, dẫn đường, GPS, BLE, chế độ mô phỏng. Xem `android/README.md` |
| `.github/workflows/android.yml` | GitHub Actions build APK |

![Giao diện](docs/preview.png)
*Ảnh trên là ảnh render thử trên máy tính từ chính mã giao diện của firmware (kiểu rẽ, vòng xuyến, quay đầu, đến nơi, quá tốc độ + camera).*

## Bắt đầu nhanh
1. **Firmware:** `cd firmware && idf.py set-target esp32s3 && idf.py build flash monitor` (hoặc nạp `firmware/prebuilt/navscreen_full.bin` tại 0x0).
2. **App:** đẩy repo lên GitHub, vào **Actions > Build Android APK**, tải artifact `NavScreen-apk`, cài lên điện thoại.
3. Mở app, vào tab **Màn hình** nhập khoá VietMap, bấm **Bắt đầu**; tab **Bản đồ** để tìm địa chỉ và chỉ đường. Bật **Chế độ mô phỏng** để xem màn hình chạy mà không cần bản đồ.

## Tình trạng kiểm tra
- Firmware: build thành công với ESP-IDF 5.5.1, không cảnh báo; giao diện đã render thử trên máy tính. **Chưa chạy trên board thật**: cần kiểm tra chiều cảm ứng, màu, tiếng bíp, BLE.
- App Android: **chưa được build** trước khi giao (máy tạo mã không có Android SDK). Lần chạy GitHub Actions đầu tiên sẽ là lần build đầu; nếu lỗi, gửi log để sửa.
- Bản đồ/tìm địa chỉ/chỉ đường (VietMap REST + MapLibre): lõi tính toán đã chạy kiểm thử trên JVM; phần giao diện và gọi API thật **chưa chạy với khoá VietMap thật**.

Thành phần bên thứ ba: xem `THIRD_PARTY.md`.
