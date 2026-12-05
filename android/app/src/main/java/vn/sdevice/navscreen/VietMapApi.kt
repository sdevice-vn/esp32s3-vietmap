package vn.sdevice.navscreen

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Gợi ý địa chỉ từ Autocomplete v4. [refId] giữ nguyên (kể cả tiền tố "auto:") để gọi Place v4. */
data class Suggestion(val refId: String, val name: String, val display: String)

/** Địa điểm đã có toạ độ (Place v4) hoặc điểm chọn tay trên bản đồ. */
data class Place(val name: String, val address: String, val pt: Pt)

/**
 * Gọi REST API VietMap bằng HttpURLConnection (không thêm thư viện). Dùng "API key" (services key); riêng bản đồ nền dùng "Tile key".
 * Endpoint theo tài liệu maps.vietmap.vn: autocomplete/v4, place/v4, route/v4.
 * Lưu ý: tài liệu khuyên giữ services key ở backend; app này lưu khoá trên điện thoại của chính người dùng (xem README).
 */
object VietMapApi {
    private const val BASE = "https://maps.vietmap.vn/api"

    class ApiException(msg: String) : Exception(msg)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.setRequestProperty("Accept", "application/json")
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            when {
                code in 200..299 -> body
                code == 423 -> throw ApiException("Khoá API bị từ chối (423): hết hạn mức, chưa bật API cho khoá, hoặc nhập nhầm Tile key vào ô API key")
                code == 401 || code == 403 -> throw ApiException("Khoá API không hợp lệ ($code)")
                else -> throw ApiException("Lỗi máy chủ VietMap ($code)")
            }
        } finally {
            c.disconnect()
        }
    }

    /** Gợi ý địa chỉ khi gõ (tối thiểu 2 ký tự). [focus] ưu tiên kết quả gần vị trí này. Mỗi lần gọi tính 1 transaction. */
    suspend fun autocomplete(apiKey: String, text: String, focus: Pt?): List<Suggestion> {
        if (apiKey.isBlank()) throw ApiException("Chưa nhập API key VietMap")
        val q = StringBuilder("$BASE/autocomplete/v4?apikey=${enc(apiKey)}&text=${enc(text)}&display_type=5")
        if (focus != null) q.append("&focus=${focus.lat},${focus.lng}")
        val arr = try { JSONArray(get(q.toString())) } catch (e: ApiException) { throw e } catch (e: Exception) { throw ApiException("Phản hồi tìm kiếm không đọc được") }
        val out = ArrayList<Suggestion>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val ref = o.optString("ref_id")
            if (ref.isBlank()) continue
            out.add(Suggestion(ref, o.optString("name"), o.optString("display").ifBlank { o.optString("name") }))
        }
        return out
    }

    /** Lấy toạ độ của một gợi ý (Place v4). */
    suspend fun place(apiKey: String, refId: String): Place {
        val body = get("$BASE/place/v4?apikey=${enc(apiKey)}&refid=${enc(refId)}")
        val o = try { JSONObject(body) } catch (e: Exception) { throw ApiException("Phản hồi địa điểm không đọc được: ${body.take(120)}") }
        if (!o.has("lat") || !o.has("lng")) throw ApiException("Địa điểm không có toạ độ. Phản hồi: ${body.take(200)}")
        val pt = Pt(o.optDouble("lat"), o.optDouble("lng"))
        if (!Geo.inVietnam(pt)) throw ApiException("Toạ độ địa điểm (${pt.lat}, ${pt.lng}) nằm ngoài Việt Nam. Phản hồi: ${body.take(200)}")
        val name = o.optString("name").ifBlank { o.optString("display") }
        return Place(name, o.optString("display"), pt)
    }

    /** Tính đường (Route v4). [vehicle]: motorcycle | car. Số transaction = ⌊số điểm/5⌋+1. */
    suspend fun route(apiKey: String, from: Pt, to: Pt, vehicle: String): Route {
        for ((label, p) in listOf("xuất phát" to from, "đích" to to)) {
            if (!Geo.inVietnam(p)) throw ApiException("Điểm $label (%.4f, %.4f) nằm ngoài vùng VietMap hỗ trợ (Việt Nam)".format(p.lat, p.lng))
        }
        val url = "$BASE/route/v4?apikey=${enc(apiKey)}&point=${from.lat},${from.lng}&point=${to.lat},${to.lng}" +
            "&vehicle=$vehicle&points_encoded=false"
        try { return parseRoute(get(url)) } catch (e: RouteException) { throw ApiException(e.message ?: "Lỗi tuyến đường") }
    }

    /** Gọi Route v4 và trả nguyên văn JSON (để kiểm tra các trường VietMap thực sự trả về). */
    suspend fun routeRaw(apiKey: String, from: Pt, to: Pt, vehicle: String): String =
        get("$BASE/route/v4?apikey=${enc(apiKey)}&point=${from.lat},${from.lng}&point=${to.lat},${to.lng}&vehicle=$vehicle&points_encoded=false")

    /**
     * Dò dữ liệu chỉ dẫn: liệt kê các khoá thực tế của Route v4 và từng cặp (sign, câu chỉ dẫn) của tuyến thử (TP.HCM, 2 điểm cách ~2 km).
     * Dùng để (1) đối chiếu bảng `sign`, (2) xem Route có trả giới hạn tốc độ/camera hay không. Tốn 1 transaction Route.
     */
    suspend fun diagnoseRoute(apiKey: String, from: Pt?, vehicle: String): String {
        if (apiKey.isBlank()) return "Chưa nhập API key"
        val a = from ?: Pt(10.7769, 106.7009)
        val b = Pt(a.lat + 0.014, a.lng + 0.010)
        val body = routeRaw(apiKey, a, b, vehicle)
        val root = JSONObject(body)
        val p = root.optJSONArray("paths")?.optJSONObject(0) ?: return "Không có tuyến: ${body.take(200)}"
        val out = StringBuilder("Khoá của tuyến: ${p.keys().asSequence().toList().joinToString()}")
        val ia = p.optJSONArray("instructions") ?: return out.append("\nKhông có instructions").toString()
        val first = ia.optJSONObject(0)
        if (first != null) out.append("\nKhoá của chỉ dẫn: ${first.keys().asSequence().toList().joinToString()}")
        for (i in 0 until minOf(ia.length(), 14)) {
            val o = ia.getJSONObject(i)
            out.append("\n#$i sign=${o.opt("sign")} → mã ${textToCode(o.optString("text")).let { if (it >= 0) "$it (từ chữ)" else "${signToCode(o.optInt("sign"))} (từ sign)" }} | ${o.optString("text").take(60)} | ${o.optString("street_name").take(24)}")
        }
        return out.toString()
    }

    private class Probe(val code: Int, val bytes: ByteArray, val type: String = "", val enc: String = "")

    private suspend fun probe(url: String): Probe = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            val code = c.responseCode
            Probe(code, (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0),
                c.contentType.orEmpty(), c.contentEncoding.orEmpty())
        } catch (e: Exception) {
            Probe(-1, (e.message ?: e.javaClass.simpleName).toByteArray())
        } finally {
            c.disconnect()
        }
    }

    private fun hex(b: ByteArray, n: Int = 4) = b.take(n).joinToString(" ") { "%02x".format(it) }
    private fun maskKey(u: String) = u.replace(Regex("(apikey=)[^&]+"), "$1***")

    /** Báo cáo chẩn đoán bản đồ nền: style, sprite, font, và tile vector ở nhiều mức phóng to (TP.HCM). */
    suspend fun diagnoseMap(tileKey: String): String {
        if (tileKey.isBlank()) return "Chưa nhập Tile key"
        val out = StringBuilder()
        val st = probe("https://maps.vietmap.vn/maps/styles/tm/style.json?apikey=${enc(tileKey)}")
        out.append("Style tm: HTTP ${st.code}")
        if (st.code != 200) return out.append(" → ").append(String(st.bytes).take(160)).toString()
        val sj = try { JSONObject(String(st.bytes)) } catch (e: Exception) { return out.append(", không đọc được JSON").toString() }
        val layers = sj.optJSONArray("layers")
        out.append(", version ${sj.optInt("version")}, ${layers?.length() ?: 0} lớp")

        // sprite + font
        val sprite = sj.optString("sprite")
        if (sprite.isNotBlank()) {
            val sp = probe(if (sprite.contains("?")) sprite.replace("?", ".json?") else "$sprite.json")
            out.append("\nSprite: HTTP ${sp.code} (${maskKey(sprite).take(70)})")
        } else out.append("\nSprite: không có")
        val glyphs = sj.optString("glyphs")
        var font: String? = null
        if (layers != null) for (i in 0 until layers.length()) {
            val f = layers.getJSONObject(i).optJSONObject("layout")?.optJSONArray("text-font")?.optString(0)
            if (!f.isNullOrBlank()) { font = f; break }
        }
        if (glyphs.isNotBlank() && font != null) {
            val g = probe(glyphs.replace("{fontstack}", enc(font)).replace("{range}", "0-255"))
            out.append("\nFont '$font' 0-255: HTTP ${g.code}, ${g.bytes.size} byte")
        } else out.append("\nFont: glyphs=${glyphs.isNotBlank()} font=$font")

        // lớp dữ liệu liên quan tới camera / tốc độ / biển báo trong style
        val kw = Regex("camera|speed|limit|sign|traffic|toc_do|tốc|biển", RegexOption.IGNORE_CASE)
        val hits = LinkedHashSet<String>()
        if (layers != null) for (i in 0 until layers.length()) {
            val l = layers.getJSONObject(i)
            val id = l.optString("id"); val sl = l.optString("source-layer")
            if (kw.containsMatchIn(id) || kw.containsMatchIn(sl)) hits.add(if (sl.isNotBlank()) "$id [$sl]" else id)
        }
        out.append("\nLớp liên quan camera/tốc độ/biển báo: ").append(if (hits.isEmpty()) "không có" else hits.take(12).joinToString("; "))

        // nguồn vector
        val sources = sj.optJSONObject("sources") ?: return out.append("\nStyle không có sources").toString()
        var n = 0
        for (name in sources.keys()) {
            val src = sources.optJSONObject(name) ?: continue
            if (src.optString("type") != "vector" || n >= 2) continue
            n++
            out.append("\nNguồn '$name': minzoom=${src.opt("minzoom")} maxzoom=${src.opt("maxzoom")} scheme=${src.opt("scheme")} tileSize=${src.opt("tileSize")} bounds=${src.opt("bounds")}")
            var tpl: String? = src.optJSONArray("tiles")?.optString(0)
            if (tpl == null && src.has("url")) {
                val tj = probe(src.optString("url"))
                out.append("\n  TileJSON: HTTP ${tj.code}")
                tpl = try { JSONObject(String(tj.bytes)).optJSONArray("tiles")?.optString(0) } catch (e: Exception) { null }
            }
            if (tpl.isNullOrBlank()) { out.append("\n  không có địa chỉ tile"); continue }
            out.append("\n  URL: ${maskKey(tpl).take(90)}")
            for ((z, x, y) in listOf(Triple(14, 13046, 7704), Triple(15, 26096, 15391), Triple(16, 52193, 30783))) {
                val t = probe(tpl.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y"))
                out.append("\n  z$z: HTTP ${t.code}, ${t.bytes.size} byte, type='${t.type}', enc='${t.enc}', đầu=${hex(t.bytes)}")
            }
        }
        if (n == 0) out.append("\nKhông thấy nguồn vector nào trong style")
        return out.toString()
    }
}
