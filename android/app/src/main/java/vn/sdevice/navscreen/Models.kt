package vn.sdevice.navscreen

import org.json.JSONObject
import java.text.Normalizer

/** Gói dữ liệu gửi sang ESP32 (xem ble_nav.h trong firmware). t: 0 thẳng | 1 trái | 2 phải | 3 quay đầu | 4 vòng xuyến | 5/6 chếch trái/phải | 7 đến nơi | 8/9 quặt trái/phải | -1 không có chỉ đường */
data class NavState(
    val t: Int = -1,
    val d: Int = 0,
    val s: String = "",
    val v: Int = -1,   // tốc độ hiện tại km/h, -1 = chưa có
    val l: Int = 0,    // giới hạn tốc độ km/h, 0 = không rõ
    val c: Int = 0,    // khoảng cách tới camera phạt nguội (m), 0 = không có
    val a: Int = 0,    // góc lối ra vòng xuyến (độ, + = phải)
) {
    /** Một dòng JSON UTF-8 kết thúc bằng '\n' (firmware ghép gói theo ký tự xuống dòng). */
    fun toLine(): ByteArray {
        val o = JSONObject()
        o.put("t", t); o.put("d", d); o.put("s", truncateUtf8(Normalizer.normalize(s, Normalizer.Form.NFC), 60))
        o.put("v", v); o.put("l", l); o.put("c", c); o.put("a", a)
        return (o.toString() + "\n").toByteArray(Charsets.UTF_8)
    }
}

data class TurnInfo(val t: Int = -1, val d: Int = 0, val s: String = "", val a: Int = 0)

val TURN_NAMES = listOf(
    "Đi thẳng", "Rẽ trái", "Rẽ phải", "Quay đầu", "Vòng xuyến",
    "Chếch trái", "Chếch phải", "Đến nơi", "Quặt trái", "Quặt phải",
)

fun truncateUtf8(s: String, maxBytes: Int): String {
    val sb = StringBuilder()
    var bytes = 0
    var i = 0
    while (i < s.length) {
        val cp = s.codePointAt(i)
        val n = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
        if (bytes + n > maxBytes) break
        bytes += n
        sb.appendCodePoint(cp)
        i += Character.charCount(cp)
    }
    return sb.toString()
}

/** Đổi maneuver kiểu Mapbox/OSRM (type + modifier, như trong BannerInstructions của VietMap) sang mã t của firmware. */
fun maneuverToCode(type: String?, modifier: String?): Int {
    val t = type?.lowercase()?.trim()
    val m = modifier?.lowercase()?.trim()
    return when {
        t == "arrive" -> 7
        t != null && (t.startsWith("roundabout") || t.startsWith("rotary")) -> 4
        m == "uturn" -> 3
        m == "left" -> 1
        m == "right" -> 2
        m == "slight left" -> 5
        m == "slight right" -> 6
        m == "sharp left" -> 8
        m == "sharp right" -> 9
        else -> 0   // straight, depart, continue, ...
    }
}

/** Góc lối ra vòng xuyến (độ, 0 = thẳng, + = phải) suy ra từ modifier. */
fun modifierToAngle(modifier: String?): Int = when (modifier?.lowercase()?.trim()) {
    "left" -> -90
    "slight left" -> -45
    "sharp left" -> -135
    "right" -> 90
    "slight right" -> 45
    "sharp right" -> 135
    "uturn" -> 180
    else -> 0
}
