package vn.sdevice.navscreen

/**
 * Cầu nối từ VietMap SDK sang trạng thái ứng dụng. Không phụ thuộc trực tiếp vào lớp SDK,
 * để dữ liệu chỉ đường được chuyển sang NavService và gửi tới firmware bằng BLE.
 */
object VietMapBridge {
    /** Gọi mỗi lần tiến trình lộ trình đổi: khoảng cách tới điểm rẽ kế tiếp + maneuver kế tiếp (type/modifier kiểu Mapbox). */
    fun onTurn(distanceM: Double, street: String?, type: String?, modifier: String?) {
        val code = maneuverToCode(type, modifier)
        val angle = if (code == 4) modifierToAngle(modifier) else 0
        NavHub.turn = TurnInfo(code, distanceM.toInt().coerceAtLeast(0), street.orEmpty(), angle)
    }

    /** Tốc độ GPS do listener tiến trình VietMap cung cấp (m/s đã đổi sang km/h). */
    fun onGpsSpeed(kmh: Int) { if (!NavHub.simulating.value) NavHub.speedKmh = kmh.coerceAtLeast(0) }

    /** Nếu SDK/API có cung cấp giới hạn tốc độ đoạn đường hiện tại (km/h); 0 = không rõ -> dùng giới hạn đặt tay. */
    fun onSpeedLimit(kmh: Int) { NavHub.sdkLimit = kmh.coerceAtLeast(0) }

    /** Nếu có dữ liệu camera phạt nguội phía trước (m); 0 = không có. */
    fun onCamera(distanceM: Int) { NavHub.cameraM = distanceM.coerceAtLeast(0) }

    /** Kết thúc dẫn đường / huỷ lộ trình. */
    fun onNavigationEnded() { NavHub.turn = TurnInfo(); NavHub.cameraM = 0; NavHub.sdkLimit = 0 }
}
