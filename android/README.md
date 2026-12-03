# NavScreen Android

Ứng dụng Android dùng điện thoại làm bộ điều khiển dẫn đường và gửi dữ liệu sang màn hình ESP32-S3 NavScreen qua Bluetooth LE.

## Chức năng hiện có trong mã nguồn

- Màn hình chính theo dõi trạng thái BLE, tốc độ, giới hạn tốc độ và trạng thái dữ liệu gửi sang màn hình.
- Tự quét và kết nối thiết bị BLE tên `NavScreen`; tự kết nối lại khi mất liên lạc.
- Dịch vụ chạy nền giữ GPS/BLE và gửi gói JSON theo giao thức firmware.
- Màn hình bản đồ VietMap: định vị GPS, tìm kiếm địa chỉ/POI bằng Autocomplete v4, chọn đích bằng tìm kiếm hoặc nhấn giữ bản đồ, xem tuyến trước khi chạy.
- Dẫn đường từng bước bằng Navigation SDK: khoảng cách đến thao tác tiếp theo, hướng rẽ, hướng dẫn bằng giọng nói tiếng Việt, theo dõi vị trí và tìm lại tuyến khi đi lệch.
- Giới hạn tốc độ thủ công được lưu trên điện thoại; chế độ mô phỏng để kiểm thử rẽ, vòng xuyến, quá tốc độ và camera giả lập.

## Phiên bản thư viện VietMap

Gradle đang ghim bộ phiên bản tương thích theo cấu hình Android được sử dụng trong tích hợp VietMap: `maps-sdk-android:4.1.0`, `maps-sdk-navigation-ui-android:2.4.1` và `maps-sdk-navigation-android:2.6.0`. Không hạ riêng một thư viện Navigation về `2.3.x`, vì các thành phần Maps/UI/Navigation cần được giữ theo cùng bộ tương thích. JitPack đã được khai báo trong `settings.gradle.kts`.

## Thiết lập API VietMap

Mở **Cài đặt** trong app và nhập hai key:

1. **Services API key**: sử dụng cho tìm kiếm địa điểm, Place API và tính tuyến đường.
2. **Tile key**: sử dụng để tải nền bản đồ.

Hai key được lưu trong SharedPreferences của ứng dụng trên thiết bị, không ghi vào mã nguồn. Đây là cách cấu hình cho bản thử nghiệm; khi phát hành thương mại nên giới hạn key theo ứng dụng/quota hoặc chuyển các lệnh cần bí mật sang backend. Key được nhúng trong ứng dụng Android vẫn có thể bị trích xuất.

## Build APK bằng GitHub Actions

1. Đẩy repo lên GitHub.
2. Mở **Actions → Build Android APK → Run workflow**.
3. Tải artifact **NavScreen-apk**, bên trong có `NavScreen.apk`.
4. Cài APK trên điện thoại Android, bật Bluetooth và cấp quyền Vị trí + Thiết bị lân cận.

Đẩy tag `v0.2.0` (hoặc tag version mới) để workflow đính APK debug vào GitHub Release.

## Dùng thử

1. Nạp firmware NavScreen tương ứng lên ESP32-S3 và bật Bluetooth.
2. Cài/mở app, bấm **Kết nối**. Ứng dụng sẽ quét thiết bị có tên `NavScreen`.
3. Bật **Chế độ thử nghiệm** để kiểm tra các loại chỉ dẫn, tốc độ, quá tốc độ và cảnh báo camera giả lập mà không cần VietMap.
4. Để dẫn đường thực, nhập Services API key và Tile key, mở **Bản đồ & dẫn đường**, tìm điểm đến, chọn tuyến và bấm **Bắt đầu dẫn đường**.
5. Có thể nhấn giữ một vị trí trên bản đồ để chọn trực tiếp điểm đến.

## Giao thức ESP32

- BLE service UUID: `5c1a0001-6d8f-4b6e-9a3c-7f2d1e0b4a10`
- BLE characteristic UUID: `5c1a0002-6d8f-4b6e-9a3c-7f2d1e0b4a10`
- Gói JSON UTF-8 kết thúc bằng `\n`, gồm `t,d,s,v,l,c,a`. Chi tiết mã hướng rẽ và giới hạn độ dài chuỗi xem `firmware/main/ble_nav.h` và `Models.kt`.

## Những phần chưa nên xem là hoàn thiện

- **Cảnh báo camera/biển báo tự động và giới hạn tốc độ tự động:** chưa được nối vào VietMap Tracking/Speed Alert service trong bản này. Trường camera đang có thể kiểm tra qua chế độ mô phỏng; giới hạn tốc độ khi chạy thật dùng giá trị người dùng đặt thủ công. VietMap Navigation SDK cung cấp dẫn đường, còn Speed Alert của VietMap là một dịch vụ/credential riêng.
- **Chưa kiểm chứng trên thiết bị thật:** cần thử GPS, BLE liên tục khi màn hình tắt, quyền chạy nền, giọng nói tiếng Việt, độ ổn định khi mất mạng và hành vi khi gọi đến nơi.
- **Build APK chưa được xác nhận trong môi trường chỉnh sửa:** máy tạo mã không truy cập được `services.gradle.org` để tải Gradle 8.9. GitHub Actions là bước build xác nhận đầu tiên; nếu workflow trả lỗi cần dùng log để xử lý tiếp.

## Tài liệu VietMap

- Android Navigation SDK: https://maps.vietmap.vn/docs/sdk-mobile/sdk-android/navigation/
- Autocomplete v4: https://maps.vietmap.vn/docs/map-api/autocomplete-version/autocomplete-v4/
- Place v4: https://maps.vietmap.vn/docs/map-api/place-v4/
