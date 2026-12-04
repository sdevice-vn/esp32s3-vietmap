package vn.sdevice.navscreen

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import org.maplibre.android.log.Logger
import org.maplibre.android.module.http.HttpRequestUtil
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream

/**
 * Sửa lỗi bản đồ vector trống: MapLibre báo "Failed to load tile ... invalid tag exception", nghĩa là dữ liệu tile của VietMap
 * tới MapLibre vẫn còn nén gzip (byte đầu 1f 8b), nên không đọc được protobuf. Bộ chặn này giải nén gzip theo byte đầu
 * (không phụ thuộc header Content-Encoding) cho mọi phản hồi từ vietmap.vn trước khi giao cho MapLibre.
 * Phản hồi đầu tiên của tile được ghi vào mục "Chẩn đoán" để kiểm tra.
 */
object TileFix {
    private val logged = AtomicInteger()
    private var installed = false

    private val gunzip = Interceptor { chain ->
        val req = chain.request()
        val resp = chain.proceed(req)
        val body = resp.body
        if (!resp.isSuccessful || body == null || !req.url.host.endsWith("vietmap.vn")) return@Interceptor resp
        val raw = body.bytes()
        val isGz = raw.size > 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()
        val data = if (isGz) {
            try { GZIPInputStream(ByteArrayInputStream(raw)).use { it.readBytes() } } catch (e: Exception) { raw }
        } else raw
        if (req.url.encodedPath.contains("tiles") && logged.getAndIncrement() < 3) {
            val head = raw.take(4).joinToString(" ") { "%02x".format(it) }
            Logger.w("TileFix", "tile ${req.url.encodedPath.takeLast(20)} ${raw.size}B gzip=$isGz enc='${resp.header("Content-Encoding").orEmpty()}' head=$head -> ${data.size}B")
        }
        resp.newBuilder()
            .removeHeader("Content-Encoding")
            .removeHeader("Content-Length")
            .body(data.toResponseBody(body.contentType()))
            .build()
    }

    fun install() {
        if (installed) return
        installed = true
        try {   // phải gọi SAU MapLibre.getInstance(); lỗi ở đây không được làm sập app
            HttpRequestUtil.setOkHttpClient(OkHttpClient.Builder().addInterceptor(gunzip).build())
        } catch (e: Throwable) {
            installed = false
        }
    }
}
