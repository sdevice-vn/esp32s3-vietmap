package vn.sdevice.navscreen

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import org.maplibre.android.log.Logger
import org.maplibre.android.module.http.HttpRequestUtil
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream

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
        val b0 = if (raw.isNotEmpty()) raw[0].toInt() and 0xff else -1
        val b1 = if (raw.size > 1) raw[1].toInt() and 0xff else -1
        val kind = when {
            b0 == 0x1f && b1 == 0x8b -> "gzip"
            b0 == 0x78 && (b1 == 0x9c || b1 == 0x01 || b1 == 0xda) -> "zlib"
            else -> ""
        }
        val data = try {
            when (kind) {
                "gzip" -> GZIPInputStream(ByteArrayInputStream(raw)).use { it.readBytes() }
                "zlib" -> InflaterInputStream(ByteArrayInputStream(raw)).use { it.readBytes() }
                else -> raw
            }
        } catch (e: Exception) { raw }
        val path = req.url.encodedPath
        if (!path.endsWith(".json") && logged.getAndIncrement() < 4) {
            val head = data.take(8).joinToString(" ") { "%02x".format(it) }
            val text = if (data.isNotEmpty() && data.take(40).all { it in 0x20..0x7e }) " text='" + String(data.take(50).toByteArray()) + "'" else ""
            Logger.w("TileFix", "${path.takeLast(26)} ${resp.code} raw=${raw.size}B nén=${kind.ifEmpty { "không" }} enc='${resp.header("Content-Encoding").orEmpty()}' type='${resp.header("Content-Type").orEmpty()}' sau=${data.size}B head=$head$text")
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
