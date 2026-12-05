package vn.sdevice.navscreen

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Lõi dẫn đường: KHÔNG phụ thuộc Android (chỉ org.json) để kiểm thử được trên JVM.
 * Nhận kết quả Route API v4 của VietMap, bám vị trí GPS lên tuyến, tính khoảng cách tới điểm rẽ kế tiếp.
 */

data class Pt(val lat: Double, val lng: Double)

/** Một chỉ dẫn của Route v4. [start]/[end] là chỉ số điểm trong tuyến (trường `interval`); [sign] là mã hướng rẽ của VietMap. */
data class Instr(val sign: Int, val street: String, val text: String, val start: Int, val end: Int, val dist: Double, val limit: Int = 0)

/** Kết quả chiếu vị trí lên tuyến: đoạn [seg], quãng đường đã đi [along] (m), lệch khỏi tuyến [offM] (m). */
data class Snap(val seg: Int, val along: Double, val offM: Double, val pt: Pt)

object Geo {
    private const val R = 6371000.0

    fun dist(a: Pt, b: Pt): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLng = Math.toRadians(b.lng - a.lng)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * R * atan2(sqrt(h), sqrt(1 - h))
    }

    /** Hướng từ a tới b, độ, 0 = Bắc, theo chiều kim đồng hồ, [0, 360). */
    fun bearing(a: Pt, b: Pt): Double {
        val p1 = Math.toRadians(a.lat)
        val p2 = Math.toRadians(b.lat)
        val dl = Math.toRadians(b.lng - a.lng)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /** Vùng VietMap phục vụ (theo thông báo lỗi của Route API): vĩ độ 8.45–23.37, kinh độ 102.14–112.22. */
    fun inVietnam(p: Pt): Boolean = p.lat in 8.45..23.37 && p.lng in 102.14..112.22

    /** Hiệu hai hướng, chuẩn hoá về (-180, 180]; dương = quay sang phải. */
    fun angleDiff(from: Double, to: Double): Double {
        var d = (to - from) % 360.0
        if (d > 180) d -= 360
        if (d <= -180) d += 360
        return d
    }

    /** Giải mã Google polyline độ chính xác 5 (Route v4 khi points_encoded=true). */
    fun decodePolyline(s: String): List<Pt> {
        val out = ArrayList<Pt>()
        var i = 0; var lat = 0; var lng = 0
        while (i < s.length) {
            var shift = 0; var result = 0; var b: Int
            do { b = s[i++].code - 63; result = result or ((b and 0x1f) shl shift); shift += 5 } while (b >= 0x20)
            lat += if (result and 1 != 0) (result shr 1).inv() else result shr 1
            shift = 0; result = 0
            do { b = s[i++].code - 63; result = result or ((b and 0x1f) shl shift); shift += 5 } while (b >= 0x20)
            lng += if (result and 1 != 0) (result shr 1).inv() else result shr 1
            out.add(Pt(lat / 1e5, lng / 1e5))
        }
        return out
    }
}

class Route(val pts: List<Pt>, val instr: List<Instr>, val distanceM: Double, val timeMs: Long) {
    /** cum[i] = quãng đường (m) từ điểm đầu tới điểm i. */
    val cum = DoubleArray(pts.size).also { c -> for (i in 1 until pts.size) c[i] = c[i - 1] + Geo.dist(pts[i - 1], pts[i]) }
    val lengthM: Double get() = if (cum.isEmpty()) 0.0 else cum.last()

    /** Chiếu [p] lên tuyến. Tìm trước trong cửa sổ quanh đoạn [hintSeg] (tránh nhảy sang đoạn đường chồng/vòng), không ra thì tìm toàn tuyến. */
    fun snap(p: Pt, hintSeg: Int = 0): Snap? {
        if (pts.size < 2) return null
        val last = pts.size - 2
        val lo = max(0, hintSeg - 3)
        val hi = min(last, hintSeg + 250)
        val near = best(p, lo, hi)
        if (near != null && near.offM <= ON_ROUTE_M) return near
        val all = best(p, 0, last)
        return all
    }

    private fun best(p: Pt, from: Int, to: Int): Snap? {
        if (from > to) return null
        val my = 110540.0
        val mx = 111320.0 * cos(Math.toRadians(p.lat))
        var bestOff = Double.MAX_VALUE; var bestSeg = from; var bestT = 0.0
        for (i in from..to) {
            val ax = (pts[i].lng - p.lng) * mx; val ay = (pts[i].lat - p.lat) * my
            val bx = (pts[i + 1].lng - p.lng) * mx; val by = (pts[i + 1].lat - p.lat) * my
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 < 1e-9) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val off = hypot(ax + t * dx, ay + t * dy)
            if (off < bestOff) { bestOff = off; bestSeg = i; bestT = t }
        }
        val segLen = cum[bestSeg + 1] - cum[bestSeg]
        val a = pts[bestSeg]; val b = pts[bestSeg + 1]
        val pt = Pt(a.lat + (b.lat - a.lat) * bestT, a.lng + (b.lng - a.lng) * bestT)
        return Snap(bestSeg, cum[bestSeg] + segLen * bestT, bestOff, pt)
    }

    /** Điểm nằm cách đầu tuyến [along] mét (dùng cho chế độ chạy thử). */
    fun pointAt(along: Double): Pt {
        if (pts.isEmpty()) return Pt(0.0, 0.0)
        if (along <= 0) return pts.first()
        if (along >= lengthM) return pts.last()
        var lo = 0; var hi = pts.size - 1
        while (hi - lo > 1) { val mid = (lo + hi) ushr 1; if (cum[mid] <= along) lo = mid else hi = mid }
        val seg = cum[hi] - cum[lo]
        val f = if (seg < 1e-9) 0.0 else (along - cum[lo]) / seg
        return Pt(pts[lo].lat + (pts[hi].lat - pts[lo].lat) * f, pts[lo].lng + (pts[hi].lng - pts[lo].lng) * f)
    }

    /** Hướng đi (độ) tại [along]. */
    fun headingAt(along: Double): Double {
        val a = pointAt(along)
        val b = pointAt(min(lengthM, along + 8))
        return if (Geo.dist(a, b) < 0.5) Geo.bearing(pointAt(max(0.0, along - 8)), a) else Geo.bearing(a, b)
    }

    /** Chiếu [p] lên toàn tuyến (không dùng cửa sổ gợi ý): dùng để đặt camera lên tuyến. */
    fun project(p: Pt): Snap? = if (pts.size < 2) null else best(p, 0, pts.size - 2)

    /** Mã kiểu rẽ của chỉ dẫn: ưu tiên đọc từ `text` (tiếng Việt/Anh), không đọc được thì theo `sign`. */
    fun codeOf(i: Instr): Int = textToCode(i.text).let { if (it >= 0) it else signToCode(i.sign) }

    /** Tên đường đang đi tại [along]: tên của chỉ dẫn gần nhất đã qua. */
    fun roadAt(along: Double): String {
        var name = ""
        for (i in instr) { if (i.start in cum.indices && cum[i.start] <= along + 1) { if (i.street.isNotBlank()) name = i.street } else break }
        return name
    }

    /** Giới hạn tốc độ (km/h) nếu Route API có trả kèm cho đoạn đang đi, 0 = không có. */
    fun limitAt(along: Double): Int {
        var lim = 0
        for (i in instr) { if (i.start in cum.indices && cum[i.start] <= along + 1) lim = i.limit else break }
        return lim
    }

    /**
     * Chỉ dẫn kế tiếp phía trước vị trí [along]. Bỏ qua các chỉ dẫn "đi thẳng" (chỉ đổi tên đường): điểm rẽ thật mới là thứ cần báo.
     * Khi điểm rẽ còn xa hơn [FAR_M] thì biểu tượng là "đi thẳng" (t = 0), kiểu rẽ thật nằm ở u.
     */
    fun upcoming(along: Double): TurnInfo {
        val road = roadAt(along)
        val k = instr.indexOfFirst { it.start in cum.indices && cum[it.start] > along + MIN_AHEAD_M && (codeOf(it) != 0 || it === instr.last()) }
        if (k < 0) return TurnInfo(7, (lengthM - along).toInt().coerceAtLeast(0), "", 0, 7, road, -2)
        val ins = instr[k]
        val d = (cum[ins.start] - along).toInt().coerceAtLeast(0)
        val code = codeOf(ins)
        val name = ins.street.ifBlank { "" }
        val ang = if (code == 4) roundaboutAngle(ins) else 0
        val icon = if (d > FAR_M) 0 else code
        return TurnInfo(icon, d, name, ang, code, road, k)
    }

    /** Góc lối ra vòng xuyến suy ra từ hình học: hướng khi vào so với hướng sau khi ra (0 = thẳng, + = phải). */
    private fun roundaboutAngle(ins: Instr): Int {
        val s = ins.start; val e = ins.end
        if (s < 1 || e + 1 >= pts.size) return 0
        val enter = Geo.bearing(pts[s - 1], pts[s])
        val exit = Geo.bearing(pts[e], pts[e + 1])
        return Geo.angleDiff(enter, exit).toInt()
    }

    companion object {
        const val ON_ROUTE_M = 40.0
        const val MIN_AHEAD_M = 3.0
        const val FAR_M = 400
    }
}

/**
 * Mã `sign` của Route v4 -> mã t của firmware.
 * CHƯA KIỂM CHỨNG: tài liệu VietMap không liệt kê giá trị `sign` (chỉ dẫn tới bảng Figma). Bảng dưới theo quy ước GraphHopper
 * (VietMap Route v4 có dạng response giống), mẫu trong tài liệu có 0/2/4 khớp quy ước này. Đối chiếu với bảng ký hiệu của VietMap
 * rồi sửa đúng một chỗ này nếu khác.
 */
fun signToCode(sign: Int): Int = when (sign) {
    -98, -8, 8 -> 3          // quay đầu
    -7 -> 5                  // giữ trái -> chếch trái
    7 -> 6                   // giữ phải -> chếch phải
    -3 -> 8                  // quặt trái
    -2 -> 1                  // rẽ trái
    -1 -> 5                  // chếch trái
    0 -> 0                   // đi thẳng
    1 -> 6                   // chếch phải
    2 -> 2                   // rẽ phải
    3 -> 9                   // quặt phải
    4 -> 7                   // đến nơi
    6 -> 4                   // vòng xuyến
    else -> 0                // 5 (điểm trung gian) và mã lạ: đi thẳng
}

/**
 * Đọc kiểu rẽ từ câu chỉ dẫn của VietMap ("Rẽ trái vào Nguyễn Trãi", "Turn left onto ..."). Chỉ xét phần TRƯỚC chữ "vào/onto/on"
 * để tên đường (vd. "Trái Phải") không làm sai. Trả -1 nếu không nhận ra -> dùng mã `sign`.
 */
fun textToCode(text: String): Int {
    var t = text.trim().lowercase()
    if (t.isEmpty()) return -1
    for (sep in listOf(" vào ", " onto ", " on ", " tại ", " at ", " vào,", ",")) { val i = t.indexOf(sep); if (i > 0) { t = t.substring(0, i); break } }
    fun has(vararg w: String) = w.any { t.contains(it) }
    val left = has("trái", "left")
    val right = has("phải", "right")
    return when {
        has("quay đầu", "u-turn", "u turn") -> 3
        has("vòng xuyến", "vòng xoay", "roundabout", "rotary") -> 4
        has("đến nơi", "đã đến", "đích", "arrive", "destination") -> 7
        has("quặt", "gấp", "sharp") && left -> 8
        has("quặt", "gấp", "sharp") && right -> 9
        has("chếch", "nhẹ", "slight", "bear", "keep", "giữ") && left -> 5
        has("chếch", "nhẹ", "slight", "bear", "keep", "giữ") && right -> 6
        has("rẽ", "turn") && left -> 1
        has("rẽ", "turn") && right -> 2
        has("đi thẳng", "tiếp tục", "continue", "straight", "head") -> 0
        else -> -1
    }
}

class RouteException(msg: String) : Exception(msg)

/** Phân tích JSON của Route v4. Hỗ trợ cả points_encoded=false (GeoJSON) lẫn polyline mã hoá. */
fun parseRoute(body: String): Route {
    val root = try { JSONObject(body) } catch (e: Exception) { throw RouteException("Phản hồi không phải JSON") }
    val code = root.optString("code", "OK")
    if (!code.equals("OK", ignoreCase = true)) {
        throw RouteException(root.optString("messages").ifBlank { "Lỗi tuyến đường ($code)" })
    }
    val paths = root.optJSONArray("paths")
    if (paths == null || paths.length() == 0) throw RouteException("Không tìm được đường đi")
    val p = paths.getJSONObject(0)

    val pts: List<Pt> = when (val raw = p.opt("points")) {
        is String -> Geo.decodePolyline(raw)
        is JSONObject -> coords(raw.optJSONArray("coordinates"))
        else -> throw RouteException("Thiếu dữ liệu điểm của tuyến")
    }
    if (pts.size < 2) throw RouteException("Tuyến đường quá ngắn")

    val list = ArrayList<Instr>()
    val ia: JSONArray? = p.optJSONArray("instructions")
    if (ia != null) for (i in 0 until ia.length()) {
        val o = ia.getJSONObject(i)
        val iv = o.optJSONArray("interval")
        val s = iv?.optInt(0, 0) ?: 0
        val e = iv?.optInt(1, s) ?: s
        // Giới hạn tốc độ: tài liệu Route v4 không nêu, nhưng nếu máy chủ trả kèm các khoá dưới đây thì dùng luôn.
        val lim = listOf("speed_limit", "maxspeed", "max_speed", "speedLimit").firstNotNullOfOrNull { k -> o.optInt(k, 0).takeIf { it in 5..140 } } ?: 0
        list.add(Instr(o.optInt("sign", 0), o.optString("street_name", ""), o.optString("text", ""),
            s.coerceIn(0, pts.size - 1), e.coerceIn(0, pts.size - 1), o.optDouble("distance", 0.0), lim))
    }
    return Route(pts, list, p.optDouble("distance", 0.0), p.optLong("time", 0L))
}

private fun coords(a: JSONArray?): List<Pt> {
    if (a == null) return emptyList()
    val out = ArrayList<Pt>(a.length())
    for (i in 0 until a.length()) {
        val c = a.getJSONArray(i)
        out.add(Pt(c.getDouble(1), c.getDouble(0)))      // GeoJSON: [lng, lat]
    }
    return out
}

