package vn.sdevice.navscreen

/*
 * Camera giám sát: KHÔNG phụ thuộc Android (kiểm thử được trên JVM).
 * VietMap có dữ liệu biển báo/giới hạn tốc độ/camera tốc độ nhưng tài liệu REST công khai không có endpoint trả về,
 * nên app giữ danh sách camera do người dùng đặt/nhập (CameraStore) và báo khi camera nằm trên tuyến đang đi.
 */

/** [kind]: 1 = camera phạt nguội, 2 = camera bắn tốc độ. [limit]: giới hạn tốc độ tại camera (km/h), 0 = không rõ. */
data class Cam(val pt: Pt, val kind: Int, val limit: Int = 0)

object CamCodec {
    /**
     * Mỗi dòng: `vĩ độ, kinh độ, loại, giới hạn`. Loại: 1/phat/nguoi = phạt nguội; 2/toc/speed = bắn tốc độ. Giới hạn có thể bỏ trống.
     * Dòng sai, trống, bắt đầu bằng # hoặc nằm ngoài Việt Nam bị bỏ qua.
     */
    fun parse(text: String): List<Cam> = text.lineSequence().mapNotNull { line ->
        val l = line.trim()
        if (l.isEmpty() || l.startsWith("#")) return@mapNotNull null
        val p = l.split(',', ';', '\t').map { it.trim() }
        val lat = p.getOrNull(0)?.toDoubleOrNull() ?: return@mapNotNull null
        val lng = p.getOrNull(1)?.toDoubleOrNull() ?: return@mapNotNull null
        val pt = Pt(lat, lng)
        if (!Geo.inVietnam(pt)) return@mapNotNull null
        val kind = when (p.getOrNull(2)?.lowercase()) {
            "2", "toc", "tốc", "speed", "bắn", "ban" -> 2
            else -> 1
        }
        val lim = p.getOrNull(3)?.toIntOrNull()?.takeIf { it in 5..140 } ?: 0
        Cam(pt, kind, lim)
    }.toList()

    fun serialize(list: List<Cam>): String =
        list.joinToString("\n") { "%.6f,%.6f,%d,%d".format(java.util.Locale.US, it.pt.lat, it.pt.lng, it.kind, it.limit) }
}

/** Các camera nằm trên tuyến [route] (cách đường tuyến ≤ [MAX_OFF_M]), sắp theo quãng đường từ đầu tuyến. */
class RouteCams(val route: Route, val src: List<Cam>) {
    val onRoute: List<Pair<Double, Cam>> = src.mapNotNull { c ->
        val sn = route.project(c.pt)
        if (sn != null && sn.offM <= MAX_OFF_M) sn.along to c else null
    }.sortedBy { it.first }

    /** Camera gần nhất còn ở phía trước [along]. */
    fun next(along: Double): Pair<Double, Cam>? = onRoute.firstOrNull { it.first > along + 5.0 }

    companion object { const val MAX_OFF_M = 25.0 }
}
