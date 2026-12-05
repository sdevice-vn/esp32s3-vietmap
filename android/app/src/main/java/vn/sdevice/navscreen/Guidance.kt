package vn.sdevice.navscreen

import kotlin.math.roundToInt

/*
 * Bộ phát lời nhắc giọng nói: KHÔNG phụ thuộc Android (kiểm thử được trên JVM). Mỗi lần gọi [Guide.update] trả về các câu cần đọc.
 *  - Điểm rẽ: nhắc ở 500 m, 200 m và ~60 m; lúc bắt đầu tuyến/sau khi tính lại đường nhắc kèm "đi thẳng ... sau đó ...".
 *  - Quá tốc độ: nhắc ngay khi vượt, lặp lại sau 20 giây nếu còn vượt.
 *  - Camera: nhắc ở 500 m và 200 m.
 */
data class Say(val text: String, val urgent: Boolean)

data class Frame(
    val active: Boolean,       // đang dẫn đường (hoặc mô phỏng)
    val offRoute: Boolean,
    val arrived: Boolean,
    val turn: TurnInfo,
    val v: Int,                // tốc độ hiện tại km/h, -1 = chưa có
    val limit: Int,            // giới hạn đang áp dụng, 0 = không rõ
    val camM: Int,             // khoảng cách tới camera, 0 = không có
    val camKind: Int,          // 1 phạt nguội, 2 bắn tốc độ
)

object Speak {
    private val PREFIX = listOf("đường", "phố", "quốc lộ", "tỉnh lộ", "đại lộ", "xa lộ", "cao tốc", "cầu", "hầm", "hẻm", "ngõ", "ngã",
        "vòng", "đèo", "quảng trường", "bến", "khu", "công viên", "chợ", "bệnh viện", "trường", "sân bay", "nhà ga", "ga ")
    private val ABBR = listOf("QL" to "Quốc lộ ", "ĐT" to "Đường tỉnh ", "TL" to "Tỉnh lộ ", "ĐL" to "Đại lộ ", "Đ." to "Đường ", "CMT8" to "Cách Mạng Tháng Tám",
        "3/2" to "ba tháng hai", "30/4" to "ba mươi tháng tư", "23/9" to "hai mươi ba tháng chín", "2/9" to "hai tháng chín")

    /** Tên đường để đọc: bung chữ viết tắt thường gặp, thêm "đường" nếu tên chưa có loại đường. */
    fun road(name: String): String {
        var n = name.trim()
        for ((a, b) in ABBR) n = n.replace(Regex("(?<![\\p{L}\\d])" + Regex.escape(a) + "(?![\\p{L}])"), b)
        n = n.replace(Regex("\\s+"), " ").trim()
        val low = n.lowercase()
        return if (n.isEmpty() || PREFIX.any { low.startsWith(it) }) n else "đường $n"
    }

    fun dist(m: Int): String =
        if (m >= 1000) { val k = (m / 100.0).roundToInt() / 10.0; "%.1f".format(java.util.Locale.US, k).replace('.', ',') + " ki lô mét" }
        else "${(m / 10.0).roundToInt() * 10} mét"

    /** Hành động của điểm rẽ, vd. "rẽ trái vào đường Nguyễn Trãi". */
    fun action(code: Int, name: String, angle: Int): String {
        val into = if (name.isBlank()) "" else " vào ${road(name)}"
        return when (code) {
            1 -> "rẽ trái$into"
            2 -> "rẽ phải$into"
            3 -> "quay đầu$into"
            4 -> {
                val exit = when { angle > 135 || angle < -135 -> "quay đầu"; angle > 45 -> "rẽ phải"; angle < -45 -> "rẽ trái"; else -> "đi thẳng" }
                "vào vòng xuyến, ra lối $exit$into"
            }
            5 -> "chếch sang trái$into"
            6 -> "chếch sang phải$into"
            7 -> "đến nơi"
            8 -> "quặt trái$into"
            9 -> "quặt phải$into"
            else -> "đi thẳng$into"
        }
    }
}

class Guide {
    private var lastId = Int.MIN_VALUE
    private val said = HashSet<Int>()
    private var needIntro = true
    private var offSaid = false
    private var arrivedSaid = false
    private var wasOver = false
    private var lastOverAt = 0L
    private val camSaid = HashSet<Int>()

    private fun reset() {
        lastId = Int.MIN_VALUE; said.clear(); needIntro = true; offSaid = false; arrivedSaid = false; wasOver = false; camSaid.clear()
    }

    fun update(f: Frame, nowMs: Long): List<Say> {
        val out = ArrayList<Say>()
        if (!f.active) { reset(); return out }

        if (f.arrived) {
            if (!arrivedSaid) { arrivedSaid = true; out += Say("Bạn đã đến nơi", true) }
            return out
        }
        arrivedSaid = false

        if (f.offRoute) {
            if (!offSaid) { offSaid = true; out += Say("Bạn đã đi lệch tuyến. Đang tính lại đường", true) }
            return out
        }
        if (offSaid) { offSaid = false; needIntro = true; lastId = Int.MIN_VALUE; said.clear() }

        // ---- điểm rẽ
        val t = f.turn
        if (t.u >= 0) {
            if (t.id != lastId) { lastId = t.id; said.clear() }
            val act = Speak.action(t.u, t.s, t.a)
            if (needIntro) {
                needIntro = false
                if (t.d > 500) {
                    val on = if (t.r.isBlank()) "" else " trên ${Speak.road(t.r)}"
                    out += Say("Bắt đầu dẫn đường. Đi thẳng$on, sau ${Speak.dist(t.d)}, $act", false)
                    return out + extras(f, nowMs)
                }
            }
            val hit = THRESHOLDS.filter { t.d <= it }
            if (hit.isNotEmpty()) {
                val th = hit.min()
                if (th !in said) {
                    said.addAll(hit)
                    out += Say(if (th <= 60) act.replaceFirstChar { it.uppercase() } else "Sau $th mét, $act", false)
                }
            }
        }
        return out + extras(f, nowMs)
    }

    private fun extras(f: Frame, nowMs: Long): List<Say> {
        val out = ArrayList<Say>()
        val over = f.limit > 0 && f.v >= 0 && f.v > f.limit + OVER_TOL
        if (over && (!wasOver || nowMs - lastOverAt >= 20_000)) {
            lastOverAt = nowMs
            out += Say("Bạn đang chạy quá tốc độ. Giới hạn ${f.limit} ki lô mét trên giờ", true)
        }
        wasOver = over

        if (f.camM <= 0 || f.camM > 700) camSaid.clear()
        else {
            val hit = CAM_THRESHOLDS.filter { f.camM <= it }
            if (hit.isNotEmpty()) {
                val th = hit.min()
                if (th !in camSaid) {
                    camSaid.addAll(hit)
                    val what = if (f.camKind == 2) "camera bắn tốc độ" else "camera phạt nguội"
                    val lim = if (f.camKind == 2 && f.limit > 0) ", giới hạn ${f.limit}" else ""
                    out += Say("Phía trước $th mét có $what$lim", true)
                }
            }
        }
        return out
    }

    private companion object {
        val THRESHOLDS = listOf(60, 200, 500)
        val CAM_THRESHOLDS = listOf(200, 500)
        const val OVER_TOL = 2   // chừa sai số GPS: màn hình đỏ ngay khi vượt, giọng nói chỉ khi vượt quá 2 km/h
    }
}
