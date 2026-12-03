# NavScreen (Android)

Gửi chỉ đường + tốc độ + cảnh báo camera sang màn hình NavScreen (ESP32-S3 4inch) qua BLE.
Giao thức: xem `firmware/main/ble_nav.h` (service `5c1a0001-…`, ghi vào `5c1a0002-…`, mỗi gói là 1 dòng JSON kết thúc `\n`).

## Build APK bằng GitHub (không cần cài Android Studio)
1. Đẩy cả repo này lên GitHub (nhánh `main`).
2. Vào tab **Actions** > workflow **Build Android APK** > chạy xong thì tải file **NavScreen-apk** (có `NavScreen.apk`) ở cuối trang.
   Có thể bấm **Run workflow** để chạy tay.
3. Muốn có link tải cố định: tạo tag, ví dụ `git tag v0.1.0 && git push origin v0.1.0`, APK sẽ nằm trong **Releases**.
4. Cài APK lên điện thoại (cho phép cài từ nguồn không xác định). Đây là bản debug nên Play Protect có thể cảnh báo, bỏ qua được.

## Chạy thử (không cần VietMap)
1. Bật Bluetooth, mở app, bấm **Bắt đầu**, cấp quyền Vị trí + Thiết bị lân cận.
2. Khi hiện "Đã kết nối màn hình", bật **Chế độ mô phỏng** để thấy các kiểu rẽ, vòng xuyến, quá tốc độ (nền đỏ + bíp) và camera trên màn hình.
3. Tắt mô phỏng: tốc độ lấy từ GPS điện thoại, giới hạn lấy theo nút −/+ (đặt tay).

## Nhập khoá VietMap
Mở app, nhập **API key** và **Tile key** trong thẻ "Khoá VietMap", bấm **Lưu**. Khoá nằm trên điện thoại, không đưa vào repo. Đọc lại bằng `ApiKeys.apiKey(ctx)` và `ApiKeys.tileKey(ctx)`.

## Nối VietMap SDK (cần API key của VietMap)
1. `settings.gradle.kts`: bỏ comment `maven("https://jitpack.io")`. `app/build.gradle.kts`: bỏ comment các dòng `com.github.vietmap-company:*`. `AndroidManifest.xml`: bỏ comment service `NavigationService`.
2. Dựng màn hình dẫn đường bằng `NavigationView` của VietMap theo tài liệu https://maps.vietmap.vn/docs/sdk-mobile/sdk-android/navigation (Activity này dùng chung app, không phải app VietMap có sẵn trên điện thoại).
3. Trong listener tiến trình (SDK dựa trên Mapbox Navigation 0.x nên có `ProgressChangeListener` / `BannerInstructionsListener`; tên gói và hàm chính xác bạn dùng autocomplete để kiểm tra), gọi:

```kotlin
// ví dụ minh hoạ, CHƯA kiểm chứng với bản VietMap cụ thể
override fun onProgressChange(location: Location, routeProgress: RouteProgress) {
    val leg = routeProgress.currentLegProgress()
    val next = leg.upComingStep()                       // bước kế tiếp (nếu có)
    VietMapBridge.onTurn(
        distanceM = leg.currentStepProgress().distanceRemaining(),
        street = next?.name() ?: leg.currentStep().name(),
        type = next?.maneuver()?.type(),
        modifier = next?.maneuver()?.modifier(),
    )
}
// khi hết/huỷ lộ trình: VietMapBridge.onNavigationEnded()
```
4. Giới hạn tốc độ và camera phạt nguội: nếu API VietMap (hoặc dữ liệu riêng của bạn) có, gọi `VietMapBridge.onSpeedLimit(kmh)` và `VietMapBridge.onCamera(mét)`.
5. `NavService` (đã có) giữ BLE và GPS khi tắt màn hình hoặc chuyển sang app khác.
