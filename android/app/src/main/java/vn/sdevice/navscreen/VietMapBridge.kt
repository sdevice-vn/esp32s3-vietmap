package vn.sdevice.navscreen

/**
 * Cầu nối từ VietMap SDK sang màn hình. Phần này KHÔNG phụ thuộc lớp nào của SDK: bạn gọi các hàm dưới đây
 * từ listener của VietMap (xem README.md, mục "Nối VietMap SDK"). Tốc độ hiện tại do GpsSource lo, không cần gọi ở đây.
 */
object VietMapBridge {
    /** Gọi mỗi lần tiến trình lộ trình đổi: khoảng cách tới điểm rẽ kế tiếp + maneuver kế tiếp (type/modifier kiểu Mapbox). */
    fun onTurn(distanceM: Double, street: String?, type: String?, modifier: String?) {
        val code = maneuverToCode(type, modifier)
        val angle = if (code == 4) modifierToAngle(modifier) else 0
        NavHub.turn = TurnInfo(code, distanceM.toInt().coerceAtLeast(0), street.orEmpty(), angle)
    }

    /** Nếu SDK/API có cung cấp giới hạn tốc độ đoạn đường hiện tại (km/h); 0 = không rõ -> dùng giới hạn đặt tay. */
    fun onSpeedLimit(kmh: Int) { NavHub.sdkLimit = kmh.coerceAtLeast(0) }

    /** Nếu có dữ liệu camera phạt nguội phía trước (m); 0 = không có. */
    fun onCamera(distanceM: Int) { NavHub.cameraM = distanceM.coerceAtLeast(0) }

    /** Kết thúc dẫn đường / huỷ lộ trình. */
    fun onNavigationEnded() { NavHub.turn = TurnInfo(); NavHub.cameraM = 0; NavHub.sdkLimit = 0 }
}
