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
    val u: Int = -1,   // kiểu rẽ THẬT ở điểm rẽ kế tiếp (t = 0 khi còn xa, lúc đó u cho biết sắp rẽ gì)
    val r: String = "",// tên đường đang đi
    val k: Int = 0,    // loại camera phía trước: 1 phạt nguội, 2 bắn tốc độ
    val rm: Int = -1,  // quãng đường còn lại tới đích (m), -1 = không rõ
    val rt: Int = -1,  // thời gian còn lại (giây), -1 = không rõ
) {
    /** Một dòng JSON UTF-8 kết thúc bằng '\n' (firmware ghép gói theo ký tự xuống dòng). */
    fun toLine(): ByteArray {
        val o = JSONObject()
        o.put("t", t); o.put("d", d); o.put("s", truncateUtf8(Normalizer.normalize(s, Normalizer.Form.NFC), 50))
        o.put("v", v); o.put("l", l); o.put("c", c); o.put("a", a)
        o.put("u", u); o.put("k", k); o.put("rm", rm); o.put("rt", rt)
        o.put("r", truncateUtf8(Normalizer.normalize(r, Normalizer.Form.NFC), 40))
        return (o.toString() + "\n").toByteArray(Charsets.UTF_8)
    }
}

/** [t] biểu tượng hiển thị, [u] kiểu rẽ thật kế tiếp, [r] tên đường đang đi, [id] định danh chỉ dẫn (để đọc giọng nói một lần cho mỗi điểm rẽ). */
data class TurnInfo(val t: Int = -1, val d: Int = 0, val s: String = "", val a: Int = 0, val u: Int = -1, val r: String = "", val id: Int = -1)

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
