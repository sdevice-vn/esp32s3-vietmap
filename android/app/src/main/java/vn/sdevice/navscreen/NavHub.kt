package vn.sdevice.navscreen

import kotlinx.coroutines.flow.MutableStateFlow

/** Kho trạng thái dùng chung giữa giao diện, service, GPS, mô phỏng và cầu nối VietMap. */
object NavHub {
    val link = MutableStateFlow(BleLink.Link.IDLE)
    val running = MutableStateFlow(false)
    val simulating = MutableStateFlow(false)
    val manualLimit = MutableStateFlow(50)      // giới hạn đặt tay (0 = không đặt)
    val state = MutableStateFlow(NavState())    // gói đang gửi (để giao diện xem trước)

    @Volatile var turn = TurnInfo()
    @Volatile var cameraM = 0
    @Volatile var sdkLimit = 0                  // giới hạn do SDK/bản đồ cung cấp, ưu tiên hơn giới hạn đặt tay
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
