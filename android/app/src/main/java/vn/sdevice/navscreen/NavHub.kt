package vn.sdevice.navscreen

import kotlinx.coroutines.flow.MutableStateFlow

/** Vị trí GPS (hoặc vị trí giả lập khi chạy thử theo tuyến). */
data class Fix(val pt: Pt, val bearing: Float, val speedKmh: Int)

/** Trạng thái dẫn đường hiển thị trên giao diện. */
sealed interface NavStatus {
    data object Idle : NavStatus
    data object Routing : NavStatus
    data class Active(val remainingM: Int, val remainingSec: Int, val offRoute: Boolean = false) : NavStatus
    data object Arrived : NavStatus
    data class Error(val msg: String) : NavStatus
}

/** Kho trạng thái dùng chung giữa giao diện, service, GPS, mô phỏng và bộ dẫn đường. */
object NavHub {
    val link = MutableStateFlow(BleLink.Link.IDLE)
    val running = MutableStateFlow(false)
    val simulating = MutableStateFlow(false)    // mô phỏng kiểu rẽ có sẵn (không cần GPS/bản đồ)
    val manualLimit = MutableStateFlow(50)      // giới hạn đặt tay (0 = không đặt)
    val state = MutableStateFlow(NavState())    // gói đang gửi (để giao diện xem trước)

    // ---- Bản đồ / dẫn đường ----
    val fix = MutableStateFlow<Fix?>(null)              // vị trí hiện tại
    val destination = MutableStateFlow<Place?>(null)    // điểm đến người dùng chọn; null = không dẫn đường
    val vehicle = MutableStateFlow("motorcycle")        // motorcycle | car
    val route = MutableStateFlow<Route?>(null)
    val navStatus = MutableStateFlow<NavStatus>(NavStatus.Idle)
    val deskOrigin = MutableStateFlow<Pt?>(null)        // điểm xuất phát giả khi chưa có GPS (thử trên bàn)
    val routeEpoch = MutableStateFlow(0)                // tăng lên để buộc tính lại đường (nút "Thử lại", lạc đường)
    val driveSim = MutableStateFlow(false)              // chạy thử: xe ảo chạy dọc tuyến đã tính (không cần ra đường)

    @Volatile var turn = TurnInfo()
    @Volatile var cameraM = 0
    @Volatile var sdkLimit = 0                  // giới hạn do bản đồ/nguồn khác cung cấp, ưu tiên hơn giới hạn đặt tay
    @Volatile var speedKmh = -1

    fun snapshot(): NavState {
        val t = turn
        val lim = if (sdkLimit > 0) sdkLimit else manualLimit.value
        return NavState(t = t.t, d = t.d, s = t.s, a = t.a, v = speedKmh, l = lim, c = cameraM)
    }

    fun resetNav() {
        turn = TurnInfo(); cameraM = 0; sdkLimit = 0; speedKmh = -1
    }
}
