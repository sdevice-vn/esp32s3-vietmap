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
        val o = try { JSONObject(get("$BASE/place/v4?apikey=${enc(apiKey)}&refid=${enc(refId)}")) } catch (e: ApiException) { throw e } catch (e: Exception) { throw ApiException("Phản hồi địa điểm không đọc được") }
        if (!o.has("lat") || !o.has("lng")) throw ApiException("Địa điểm không có toạ độ")
        val name = o.optString("name").ifBlank { o.optString("display") }
        return Place(name, o.optString("display"), Pt(o.optDouble("lat"), o.optDouble("lng")))
    }

    /** Tính đường (Route v4). [vehicle]: motorcycle | car. Số transaction = ⌊số điểm/5⌋+1. */
    suspend fun route(apiKey: String, from: Pt, to: Pt, vehicle: String): Route {
        val url = "$BASE/route/v4?apikey=${enc(apiKey)}&point=${from.lat},${from.lng}&point=${to.lat},${to.lng}" +
            "&vehicle=$vehicle&points_encoded=false"
        try { return parseRoute(get(url)) } catch (e: RouteException) { throw ApiException(e.message ?: "Lỗi tuyến đường") }
    }
}
