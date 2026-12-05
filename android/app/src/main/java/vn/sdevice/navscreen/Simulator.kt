package vn.sdevice.navscreen

import kotlinx.coroutines.delay

/** Chạy thử không cần GPS/VietMap: lần lượt các kiểu rẽ, vượt tốc độ ở cuối vài đoạn, có camera phạt nguội. */
object Simulator {
    private data class Seg(val t: Int, val street: String, val limit: Int, val angle: Int = 0)

    private val segs = listOf(
        Seg(2, "Nguyễn Trãi", 50),
        Seg(1, "Lê Văn Lương", 50),
        Seg(4, "Vòng xuyến Ngã Tư Sở", 40, 45),
        Seg(6, "Đại lộ Thăng Long", 80),
        Seg(3, "Quay đầu tại ngã tư", 50),
        Seg(5, "Phạm Văn Đồng", 60),
        Seg(7, "Điểm đến của bạn", 50),
    )

    suspend fun run() {
        try {
            while (true) {
                for ((i, s) in segs.withIndex()) {
                    var d = 900
                    while (d > 0) {
                        val over = i % 2 == 0 && d < 250                       // đoạn chẵn: vượt tốc độ ở 250 m cuối
                        val v = if (over) s.limit + 8 else s.limit - 8 + (d / 35) % 4
                        NavHub.turn = TurnInfo(if (d > Route.FAR_M) 0 else s.t, d, s.street, s.angle, s.t, "Đường Láng", i)
                        NavHub.sdkLimit = s.limit
                        NavHub.speedKmh = v
                        NavHub.cameraM = if ((i == 1 || i == 3) && d <= 500) d else 0      // camera ở đoạn 2 (phạt nguội) và đoạn 4 (bắn tốc độ)
                        NavHub.cameraKind = if (i == 3) 2 else 1
                        NavHub.remainM = d + (segs.size - 1 - i) * 900
                        NavHub.remainSec = NavHub.remainM / 10
                        delay(1000)
                        d -= 35
                    }
                }
            }
        } finally {
            NavHub.resetNav()
        }
    }
}
